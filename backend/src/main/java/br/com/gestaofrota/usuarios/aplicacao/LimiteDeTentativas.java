package br.com.gestaofrota.usuarios.aplicacao;

import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Limite de tentativas guardado no PostgreSQL (D-020, docs/SEGURANCA.md §4). Em memória, o contador zeraria a cada
 * reinício do Render. Cada método roda na sua própria transação: a falha precisa ficar registrada mesmo quando a
 * operação principal é recusada.
 */
@Service
public class LimiteDeTentativas {

    public enum Tipo {
        LOGIN,
        REDEFINICAO,
        CADASTRO
    }

    static final Duration JANELA = Duration.ofMinutes(15);
    static final int FALHAS_POR_EMAIL_E_IP = 5;
    static final int FALHAS_POR_IP = 30;
    static final Duration JANELA_CADASTRO = Duration.ofHours(1);
    static final int CADASTROS_POR_IP = 10;
    private static final Duration RETENCAO = Duration.ofHours(24);
    private static final Pattern IPV4 = Pattern.compile("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$");
    private static final Pattern IPV6_CARACTERES = Pattern.compile("^[0-9A-Fa-f:.]+$");

    private final JdbcClient jdbc;
    private final Clock relogio;

    LimiteDeTentativas(JdbcClient jdbc, Clock relogio) {
        this.jdbc = jdbc;
        this.relogio = relogio;
    }

    /** Recusa com 429 se o limite já foi atingido. Chamado ANTES de conferir a senha ou o código. */
    @Transactional(readOnly = true)
    public void verificar(Tipo tipo, String email, String ip) {
        Instant agora = relogio.instant();
        String prefixo = prefixoIp(ip);
        if (tipo == Tipo.CADASTRO) {
            long tentativas = jdbc.sql("""
                    SELECT count(*) FROM tentativas_login
                     WHERE tipo = 'CADASTRO' AND ip_prefixo = :ip AND ocorrido_em > :inicio
                    """)
                .param("ip", prefixo).param("inicio", utc(agora.minus(JANELA_CADASTRO)))
                .query(Long.class).single();
            if (tentativas >= CADASTROS_POR_IP) {
                throw bloqueio(JANELA_CADASTRO);
            }
            return;
        }
        // Falhas para este e-mail a partir deste IP, contadas depois do último acerto (acertar zera o contador).
        long falhasEmail = jdbc.sql("""
                SELECT count(*) FROM tentativas_login t
                 WHERE t.tipo = :tipo AND t.email = :email AND t.ip_prefixo = :ip AND NOT t.sucesso
                   AND t.ocorrido_em > greatest(:inicio, coalesce((
                       SELECT max(s.ocorrido_em) FROM tentativas_login s
                        WHERE s.tipo = :tipo AND s.email = :email AND s.ip_prefixo = :ip AND s.sucesso), :inicio))
                """)
            .param("tipo", tipo.name()).param("email", email).param("ip", prefixo)
            .param("inicio", utc(agora.minus(JANELA)))
            .query(Long.class).single();
        long falhasIp = jdbc.sql("""
                SELECT count(*) FROM tentativas_login
                 WHERE tipo = :tipo AND ip_prefixo = :ip AND NOT sucesso AND ocorrido_em > :inicio
                """)
            .param("tipo", tipo.name()).param("ip", prefixo).param("inicio", utc(agora.minus(JANELA)))
            .query(Long.class).single();
        if (falhasEmail >= FALHAS_POR_EMAIL_E_IP || falhasIp >= FALHAS_POR_IP) {
            throw bloqueio(JANELA);
        }
    }

    @Transactional
    public void registrar(Tipo tipo, String email, String ip, boolean sucesso) {
        Instant agora = relogio.instant();
        jdbc.sql("""
                INSERT INTO tentativas_login (id, tipo, email, ip_prefixo, sucesso, ocorrido_em)
                VALUES (:id, :tipo, :email, :ip, :sucesso, :agora)
                """)
            .param("id", UUID.randomUUID()).param("tipo", tipo.name()).param("email", email)
            .param("ip", prefixoIp(ip)).param("sucesso", sucesso).param("agora", utc(agora))
            .update();
        // Não é dado de negócio: o que passou de 24 h é apagado aqui mesmo, sem precisar de tarefa agendada.
        jdbc.sql("DELETE FROM tentativas_login WHERE ocorrido_em < :limite")
            .param("limite", utc(agora.minus(RETENCAO))).update();
    }

    /**
     * IPv4 completo; IPv6 agrupado pelo prefixo /64, porque um mesmo aparelho troca de endereço dentro do seu /64
     * (ideia do LimitadorDeLogin do projeto anterior).
     */
    static String prefixoIp(String ip) {
        if (ip == null || ip.isBlank()) {
            return "desconhecido";
        }
        String texto = ip.strip();
        if (IPV4.matcher(texto).matches()) {
            return texto;
        }
        // Só chama getByName com algo que é, com certeza, um IPv6 literal: com outro texto ele faria consulta DNS.
        if (texto.contains(":") && IPV6_CARACTERES.matcher(texto).matches()) {
            try {
                byte[] b = InetAddress.getByName(texto).getAddress();
                if (b.length == 16) {
                    return String.format("%02x%02x:%02x%02x:%02x%02x:%02x%02x::/64",
                        b[0], b[1], b[2], b[3], b[4], b[5], b[6], b[7]);
                }
                return InetAddress.getByAddress(b).getHostAddress();
            } catch (UnknownHostException e) {
                // Texto inválido: cai no tratamento genérico abaixo.
            }
        }
        return texto.length() > 64 ? texto.substring(0, 64) : texto;
    }

    private static ErroAplicacao bloqueio(Duration espera) {
        return new ErroAplicacao(ErroAplicacao.Categoria.MUITAS_TENTATIVAS, "MUITAS_TENTATIVAS",
            "Muitas tentativas. Aguarde " + espera.toMinutes() + " minutos e tente de novo.", espera.toSeconds());
    }

    private static OffsetDateTime utc(Instant instante) {
        return OffsetDateTime.ofInstant(instante, ZoneOffset.UTC);
    }
}
