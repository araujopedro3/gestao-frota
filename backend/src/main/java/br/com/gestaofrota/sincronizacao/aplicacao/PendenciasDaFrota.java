package br.com.gestaofrota.sincronizacao.aplicacao;

import br.com.gestaofrota.auditoria.aplicacao.Auditoria;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.financeiro.aplicacao.Despesas;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import br.com.gestaofrota.usuarios.aplicacao.UsuariosParaOutrosModulos;
import br.com.gestaofrota.viagens.aplicacao.GestaoDeViagens;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * "Pendências da frota" (SINCRONIZACAO.md §7, REGRAS-NEGOCIO.md DS8): operações de motoristas que o servidor recusou,
 * como uma despesa feita offline numa viagem que o gestor cancelou. Elas continuam no aparelho do motorista e
 * aparecem aqui para o gestor, que as lança como despesa administrativa ou as arquiva com justificativa. Nada some
 * sem rastro: o tratamento é gravado na própria linha de {@code operacoes_processadas}, uma única vez.
 */
@Service
public class PendenciasDaFrota {

    public enum Tratamento { LANCADA_COMO_ADMINISTRATIVA, ARQUIVADA }

    public record Pendencia(UUID id, String motorista, String tipo, String entidade, UUID entidadeId, UUID viagemId,
                            String viagem, String codigo, String mensagem, JsonNode dados, Instant criadoEmDispositivo,
                            Instant processadoEm, boolean podeLancar) {
    }

    private record Linha(UUID id, UUID usuarioId, String tipo, String entidade, UUID entidadeId, String codigo,
                         String mensagem, String dados, Instant noAparelho, Instant processadoEm) {
    }

    private final JdbcClient jdbc;
    private final UsuariosParaOutrosModulos usuarios;
    private final GestaoDeViagens viagens;
    private final Despesas despesas;
    private final Auditoria auditoria;
    private final JsonMapper json;
    private final Clock relogio;

    PendenciasDaFrota(JdbcClient jdbc, UsuariosParaOutrosModulos usuarios, GestaoDeViagens viagens, Despesas despesas,
                      Auditoria auditoria, JsonMapper json, Clock relogio) {
        this.jdbc = jdbc;
        this.usuarios = usuarios;
        this.viagens = viagens;
        this.despesas = despesas;
        this.auditoria = auditoria;
        this.json = json;
        this.relogio = relogio;
    }

    @Transactional(readOnly = true)
    public long contar(UsuarioAutenticado ator) {
        return listar(ator).size();
    }

    /** Recusas de MOTORISTAS ainda não tratadas, das mais antigas para as mais novas. */
    @Transactional(readOnly = true)
    public List<Pendencia> listar(UsuarioAutenticado ator) {
        ator.exigirGestor();
        List<Linha> linhas = jdbc.sql("""
                SELECT id, usuario_id, tipo_operacao, entidade, entidade_id, codigo_erro, mensagem_erro,
                       dados::text AS dados, criado_em_dispositivo, processado_em
                  FROM operacoes_processadas
                 WHERE status_processamento = 'REJEITADA' AND tratada_em IS NULL
                 ORDER BY processado_em
                """)
            .query((rs, i) -> new Linha(rs.getObject("id", UUID.class), rs.getObject("usuario_id", UUID.class),
                rs.getString("tipo_operacao"), rs.getString("entidade"), rs.getObject("entidade_id", UUID.class),
                rs.getString("codigo_erro"), rs.getString("mensagem_erro"), rs.getString("dados"),
                instante(rs.getObject("criado_em_dispositivo", OffsetDateTime.class)),
                instante(rs.getObject("processado_em", OffsetDateTime.class))))
            .list();
        var pessoas = usuarios.buscarVarios(linhas.stream().map(Linha::usuarioId).distinct().toList());
        Map<UUID, String> rotas = new HashMap<>();
        List<Pendencia> r = new ArrayList<>();
        for (Linha l : linhas) {
            var p = pessoas.get(l.usuarioId());
            if (p == null || !p.ehMotorista()) {
                continue;   // as recusas do próprio gestor aparecem no aparelho dele (etapa 2)
            }
            JsonNode dados = l.dados() == null ? null : json.readTree(l.dados());
            UUID viagemId = viagemDa(l, dados);
            String rota = viagemId == null ? null : rotas.computeIfAbsent(viagemId, this::rota);
            r.add(new Pendencia(l.id(), p.nome(), l.tipo(), l.entidade(), l.entidadeId(), viagemId, rota, l.codigo(),
                l.mensagem(), dados, l.noAparelho(), l.processadoEm(), podeLancar(l, dados)));
        }
        return r;
    }

    /** Arquiva a recusa: fica registrada como tratada, com a justificativa, e sai da lista. */
    @Transactional
    public void arquivar(UsuarioAutenticado ator, UUID id, String justificativa) {
        ator.exigirGestor();
        exigirJustificativa(justificativa);
        Linha l = pendente(id);
        marcar(ator, l, Tratamento.ARQUIVADA, justificativa);
    }

    /**
     * DS8: a despesa real feita offline numa viagem cancelada (ou já encerrada) vira despesa administrativa da
     * viagem, lançada pelo gestor com justificativa. Usa o MESMO identificador da despesa do aparelho: se o motorista
     * reenviar a mesma despesa, o servidor reconhece o identificador e não duplica.
     */
    @Transactional
    public UUID lancarComoAdministrativa(UsuarioAutenticado ator, UUID id, String justificativa) {
        ator.exigirGestor();
        exigirJustificativa(justificativa);
        Linha l = pendente(id);
        JsonNode dados = l.dados() == null ? null : json.readTree(l.dados());
        if (!podeLancar(l, dados)) {
            throw ErroAplicacao.regra("NAO_E_DESPESA", "Só uma despesa recusada pode ser lançada como administrativa.");
        }
        Map<String, String> campos = new LinkedHashMap<>();
        for (String c : List.of("categoria", "valor", "litros", "data", "descricao")) {
            JsonNode v = dados.get(c);
            campos.put(c, v == null || v.isNull() ? null : v.asString());
        }
        UUID viagemId = UUID.fromString(dados.get("viagemId").asString());
        despesas.lancarDeTexto(ator, viagemId, l.entidadeId(), campos, l.noAparelho(), justificativa.strip());
        marcar(ator, l, Tratamento.LANCADA_COMO_ADMINISTRATIVA, justificativa);
        return l.entidadeId();
    }

    private void marcar(UsuarioAutenticado ator, Linha l, Tratamento t, String justificativa) {
        int n = jdbc.sql("""
                UPDATE operacoes_processadas
                   SET tratada_em = :agora, tratada_por = :por, tratamento = :t, justificativa_tratamento = :j
                 WHERE id = :id AND tratada_em IS NULL
                """)
            .param("agora", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC)).param("por", ator.usuarioId())
            .param("t", t.name()).param("j", limitar(justificativa.strip(), 500)).param("id", l.id())
            .update();
        if (n != 1) {
            throw ErroAplicacao.conflito("PENDENCIA_JA_TRATADA", "Esta pendência já foi tratada.");
        }
        Map<String, Object> depois = new LinkedHashMap<>();
        depois.put("tratamento", t.name());
        depois.put("tipo", l.tipo());
        depois.put("entidadeId", l.entidadeId().toString());
        auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "PENDENCIA", l.id(),
            t == Tratamento.ARQUIVADA ? "ARQUIVAMENTO" : "LANCAMENTO_ADMINISTRATIVO")
            .comAntesEDepois(null, depois).comJustificativa(justificativa.strip()));
    }

    /** Bloqueia a linha: dois gestores tratando a mesma pendência ao mesmo tempo não lançam a despesa duas vezes. */
    private Linha pendente(UUID id) {
        return jdbc.sql("""
                SELECT id, usuario_id, tipo_operacao, entidade, entidade_id, codigo_erro, mensagem_erro,
                       dados::text AS dados, criado_em_dispositivo, processado_em, tratada_em, status_processamento
                  FROM operacoes_processadas WHERE id = :id FOR UPDATE
                """)
            .param("id", id)
            .query((rs, i) -> {
                if (!"REJEITADA".equals(rs.getString("status_processamento"))) {
                    throw ErroAplicacao.naoEncontrado("Pendência não encontrada.");
                }
                if (rs.getObject("tratada_em") != null) {
                    throw ErroAplicacao.conflito("PENDENCIA_JA_TRATADA", "Esta pendência já foi tratada.");
                }
                return new Linha(rs.getObject("id", UUID.class), rs.getObject("usuario_id", UUID.class),
                    rs.getString("tipo_operacao"), rs.getString("entidade"), rs.getObject("entidade_id", UUID.class),
                    rs.getString("codigo_erro"), rs.getString("mensagem_erro"), rs.getString("dados"),
                    instante(rs.getObject("criado_em_dispositivo", OffsetDateTime.class)),
                    instante(rs.getObject("processado_em", OffsetDateTime.class)));
            })
            .optional()
            .orElseThrow(() -> ErroAplicacao.naoEncontrado("Pendência não encontrada."));
    }

    private static boolean podeLancar(Linha l, JsonNode dados) {
        return "REGISTRAR_DESPESA".equals(l.tipo()) && dados != null && dados.hasNonNull("viagemId");
    }

    private static UUID viagemDa(Linha l, JsonNode dados) {
        if ("VIAGEM".equals(l.entidade())) {
            return l.entidadeId();
        }
        if (dados != null && dados.hasNonNull("viagemId")) {
            try {
                return UUID.fromString(dados.get("viagemId").asString());
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        return null;
    }

    private String rota(UUID viagemId) {
        try {
            Map<String, String> v = viagens.valoresDosCampos(viagemId);
            return v.get("origem") + " → " + v.get("destino");
        } catch (ErroAplicacao e) {
            return null;
        }
    }

    private static void exigirJustificativa(String justificativa) {
        if (justificativa == null || justificativa.strip().length() < 5) {
            throw ErroAplicacao.dadosInvalidos("JUSTIFICATIVA_OBRIGATORIA",
                "Informe a justificativa (pelo menos 5 caracteres).");
        }
    }

    private static Instant instante(OffsetDateTime t) {
        return t == null ? null : t.toInstant();
    }

    private static String limitar(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
