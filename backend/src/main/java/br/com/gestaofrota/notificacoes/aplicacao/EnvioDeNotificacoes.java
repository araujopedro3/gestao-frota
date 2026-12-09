package br.com.gestaofrota.notificacoes.aplicacao;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/**
 * Entrega a fila de notificações (etapa 10.7, D-056).
 *
 * <p><b>Quando consulta o banco:</b> só quando sabe que há o que enviar: logo depois de um evento, na hora da próxima
 * tentativa marcada ou quando o servidor liga. Um relógio a cada 5 s olha só a memória. Consultar o banco a cada
 * poucos segundos manteria o Neon acordado e gastaria as horas gratuitas dele. A memória aqui é só um atalho: o
 * que vale está na tabela, e o servidor que reinicia confere a fila de novo.
 *
 * <p><b>Tentativas:</b> erro passageiro (sem rede, 429, 5xx) tenta de novo em 1, 5, 15 e 60 minutos; depois de 5
 * tentativas ou 24 horas, desiste. Endereço que não existe mais (404/410) desativa a inscrição daquele aparelho.
 * Reenviar não duplica na tela: a notificação vai com a etiqueta (tag) do seu id, e o aparelho substitui.
 */
@Service
public class EnvioDeNotificacoes {

    private static final Logger LOG = LoggerFactory.getLogger(EnvioDeNotificacoes.class);
    private static final List<Duration> ESPERAS = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5),
        Duration.ofMinutes(15), Duration.ofMinutes(60));
    private static final int MAXIMO_DE_TENTATIVAS = 5;
    private static final Duration VALIDADE = Duration.ofHours(24);

    private final JdbcClient jdbc;
    private final ConfiguracaoPush config;
    private final CanalPush canal;
    private final Clock relogio;
    private final ObjectMapper json = new ObjectMapper();
    /** Quando olhar o banco de novo; {@code null} = não há nada pendente que se saiba. Começa "agora". */
    private final AtomicReference<Instant> proximaVerificacao = new AtomicReference<>(Instant.EPOCH);

    EnvioDeNotificacoes(JdbcClient jdbc, ConfiguracaoPush config, CanalPush canal, Clock relogio) {
        this.jdbc = jdbc;
        this.config = config;
        this.canal = canal;
        this.relogio = relogio;
    }

    /** Uma notificação nova foi gravada (depois do commit). */
    void haPendentes() {
        proximaVerificacao.set(Instant.EPOCH);
    }

    @Scheduled(fixedDelayString = "${app.push.relogio-ms:5000}", initialDelayString = "${app.push.relogio-ms:5000}")
    void aCadaPouco() {
        Instant quando = proximaVerificacao.get();
        if (config.ativa() && quando != null && !relogio.instant().isBefore(quando)) {
            enviarPendentes();
        }
    }

    /** Envia o que estiver vencido. Público para os testes chamarem sem esperar o relógio. */
    public synchronized int enviarPendentes() {
        if (!config.ativa()) {
            return 0;
        }
        proximaVerificacao.set(null);
        int enviadas = 0;
        try {
            for (Pendente p : reservar()) {
                enviadas += entregar(p) ? 1 : 0;
            }
        } catch (RuntimeException e) {
            LOG.warn("Envio de notificações falhou; nova tentativa em 1 minuto: {}", e.getClass().getSimpleName());
            proximaVerificacao.set(relogio.instant().plus(ESPERAS.getFirst()));
            return enviadas;
        }
        // A próxima tentativa marcada (se houver), para o relógio acordar na hora certa.
        jdbc.sql("""
            SELECT min(proxima_tentativa_em) FROM notificacoes WHERE enviada_em IS NULL AND desistida_em IS NULL
            """).query((rs, i) -> rs.getTimestamp(1)).list().stream().filter(java.util.Objects::nonNull).findFirst()
            .ifPresent(t -> proximaVerificacao.accumulateAndGet(t.toInstant(),
                (atual, nova) -> atual == null || nova.isBefore(atual) ? nova : atual));
        return enviadas;
    }

    private record Pendente(UUID id, UUID usuario, String titulo, String corpo, String url, int tentativas,
                            Instant criadaEm) {
    }

    private record Inscricao(UUID id, String endpoint, String p256dh, String auth) {
    }

    /**
     * Reserva as vencidas, empurrando a próxima tentativa 2 minutos para frente: se o servidor cair no meio, elas
     * voltam sozinhas. SKIP LOCKED: duas instâncias não pegam a mesma.
     */
    private List<Pendente> reservar() {
        Instant agora = relogio.instant();
        return jdbc.sql("""
            UPDATE notificacoes SET proxima_tentativa_em = :reserva
             WHERE id IN (SELECT id FROM notificacoes
                           WHERE enviada_em IS NULL AND desistida_em IS NULL AND proxima_tentativa_em <= :agora
                           ORDER BY criada_em LIMIT 50 FOR UPDATE SKIP LOCKED)
            RETURNING id, usuario_id, titulo, corpo, url, tentativas, criada_em
            """).param("agora", java.sql.Timestamp.from(agora))
            .param("reserva", java.sql.Timestamp.from(agora.plus(Duration.ofMinutes(2))))
            .query((rs, i) -> new Pendente(rs.getObject("id", UUID.class), rs.getObject("usuario_id", UUID.class),
                rs.getString("titulo"), rs.getString("corpo"), rs.getString("url"), rs.getInt("tentativas"),
                rs.getTimestamp("criada_em").toInstant())).list();
    }

    private boolean entregar(Pendente p) {
        Instant agora = relogio.instant();
        if (agora.isAfter(p.criadaEm().plus(VALIDADE))) {
            desistir(p.id(), "Mais de 24 horas sem conseguir entregar");
            return false;
        }
        List<Inscricao> aparelhos = jdbc.sql("""
            SELECT id, endpoint, chave_p256dh, chave_auth FROM inscricoes_push
             WHERE usuario_id = :usuario AND desativada_em IS NULL
            """).param("usuario", p.usuario()).query((rs, i) -> new Inscricao(rs.getObject("id", UUID.class),
                rs.getString("endpoint"), rs.getString("chave_p256dh"), rs.getString("chave_auth"))).list();
        if (aparelhos.isEmpty()) {
            desistir(p.id(), "Nenhum aparelho ativo");
            return false;
        }
        byte[] mensagem = mensagem(p);
        boolean algumEntregue = false;
        String erroPassageiro = null;
        for (Inscricao a : aparelhos) {
            try {
                int status = enviar(a, mensagem);
                if (status >= 200 && status < 300) {
                    algumEntregue = true;
                } else if (status == 404 || status == 410) {
                    desativar(a.id(), "O serviço de push não reconhece mais este aparelho (" + status + ")");
                } else if (status == 429 || status >= 500) {
                    erroPassageiro = "Serviço de push respondeu " + status;
                } else {
                    // 400, 401, 403, 413: insistir não resolve. Registra e segue com os outros aparelhos.
                    LOG.warn("Notificação {} recusada pelo serviço de push com {}", p.id(), status);
                }
            } catch (IOException e) {
                erroPassageiro = "Sem conexão com o serviço de push";
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                erroPassageiro = "Envio interrompido";
            } catch (GeneralSecurityException e) {
                LOG.error("Falha ao cifrar a notificação {}: {}", p.id(), e.getClass().getSimpleName());
            }
        }
        if (erroPassageiro != null && !algumEntregue) {
            tentarDeNovo(p, erroPassageiro);
            return false;
        }
        if (algumEntregue) {
            jdbc.sql("UPDATE notificacoes SET enviada_em = :agora, tentativas = tentativas + 1 WHERE id = :id")
                .param("agora", java.sql.Timestamp.from(relogio.instant())).param("id", p.id()).update();
            return true;
        }
        desistir(p.id(), "Nenhum aparelho aceitou a notificação");
        return false;
    }

    private byte[] mensagem(Pendente p) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("titulo", p.titulo());
        m.put("corpo", p.corpo());
        m.put("url", p.url());
        m.put("tag", p.id().toString());
        return json.writeValueAsString(m).getBytes(StandardCharsets.UTF_8);
    }

    private int enviar(Inscricao a, byte[] mensagem) throws IOException, InterruptedException, GeneralSecurityException {
        var b64 = Base64.getUrlDecoder();
        byte[] corpo = WebPush.cifrar(mensagem, b64.decode(a.p256dh()), b64.decode(a.auth()));
        Map<String, String> cabecalhos = new LinkedHashMap<>();
        cabecalhos.put("Authorization", config.chaves().autorizacao(a.endpoint(), relogio.instant()));
        cabecalhos.put("Content-Encoding", "aes128gcm");
        cabecalhos.put("Content-Type", "application/octet-stream");
        cabecalhos.put("TTL", String.valueOf(VALIDADE.toSeconds()));
        cabecalhos.put("Urgency", "high");
        return canal.enviar(a.endpoint(), cabecalhos, corpo);
    }

    private void tentarDeNovo(Pendente p, String erro) {
        int tentativas = p.tentativas() + 1;
        if (tentativas >= MAXIMO_DE_TENTATIVAS) {
            jdbc.sql("UPDATE notificacoes SET tentativas = :t, ultimo_erro = :erro WHERE id = :id")
                .param("t", tentativas).param("erro", erro).param("id", p.id()).update();
            desistir(p.id(), erro);
            return;
        }
        Duration espera = ESPERAS.get(Math.min(tentativas - 1, ESPERAS.size() - 1));
        jdbc.sql("""
            UPDATE notificacoes SET tentativas = :t, ultimo_erro = :erro, proxima_tentativa_em = :proxima WHERE id = :id
            """).param("t", tentativas).param("erro", erro)
            .param("proxima", java.sql.Timestamp.from(relogio.instant().plus(espera))).param("id", p.id()).update();
    }

    private void desistir(UUID id, String motivo) {
        jdbc.sql("UPDATE notificacoes SET desistida_em = :agora, ultimo_erro = COALESCE(ultimo_erro, :motivo) WHERE id = :id")
            .param("agora", java.sql.Timestamp.from(relogio.instant())).param("motivo", motivo).param("id", id).update();
    }

    private void desativar(UUID inscricao, String motivo) {
        jdbc.sql("""
            UPDATE inscricoes_push SET desativada_em = :agora, atualizada_em = :agora, motivo_desativacao = :motivo
             WHERE id = :id
            """).param("agora", java.sql.Timestamp.from(relogio.instant())).param("motivo", motivo)
            .param("id", inscricao).update();
    }
}
