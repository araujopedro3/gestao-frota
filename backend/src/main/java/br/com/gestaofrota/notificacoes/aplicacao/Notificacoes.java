package br.com.gestaofrota.notificacoes.aplicacao;

import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import br.com.gestaofrota.viagens.aplicacao.MotoristaDaViagemTrocado;
import br.com.gestaofrota.viagens.aplicacao.ViagemMudouDeEtapa;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Inscrições dos aparelhos e a fila de notificações (etapa 10.7, D-056).
 *
 * <p>Quem recebe: o motorista, quando uma viagem nova é dele (criada ou passada para ele); os gestores, quando uma
 * viagem é iniciada ou finalizada (menos quem fez a ação). Só quem ativou num aparelho. O texto não leva valores:
 * ele aparece na tela bloqueada do celular.
 */
@Service
public class Notificacoes {

    private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter QUANDO = DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm");

    private final JdbcClient jdbc;
    private final ConfiguracaoPush config;
    private final EnvioDeNotificacoes envio;
    private final Clock relogio;

    Notificacoes(JdbcClient jdbc, ConfiguracaoPush config, EnvioDeNotificacoes envio, Clock relogio) {
        this.jdbc = jdbc;
        this.config = config;
        this.envio = envio;
        this.relogio = relogio;
    }

    /** A chave pública que o aparelho usa ao se inscrever; {@code null} se o envio estiver desligado. */
    public String chavePublica() {
        return config.ativa() ? config.chaves().publicaBase64() : null;
    }

    /**
     * Ativa (ou reativa) o aparelho para quem está logado. O endereço é único por aparelho: se outra pessoa usava
     * este aparelho, a inscrição passa a ser de quem ativou agora.
     */
    @Transactional
    public void inscrever(UsuarioAutenticado ator, String endpoint, String p256dh, String auth) {
        if (!config.ativa()) {
            throw ErroAplicacao.regra("NOTIFICACOES_DESLIGADAS", "As notificações ainda não foram configuradas no servidor.");
        }
        if (endpoint == null || endpoint.length() > 1000 || !WebPush.servicoConhecido(endpoint)) {
            throw ErroAplicacao.dadosInvalidos("INSCRICAO_INVALIDA", "Este navegador não oferece um serviço de notificação conhecido.");
        }
        byte[] chave;
        byte[] segredo;
        try {
            chave = Base64.getUrlDecoder().decode(p256dh == null ? "" : p256dh.replace("=", ""));
            segredo = Base64.getUrlDecoder().decode(auth == null ? "" : auth.replace("=", ""));
        } catch (IllegalArgumentException e) {
            throw ErroAplicacao.dadosInvalidos("INSCRICAO_INVALIDA", "A chave enviada pelo aparelho não é válida.");
        }
        WebPush.validarChavesDoAparelho(chave, segredo);
        Instant agora = relogio.instant();
        jdbc.sql("""
            INSERT INTO inscricoes_push (id, usuario_id, endpoint, chave_p256dh, chave_auth, criada_em, atualizada_em)
            VALUES (:id, :usuario, :endpoint, :p256dh, :auth, :agora, :agora)
            ON CONFLICT (endpoint) DO UPDATE SET usuario_id = :usuario, chave_p256dh = :p256dh, chave_auth = :auth,
                atualizada_em = :agora, desativada_em = NULL, motivo_desativacao = NULL
            """).param("id", UUID.randomUUID()).param("usuario", ator.usuarioId()).param("endpoint", endpoint)
            .param("p256dh", p256dh.replace("=", "")).param("auth", auth.replace("=", ""))
            .param("agora", java.sql.Timestamp.from(agora)).update();
    }

    /** Desativa o aparelho (botão "Desativar" ou saída da conta). Só a própria inscrição de quem pede. */
    @Transactional
    public void cancelar(UsuarioAutenticado ator, String endpoint) {
        jdbc.sql("""
            UPDATE inscricoes_push SET desativada_em = :agora, atualizada_em = :agora,
                   motivo_desativacao = 'Desativada pelo usuário'
             WHERE endpoint = :endpoint AND usuario_id = :usuario AND desativada_em IS NULL
            """).param("agora", java.sql.Timestamp.from(relogio.instant())).param("endpoint", endpoint)
            .param("usuario", ator.usuarioId()).update();
    }

    /** Este aparelho está ativo para quem pergunta? (a tela mostra "Ativar" ou "Desativar") */
    public boolean ativo(UsuarioAutenticado ator, String endpoint) {
        return jdbc.sql("""
            SELECT count(*) FROM inscricoes_push
             WHERE endpoint = :endpoint AND usuario_id = :usuario AND desativada_em IS NULL
            """).param("endpoint", endpoint).param("usuario", ator.usuarioId()).query(Long.class).single() > 0;
    }

    // ------------------------------------------------------------------ eventos das viagens

    /** Na transação do evento: se a ação for desfeita, a notificação some junto (nunca avisa o que não aconteceu). */
    @EventListener
    void aoMudarDeEtapa(ViagemMudouDeEtapa e) {
        if (!config.ativa()) {
            return;
        }
        Resumo r = resumo(e.viagemId());
        switch (e.etapa()) {
            case CRIADA -> paraOMotorista(e.viagemId(), e.motoristaId(), e.autorId(), r);
            case INICIADA -> paraOsGestores(e.viagemId(), e.autorId(), "VIAGEM_INICIADA", "Viagem iniciada", r,
                r.iniciadaEm());
            case FINALIZADA -> paraOsGestores(e.viagemId(), e.autorId(), "VIAGEM_FINALIZADA", "Viagem finalizada", r,
                r.finalizadaEm());
        }
    }

    /** A viagem passou para outro motorista: para o novo, é uma viagem nova. */
    @EventListener
    void aoTrocarMotorista(MotoristaDaViagemTrocado e) {
        if (config.ativa()) {
            paraOMotorista(e.viagemId(), e.motoristaNovo(), null, resumo(e.viagemId()));
        }
    }

    /** Depois do commit, o envio acorda e manda já (sem esperar a próxima verificação). */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void depoisDoCommit(ViagemMudouDeEtapa e) {
        envio.haPendentes();
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void depoisDoCommit(MotoristaDaViagemTrocado e) {
        envio.haPendentes();
    }

    private void paraOMotorista(UUID viagem, UUID motorista, UUID autor, Resumo r) {
        List<UUID> quem = jdbc.sql("""
            SELECT DISTINCT u.id FROM usuarios u JOIN inscricoes_push i ON i.usuario_id = u.id
             WHERE u.id = :motorista AND u.ativo AND i.desativada_em IS NULL AND u.id IS DISTINCT FROM :autor
            """).param("motorista", motorista).param("autor", autor).query(UUID.class).list();
        String corpo = r.origem() + " → " + r.destino() + " · caminhão " + r.placa();
        quem.forEach(u -> gravar(u, viagem, "VIAGEM_NOVA", "Nova viagem para você", corpo, "/minhas-viagens/" + viagem));
    }

    private void paraOsGestores(UUID viagem, UUID autor, String tipo, String titulo, Resumo r, Instant quando) {
        List<UUID> quem = jdbc.sql("""
            SELECT DISTINCT u.id FROM usuarios u JOIN inscricoes_push i ON i.usuario_id = u.id
             WHERE u.papel = 'GESTOR' AND u.ativo AND i.desativada_em IS NULL AND u.id <> :autor
            """).param("autor", autor).query(UUID.class).list();
        String corpo = r.motorista() + " · " + r.placa() + " · " + r.origem() + " → " + r.destino()
            + (quando != null ? " · " + QUANDO.format(quando.atZone(FUSO)) : "");
        quem.forEach(u -> gravar(u, viagem, tipo, titulo, corpo, "/viagens/" + viagem));
    }

    private void gravar(UUID usuario, UUID viagem, String tipo, String titulo, String corpo, String url) {
        Instant agora = relogio.instant();
        jdbc.sql("""
            INSERT INTO notificacoes (id, usuario_id, tipo, viagem_id, titulo, corpo, url, criada_em,
                                      proxima_tentativa_em)
            VALUES (:id, :usuario, :tipo, :viagem, :titulo, :corpo, :url, :agora, :agora)
            """).param("id", UUID.randomUUID()).param("usuario", usuario).param("tipo", tipo).param("viagem", viagem)
            .param("titulo", titulo).param("corpo", corpo.length() > 300 ? corpo.substring(0, 300) : corpo)
            .param("url", url).param("agora", java.sql.Timestamp.from(agora)).update();
    }

    /** O que a notificação diz da viagem. Lido por SQL (só leitura), como nos relatórios. */
    private record Resumo(String origem, String destino, String placa, String motorista, Instant iniciadaEm,
                          Instant finalizadaEm) {
    }

    private Resumo resumo(UUID viagem) {
        return jdbc.sql("""
            SELECT v.origem, v.destino, c.placa, u.nome,
                   COALESCE(v.iniciado_em_dispositivo, v.iniciado_em) AS iniciada,
                   COALESCE(v.finalizado_em_dispositivo, v.finalizado_em) AS finalizada
              FROM viagens v JOIN caminhoes c ON c.id = v.caminhao_id JOIN usuarios u ON u.id = v.motorista_id
             WHERE v.id = :id
            """).param("id", viagem).query((rs, i) -> new Resumo(rs.getString("origem"), rs.getString("destino"),
                rs.getString("placa"), rs.getString("nome"), instante(rs.getTimestamp("iniciada")),
                instante(rs.getTimestamp("finalizada")))).single();
    }

    private static Instant instante(java.sql.Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
