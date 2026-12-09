package br.com.gestaofrota.sincronizacao.aplicacao;

import br.com.gestaofrota.auditoria.aplicacao.Auditoria;
import br.com.gestaofrota.compartilhado.aplicacao.CamposComBase;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Conflitos de edição offline (SINCRONIZACAO.md §6.3). Um conflito nasce quando uma operação pede, para um campo,
 * um valor diferente do que está no servidor, a partir de uma base que também já não é a do servidor. O campo
 * fica como está até o gestor decidir: manter o valor do servidor, aplicar o proposto ou digitar outro.
 *
 * <p>Resolver exige conexão (decisão B da Fase 6): o gestor decide vendo o valor ATUAL, e a resolução passa pelos
 * mesmos casos de uso da tela, com as mesmas regras (ex.: frete não pode ficar abaixo do recebido).
 */
@Service
public class Conflitos {

    public enum Resolucao { MANTER_SERVIDOR, APLICAR_PROPOSTO, VALOR_MANUAL }

    /** O que a tela "Conflitos" mostra. {@code atual} é lido na hora; {@code servidor}, o de quando surgiu. */
    public record ConflitoParaGestor(UUID id, String entidade, UUID entidadeId, UUID viagemId, String viagem,
                                     String campo, String base, String servidor, String atual, String proposto,
                                     String propostoPor, Instant criadoEm, String servidorAlteradoPor,
                                     Instant servidorAlteradoEm, String contexto) {
    }

    private record Linha(UUID id, String entidade, UUID entidadeId, UUID viagemId, String campo, String base,
                         String servidor, String proposto, UUID propostoPor, UUID alteradoPor, Instant alteradoEm,
                         Instant criadoEm) {
    }

    private final JdbcClient jdbc;
    private final GestaoDeViagens viagens;
    private final Despesas despesas;
    private final UsuariosParaOutrosModulos usuarios;
    private final Auditoria auditoria;
    private final Clock relogio;

    Conflitos(JdbcClient jdbc, GestaoDeViagens viagens, Despesas despesas, UsuariosParaOutrosModulos usuarios,
              Auditoria auditoria, Clock relogio) {
        this.jdbc = jdbc;
        this.viagens = viagens;
        this.despesas = despesas;
        this.usuarios = usuarios;
        this.auditoria = auditoria;
        this.relogio = relogio;
    }

    /** Grava os conflitos de uma operação, na MESMA transação do efeito dela. Devolve os IDs, na ordem. */
    List<UUID> registrar(UsuarioAutenticado ator, UUID operacaoId, String entidade, UUID entidadeId, UUID viagemId,
                         List<CamposComBase.CampoEmConflito> conflitos, UUID alteradoPor, Instant alteradoEm) {
        List<UUID> ids = new ArrayList<>();
        OffsetDateTime agora = OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC);
        for (var c : conflitos) {
            UUID id = UUID.randomUUID();
            jdbc.sql("""
                    INSERT INTO conflitos (id, entidade, entidade_id, viagem_id, campo, valor_base, valor_servidor,
                        valor_proposto, operacao_id, proposto_por, dispositivo_id, servidor_alterado_por,
                        servidor_alterado_em, criado_em)
                    VALUES (:id, :entidade, :entidadeId, :viagemId, :campo, to_jsonb(CAST(:base AS text)),
                        to_jsonb(CAST(:servidor AS text)), to_jsonb(CAST(:proposto AS text)), :operacao, :por,
                        :dispositivo, :alteradoPor, :alteradoEm, :agora)
                    """)
                .param("id", id).param("entidade", entidade).param("entidadeId", entidadeId)
                .param("viagemId", viagemId).param("campo", c.campo()).param("base", c.base())
                .param("servidor", c.servidor()).param("proposto", c.proposto()).param("operacao", operacaoId)
                .param("por", ator.usuarioId()).param("dispositivo", ator.dispositivoId())
                .param("alteradoPor", alteradoPor)
                .param("alteradoEm", alteradoEm == null ? null : OffsetDateTime.ofInstant(alteradoEm, ZoneOffset.UTC))
                .param("agora", agora)
                .update();
            ids.add(id);
        }
        return ids;
    }

    @Transactional(readOnly = true)
    public long contarAbertos(UsuarioAutenticado ator) {
        ator.exigirGestor();
        return jdbc.sql("SELECT count(*) FROM conflitos WHERE situacao = 'ABERTO'").query(Long.class).single();
    }

    @Transactional(readOnly = true)
    public List<ConflitoParaGestor> abertos(UsuarioAutenticado ator) {
        ator.exigirGestor();
        List<Linha> linhas = jdbc.sql("""
                SELECT id, entidade, entidade_id, viagem_id, campo, valor_base #>> '{}' AS base,
                       valor_servidor #>> '{}' AS servidor, valor_proposto #>> '{}' AS proposto, proposto_por,
                       servidor_alterado_por, servidor_alterado_em, criado_em
                  FROM conflitos WHERE situacao = 'ABERTO' ORDER BY criado_em, campo
                """)
            .query((rs, i) -> new Linha(rs.getObject("id", UUID.class), rs.getString("entidade"),
                rs.getObject("entidade_id", UUID.class), rs.getObject("viagem_id", UUID.class),
                rs.getString("campo"), rs.getString("base"), rs.getString("servidor"), rs.getString("proposto"),
                rs.getObject("proposto_por", UUID.class), rs.getObject("servidor_alterado_por", UUID.class),
                instante(rs.getObject("servidor_alterado_em", OffsetDateTime.class)),
                instante(rs.getObject("criado_em", OffsetDateTime.class))))
            .list();

        Set<UUID> pessoas = new HashSet<>();
        linhas.forEach(l -> {
            pessoas.add(l.propostoPor());
            if (l.alteradoPor() != null) {
                pessoas.add(l.alteradoPor());
            }
        });
        Map<UUID, UsuariosParaOutrosModulos.Pessoa> nomes = usuarios.buscarVarios(pessoas);
        Map<UUID, Map<String, String>> viagensLidas = new HashMap<>();
        Map<UUID, Map<String, String>> despesasLidas = new HashMap<>();
        List<ConflitoParaGestor> r = new ArrayList<>();
        for (Linha l : linhas) {
            Map<String, String> v = viagensLidas.computeIfAbsent(l.viagemId(), viagens::valoresDosCampos);
            Map<String, String> atual = l.entidade().equals("VIAGEM") ? v
                : despesasLidas.computeIfAbsent(l.entidadeId(), despesas::valoresDosCampos);
            String contexto = l.entidade().equals("DESPESA") ? "Despesa: " + atual.get("categoria") : null;
            r.add(new ConflitoParaGestor(l.id(), l.entidade(), l.entidadeId(), l.viagemId(),
                v.get("origem") + " → " + v.get("destino"), l.campo(), l.base(), l.servidor(), atual.get(l.campo()),
                l.proposto(), nome(nomes, l.propostoPor()), l.criadoEm(), nome(nomes, l.alteradoPor()),
                l.alteradoEm(), contexto));
        }
        return r;
    }

    /**
     * @param atualVisto o valor atual que a tela mostrava. Se o servidor mudou desde então, a resolução é recusada
     *                   (409): decidir em cima de um valor velho poderia apagar uma alteração sem ninguém ver.
     */
    @Transactional
    public void resolver(UsuarioAutenticado ator, UUID id, Resolucao resolucao, String valorManual,
                         String atualVisto, String justificativa) {
        ator.exigirGestor();
        if (resolucao == null) {
            throw ErroAplicacao.dadosInvalidos("RESOLUCAO_OBRIGATORIA", "Escolha como resolver o conflito.");
        }
        if (justificativa == null || justificativa.strip().length() < 5) {
            throw ErroAplicacao.dadosInvalidos("JUSTIFICATIVA_OBRIGATORIA",
                "Informe a justificativa da decisão (pelo menos 5 caracteres).");
        }
        Linha l = jdbc.sql("""
                SELECT id, entidade, entidade_id, viagem_id, campo, valor_base #>> '{}' AS base,
                       valor_servidor #>> '{}' AS servidor, valor_proposto #>> '{}' AS proposto, proposto_por,
                       servidor_alterado_por, servidor_alterado_em, criado_em, situacao
                  FROM conflitos WHERE id = :id FOR UPDATE
                """)
            .param("id", id)
            .query((rs, i) -> {
                if (!"ABERTO".equals(rs.getString("situacao"))) {
                    throw ErroAplicacao.conflito("CONFLITO_JA_RESOLVIDO", "Este conflito já foi resolvido.");
                }
                return new Linha(rs.getObject("id", UUID.class), rs.getString("entidade"),
                    rs.getObject("entidade_id", UUID.class), rs.getObject("viagem_id", UUID.class),
                    rs.getString("campo"), rs.getString("base"), rs.getString("servidor"), rs.getString("proposto"),
                    rs.getObject("proposto_por", UUID.class), null, null, null);
            })
            .optional()
            .orElseThrow(() -> ErroAplicacao.naoEncontrado("Conflito não encontrado."));

        boolean viagem = l.entidade().equals("VIAGEM");
        String atual = (viagem ? viagens.valoresDosCampos(l.entidadeId())
            : despesas.valoresDosCampos(l.entidadeId())).get(l.campo());
        String finalEscolhido = switch (resolucao) {
            case MANTER_SERVIDOR -> atual;
            case APLICAR_PROPOSTO -> l.proposto();
            case VALOR_MANUAL -> CamposComBase.vazioComoNulo(valorManual);
        };
        if (resolucao != Resolucao.MANTER_SERVIDOR
            && !CamposComBase.iguais(atual, finalEscolhido, numerico(l.campo()))) {
            if (!CamposComBase.iguais(atual, atualVisto, numerico(l.campo()))) {
                throw ErroAplicacao.conflito("VALOR_MUDOU",
                    "O valor deste campo mudou desde que você abriu a tela. Recarregue e decida de novo.");
            }
            Map<String, CamposComBase.Campo> campo = Map.of(l.campo(), new CamposComBase.Campo(atual, finalEscolhido));
            var r = viagem ? viagens.editarPorCampos(ator, l.entidadeId(), campo, justificativa.strip())
                : despesas.corrigirPorCampos(ator, l.entidadeId(), campo, justificativa.strip());
            if (!r.conflitos().isEmpty()) {
                throw ErroAplicacao.conflito("VALOR_MUDOU",
                    "O valor deste campo mudou durante a resolução. Recarregue e decida de novo.");
            }
        }

        jdbc.sql("""
                UPDATE conflitos SET situacao = 'RESOLVIDO', resolucao = :resolucao,
                       valor_final = to_jsonb(CAST(:final AS text)), resolvido_por = :por, resolvido_em = :agora,
                       justificativa = :justificativa
                 WHERE id = :id
                """)
            .param("resolucao", resolucao.name()).param("final", finalEscolhido).param("por", ator.usuarioId())
            .param("agora", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
            .param("justificativa", limitar(justificativa.strip(), 500)).param("id", id)
            .update();

        Map<String, Object> antes = new LinkedHashMap<>();
        antes.put("entidade", l.entidade());
        antes.put("entidadeId", l.entidadeId().toString());
        antes.put("campo", l.campo());
        antes.put("base", l.base());
        antes.put("servidor", l.servidor());
        antes.put("atual", atual);
        antes.put("proposto", l.proposto());
        Map<String, Object> depois = new LinkedHashMap<>();
        depois.put("resolucao", resolucao.name());
        depois.put("valorFinal", finalEscolhido);
        auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "CONFLITO", id,
            "RESOLUCAO").comAntesEDepois(antes, depois).comJustificativa(justificativa.strip()));
    }

    private static boolean numerico(String campo) {
        return Set.of("pesoKg", "valorFrete", "kmInicial", "kmFinal", "valor", "litros").contains(campo);
    }

    private static String nome(Map<UUID, UsuariosParaOutrosModulos.Pessoa> nomes, UUID id) {
        if (id == null) {
            return null;
        }
        var p = nomes.get(id);
        return p == null ? null : p.nome();
    }

    private static Instant instante(OffsetDateTime t) {
        return t == null ? null : t.toInstant();
    }

    private static String limitar(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

}
