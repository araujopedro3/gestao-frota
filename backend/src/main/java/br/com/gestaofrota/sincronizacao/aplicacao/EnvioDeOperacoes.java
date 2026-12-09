package br.com.gestaofrota.sincronizacao.aplicacao;

import br.com.gestaofrota.auditoria.aplicacao.Auditoria;
import br.com.gestaofrota.compartilhado.aplicacao.CamposComBase;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.compartilhado.dominio.Dinheiro;
import br.com.gestaofrota.financeiro.aplicacao.Despesas;
import br.com.gestaofrota.financeiro.aplicacao.Recebimentos;
import br.com.gestaofrota.frota.aplicacao.GestaoDeCaminhoes;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import br.com.gestaofrota.viagens.aplicacao.ExecucaoDeViagens;
import br.com.gestaofrota.viagens.aplicacao.GestaoDeViagens;
import br.com.gestaofrota.viagens.aplicacao.Quilometragem;
import br.com.gestaofrota.viagens.aplicacao.ViagensParaSincronizacao;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code POST /api/sync/push} (SINCRONIZACAO.md §3). O aparelho manda OPERAÇÕES com intenção ("iniciar com KM
 * 81.000"); o servidor revalida cada uma contra o estado atual, usando os mesmos casos de uso da tela online.
 *
 * <p>Cada operação roda na SUA transação, e o registro em {@code operacoes_processadas} vai na mesma transação do
 * efeito. Se a conexão cair no meio de um lote de 10 depois de 6 gravadas, o reenvio das 10 devolve as 6 primeiras
 * como {@code repetida} e processa só as 4 restantes (cenário B).
 */
@Service
public class EnvioDeOperacoes {

    public static final int LIMITE_DO_LOTE = 100;
    static final int VERSAO_FORMATO = 1;

    public record Operacao(UUID id, UUID usuarioId, UUID dispositivoId, String tipo, String entidade, UUID entidadeId,
                           List<UUID> dependeDe, OffsetDateTime criadoEmDispositivo, Integer versaoFormato,
                           JsonNode dados) {
    }

    public enum Situacao { ACEITA, REJEITADA, CONFLITO, ADIADA }

    /** O que volta ao aparelho para cada operação (§3.5). Campos nulos não são enviados. */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public record Resultado(UUID id, Situacao situacao, Boolean repetida, List<String> avisos, String codigo,
                            String mensagem, String sugestao, List<UUID> conflitos, List<String> aplicados) {

        static Resultado aceita(UUID id, List<String> avisos) {
            return new Resultado(id, Situacao.ACEITA, null, avisos.isEmpty() ? null : avisos, null, null, null, null,
                null);
        }

        static Resultado rejeitada(UUID id, String codigo, String mensagem) {
            return new Resultado(id, Situacao.REJEITADA, null, null, codigo, mensagem, SUGESTOES.get(codigo), null,
                null);
        }

        /** Parte aplicada (campos sem disputa) e parte aguardando o gestor (§3.5). */
        static Resultado emConflito(UUID id, List<UUID> conflitos, List<String> aplicados, List<String> avisos) {
            return new Resultado(id, Situacao.CONFLITO, null, avisos.isEmpty() ? null : avisos, "CONFLITO",
                "Outra pessoa mudou o mesmo dado enquanto você estava sem conexão. O gestor vai decidir qual valor fica.",
                null, conflitos, aplicados);
        }

        Resultado comoRepetida() {
            return new Resultado(id, situacao, true, avisos, codigo, mensagem, sugestao, conflitos, aplicados);
        }
    }

    /** Efeito de uma operação aceita: avisos e, se houve, os campos em disputa. */
    private record Efeito(List<String> avisos, List<UUID> conflitos, List<String> aplicados) {

        static Efeito de(List<String> avisos) {
            return new Efeito(avisos, List.of(), List.of());
        }
    }

    /** O que fazer diante de cada recusa: a tela de pendências do motorista mostra isto (§7). */
    static final Map<String, String> SUGESTOES = Map.ofEntries(
        Map.entry("VIAGEM_CANCELADA", "Avise o gestor; ele pode lançar a despesa como administrativa."),
        Map.entry("VIAGEM_JA_INICIADA", "Confira os valores registrados. Se estiverem errados, peça ao gestor para corrigir o KM."),
        Map.entry("VIAGEM_JA_FINALIZADA", "Confira os valores registrados. Se estiverem errados, peça ao gestor para corrigir o KM."),
        Map.entry("VIAGEM_NAO_EM_ANDAMENTO", "Despesas só entram com a viagem em andamento. Avise o gestor."),
        Map.entry("DESPESA_ALTERADA", "Confira a despesa atualizada e, se ainda precisar, corrija de novo."),
        Map.entry("CAMINHAO_EM_USO", "O caminhão está em outra viagem em andamento. Avise o gestor."),
        Map.entry("MOTORISTA_EM_VIAGEM", "Finalize a outra viagem em andamento antes de iniciar esta."),
        Map.entry("NAO_ENCONTRADO", "A viagem pode ter sido passada para outro motorista. Avise o gestor."),
        Map.entry("KM_FINAL_MENOR_QUE_INICIAL", "Confira o KM do painel e lance de novo."),
        Map.entry("CHEGADA_ANTES_DA_SAIDA", "Confira a data de chegada e lance de novo."),
        Map.entry("FRETE_ABAIXO_DO_RECEBIDO", "Confira os recebimentos da viagem antes de baixar o frete."),
        Map.entry("RECEBIDO_ACIMA_DO_FRETE", "Confira o frete e os recebimentos já lançados."),
        Map.entry("CAMINHAO_ALTERADO", "Abra o caminhão, confira os dados atuais e edite de novo."),
        Map.entry("PLACA_JA_CADASTRADA", "Já existe um caminhão com esta placa. Confira a lista de caminhões."));

    private record Registrada(byte[] hash, Resultado resultado) {
    }

    private final br.com.gestaofrota.usuarios.aplicacao.UsuariosParaOutrosModulos usuarios;
    private final ExecucaoDeViagens execucao;
    private final GestaoDeViagens gestao;
    private final ViagensParaSincronizacao viagens;
    private final Conflitos conflitos;
    private final Despesas despesas;
    private final Recebimentos recebimentos;
    private final GestaoDeCaminhoes caminhoes;
    private final Quilometragem quilometragem;
    private final Auditoria auditoria;
    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final TransactionTemplate transacao;
    private final Clock relogio;

    EnvioDeOperacoes(br.com.gestaofrota.usuarios.aplicacao.UsuariosParaOutrosModulos usuarios,
                     ExecucaoDeViagens execucao, GestaoDeViagens gestao, ViagensParaSincronizacao viagens,
                     Conflitos conflitos, Despesas despesas, Recebimentos recebimentos, GestaoDeCaminhoes caminhoes,
                     Quilometragem quilometragem, Auditoria auditoria, JdbcClient jdbc,
                     JsonMapper json, TransactionTemplate transacao, Clock relogio) {
        this.recebimentos = recebimentos;
        this.caminhoes = caminhoes;
        this.quilometragem = quilometragem;
        this.usuarios = usuarios;
        this.execucao = execucao;
        this.gestao = gestao;
        this.viagens = viagens;
        this.conflitos = conflitos;
        this.despesas = despesas;
        this.auditoria = auditoria;
        this.jdbc = jdbc;
        this.json = json;
        this.transacao = transacao;
        this.relogio = relogio;
    }

    /** Sem {@code @Transactional} de propósito: cada operação abre e fecha a própria transação. */
    public List<Resultado> processar(UsuarioAutenticado ator, List<Operacao> lote) {
        if (lote == null || lote.isEmpty()) {
            return List.of();
        }
        if (lote.size() > LIMITE_DO_LOTE) {
            throw ErroAplicacao.dadosInvalidos("LOTE_GRANDE", "Envie no máximo " + LIMITE_DO_LOTE + " operações por vez.");
        }
        UUID aparelho = usuarios.identificadorDoAparelho(ator.dispositivoId());
        List<Resultado> resultados = new ArrayList<>();
        for (Operacao op : lote) {
            resultados.add(processarUma(ator, aparelho, op));
        }
        return resultados;
    }

    private Resultado processarUma(UsuarioAutenticado ator, UUID aparelho, Operacao op) {
        if (op.id() == null || op.entidadeId() == null || op.tipo() == null) {
            return Resultado.rejeitada(op.id(), "OPERACAO_INVALIDA", "Operação sem identificador, tipo ou entidade.");
        }
        // §3.6: a identidade vem do token. Uma operação "em nome" de outra pessoa ou de outro aparelho é recusada
        // sem processar, e a tentativa fica na auditoria.
        if (!ator.usuarioId().equals(op.usuarioId()) || !aparelho.equals(op.dispositivoId())) {
            transacao.executeWithoutResult(s -> auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(),
                    ator.dispositivoId(), "OPERACAO", op.id(), "IDENTIDADE_INVALIDA")
                .comAntesEDepois(null, mapa("usuarioInformado", op.usuarioId(), "dispositivoInformado",
                    op.dispositivoId(), "tipo", op.tipo()))));
            return Resultado.rejeitada(op.id(), "IDENTIDADE_INVALIDA",
                "Esta operação foi criada por outro usuário ou outro aparelho e não pode ser enviada por você.");
        }
        if (op.versaoFormato() == null || op.versaoFormato() != VERSAO_FORMATO) {
            return Resultado.rejeitada(op.id(), "FORMATO_NAO_SUPORTADO",
                "Esta versão do aplicativo é antiga demais. Atualize o aplicativo.");
        }

        byte[] hash = HashDeOperacao.calcular(json, op.tipo(), op.entidadeId(), op.dados());
        Optional<Registrada> anterior = buscar(ator.usuarioId(), op.id());
        if (anterior.isPresent()) {
            return jaRecebida(ator, op, hash, anterior.get());
        }
        // §3.4: depende de algo que o servidor ainda não processou (nem neste lote): fica para a próxima rodada.
        for (UUID dependencia : op.dependeDe() == null ? List.<UUID>of() : op.dependeDe()) {
            if (buscar(ator.usuarioId(), dependencia).isEmpty()) {
                return new Resultado(op.id(), Situacao.ADIADA, null, null, "DEPENDENCIA_PENDENTE",
                    "Aguardando uma operação anterior.", null, null, null);
            }
        }

        try {
            return transacao.execute(s -> {
                Efeito ef = executar(ator, op);
                Resultado r = ef.conflitos().isEmpty() ? Resultado.aceita(op.id(), ef.avisos())
                    : Resultado.emConflito(op.id(), ef.conflitos(), ef.aplicados(), ef.avisos());
                registrar(ator, op, hash, r, null);
                return r;
            });
        } catch (ErroAplicacao e) {
            if (e.codigo().equals("VIAGEM_JA_INICIADA") || e.codigo().equals("VIAGEM_JA_FINALIZADA")) {
                try {
                    return transacao.execute(s -> transicaoEmConflito(ator, op, hash,
                        e.codigo().equals("VIAGEM_JA_INICIADA")));
                } catch (DataIntegrityViolationException corrida) {
                    return depoisDaCorrida(ator, op, hash, corrida);
                }
            }
            // A transação do efeito foi desfeita; a recusa é registrada em outra, junto com os dados da operação
            // (para a lista de pendências do gestor, Fase 6).
            Resultado r = Resultado.rejeitada(op.id(), e.codigo(), e.getMessage());
            try {
                transacao.executeWithoutResult(s -> registrar(ator, op, hash, r, op.dados()));
            } catch (DataIntegrityViolationException corrida) {
                return depoisDaCorrida(ator, op, hash, corrida);
            }
            return r;
        } catch (DataIntegrityViolationException e) {
            return depoisDaCorrida(ator, op, hash, e);
        }
    }

    /**
     * Duas requisições trouxeram a mesma operação ao mesmo tempo: a primeira gravou, a segunda bateu no índice
     * único e teve TUDO desfeito (efeito e registro estão na mesma transação). Devolve o resultado da primeira.
     */
    private Resultado depoisDaCorrida(UsuarioAutenticado ator, Operacao op, byte[] hash, DataIntegrityViolationException e) {
        return buscar(ator.usuarioId(), op.id()).map(r -> jaRecebida(ator, op, hash, r)).orElseThrow(() -> e);
    }

    /** Cenário H: mesmo ID, outro conteúdo. Nunca executa; registra a ocorrência na auditoria. */
    private Resultado jaRecebida(UsuarioAutenticado ator, Operacao op, byte[] hash, Registrada anterior) {
        if (Arrays.equals(anterior.hash(), hash)) {
            return anterior.resultado().comoRepetida();
        }
        transacao.executeWithoutResult(s -> auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(),
            ator.dispositivoId(), "OPERACAO", op.id(), "CONTEUDO_DIVERGENTE").comAntesEDepois(null,
            mapa("tipo", op.tipo(), "entidadeId", op.entidadeId()))));
        return Resultado.rejeitada(op.id(), "CONTEUDO_DIVERGENTE",
            "Esta operação já foi recebida com outro conteúdo. Nada foi alterado.");
    }

    // ------------------------------------------------------------------ execução de cada tipo (§3.2)

    private Efeito executar(UsuarioAutenticado ator, Operacao op) {
        JsonNode d = op.dados() == null ? json.createObjectNode() : op.dados();
        Instant noAparelho = op.criadoEmDispositivo() == null ? null : op.criadoEmDispositivo().toInstant();
        return switch (op.tipo()) {
            case "INICIAR_VIAGEM" -> {
                exigirEntidade(op, "VIAGEM");
                yield Efeito.de(execucao.iniciar(ator, op.entidadeId(), new ExecucaoDeViagens.Transicao(
                    inteiro(d, "kmInicial", "km"), data(d, "dataSaida", "data"), texto(d, "justificativa"),
                    noAparelho)).avisos());
            }
            case "FINALIZAR_VIAGEM" -> {
                exigirEntidade(op, "VIAGEM");
                yield Efeito.de(execucao.finalizar(ator, op.entidadeId(), new ExecucaoDeViagens.Transicao(
                    inteiro(d, "kmFinal", "km"), data(d, "dataChegada", "data"), texto(d, "justificativa"),
                    noAparelho, texto(d, "observacao"))).avisos());
            }
            case "REGISTRAR_DESPESA" -> {
                exigirEntidade(op, "DESPESA");
                Map<String, String> campos = new LinkedHashMap<>();
                for (String c : List.of("categoria", "valor", "litros", "data", "descricao", "responsavelId")) {
                    campos.put(c, texto(d, c));
                }
                yield Efeito.de(despesas.lancarDeTexto(ator, uuid(d, "viagemId"), op.entidadeId(), campos,
                    noAparelho, texto(d, "justificativa")).avisos());
            }
            case "CORRIGIR_DESPESA" -> {
                exigirEntidade(op, "DESPESA");
                var r = despesas.corrigirPorCampos(ator, op.entidadeId(), campos(d), texto(d, "justificativa"));
                yield comConflitos(ator, op, "DESPESA", despesas.viagemDa(op.entidadeId()), r);
            }
            case "CANCELAR_DESPESA" -> {
                exigirEntidade(op, "DESPESA");
                despesas.cancelar(ator, op.entidadeId(), texto(d, "motivo"));
                yield Efeito.de(List.of());
            }
            case "ALTERAR_VIAGEM" -> {
                exigirEntidade(op, "VIAGEM");
                var r = gestao.editarPorCampos(ator, op.entidadeId(), campos(d), texto(d, "justificativa"));
                yield comConflitos(ator, op, "VIAGEM", op.entidadeId(), r);
            }
            // ---- gestor offline (Fase 6, etapa 2). Cada caso de uso confere o papel (exigirGestor).
            case "CRIAR_VIAGEM" -> {
                exigirEntidade(op, "VIAGEM");
                Map<String, String> c = new LinkedHashMap<>();
                for (String k : List.of("motoristaId", "caminhaoId", "cliente", "origem", "destino", "carga", "pesoKg",
                    "observacoes", "valorFrete", "coletaLocal", "coletaEndereco", "coletaInfo", "entregaLocal",
                    "entregaEndereco", "entregaInfo", "dataPrevistaEntrega", "valorCarga", "outrosValores",
                    "outrosValoresDescricao")) {
                    c.put(k, texto(d, k));
                }
                yield Efeito.de(gestao.criarDeTexto(ator, op.entidadeId(), c).avisos());
            }
            case "CANCELAR_VIAGEM" -> {
                exigirEntidade(op, "VIAGEM");
                gestao.cancelar(ator, op.entidadeId(), texto(d, "motivo"));
                yield Efeito.de(List.of());
            }
            case "ACEITAR_DIVERGENCIA_KM" -> {
                exigirEntidade(op, "REGISTRO_KM");
                quilometragem.aceitar(ator, op.entidadeId(), texto(d, "justificativa"));
                yield Efeito.de(List.of());
            }
            case "REGISTRAR_RECEBIMENTO" -> {
                exigirEntidade(op, "RECEBIMENTO");
                recebimentos.registrarDeTexto(ator, uuid(d, "viagemId"), op.entidadeId(), texto(d, "valor"),
                    texto(d, "data"), texto(d, "forma"), texto(d, "descricao"));
                yield Efeito.de(List.of());
            }
            case "ESTORNAR_RECEBIMENTO" -> {
                exigirEntidade(op, "RECEBIMENTO");
                recebimentos.estornar(ator, op.entidadeId(), texto(d, "motivo"));
                yield Efeito.de(List.of());
            }
            case "CRIAR_CAMINHAO" -> {
                exigirEntidade(op, "CAMINHAO");
                Integer km = d.hasNonNull("kmAtual") ? inteiro(d, "kmAtual") : null;
                int ano;
                try {
                    ano = Integer.parseInt(String.valueOf(texto(d, "ano")).strip());
                } catch (NumberFormatException e) {
                    throw ErroAplicacao.dadosInvalidos("ANO_INVALIDO", "Ano inválido.");
                }
                caminhoes.cadastrar(ator, op.entidadeId(), new GestaoDeCaminhoes.DadosCaminhao(texto(d, "placa"),
                    texto(d, "modelo"), ano, Dinheiro.ler(texto(d, "capacidadeKg"), "capacidadeKg"), km));
                yield Efeito.de(List.of());
            }
            case "ALTERAR_CAMINHAO" -> {
                exigirEntidade(op, "CAMINHAO");
                caminhoes.editarPorCampos(ator, op.entidadeId(), campos(d));
                yield Efeito.de(List.of());
            }
            case "DESATIVAR_CAMINHAO" -> {
                exigirEntidade(op, "CAMINHAO");
                caminhoes.desativar(ator, op.entidadeId());
                yield Efeito.de(List.of());
            }
            case "REATIVAR_CAMINHAO" -> {
                exigirEntidade(op, "CAMINHAO");
                caminhoes.reativar(ator, op.entidadeId());
                yield Efeito.de(List.of());
            }
            default -> throw ErroAplicacao.regra("TIPO_NAO_SUPORTADO",
                "Esta operação não pode ser feita sem conexão. Faça-a pela tela, com internet.");
        };
    }

    /** {@code {"campos": {"valorFrete": {"base": "10000.00", "novo": "11000.00"}}}} (§6.1). */
    private static Map<String, CamposComBase.Campo> campos(JsonNode d) {
        JsonNode c = d.path("campos");
        if (!c.isObject() || c.isEmpty()) {
            throw ErroAplicacao.dadosInvalidos("NADA_A_CORRIGIR", "Nenhum campo para alterar.");
        }
        Map<String, CamposComBase.Campo> campos = new LinkedHashMap<>();
        for (String nome : c.propertyNames()) {
            campos.put(nome, new CamposComBase.Campo(texto(c.get(nome), "base"), texto(c.get(nome), "novo")));
        }
        return campos;
    }

    private Efeito comConflitos(UsuarioAutenticado ator, Operacao op, String entidade, UUID viagemId,
                                CamposComBase.ResultadoPorCampos r) {
        List<UUID> ids = r.conflitos().isEmpty() ? List.of() : conflitos.registrar(ator, op.id(), entidade,
            op.entidadeId(), viagemId, r.conflitos(), r.alteradoPor(), r.alteradoEm());
        return new Efeito(r.avisos(), ids, r.aplicados());
    }

    /**
     * A viagem já foi iniciada/finalizada por outra pessoa com outros valores (ex.: o gestor finalizou em nome do
     * motorista com KM 82.300 e chega a finalização offline do motorista com 82.250). Fase 6: em vez de recusa,
     * um conflito por campo diferente (KM e/ou data), para o gestor decidir. A base é "vazio": o aparelho via a
     * viagem ainda sem esse registro.
     */
    private Resultado transicaoEmConflito(UsuarioAutenticado ator, Operacao op, byte[] hash, boolean inicio) {
        JsonNode d = op.dados() == null ? json.createObjectNode() : op.dados();
        var registrada = viagens.transicao(op.entidadeId(), inicio);
        String campoKm = inicio ? "kmInicial" : "kmFinal";
        String campoData = inicio ? "dataSaida" : "dataChegada";
        String kmProposto = String.valueOf(inteiro(d, campoKm, "km"));
        String dataProposta = data(d, campoData, "data").toString();
        String kmServidor = registrada.km() == null ? null : registrada.km().toString();
        String dataServidor = registrada.data() == null ? null : registrada.data().toString();
        List<CamposComBase.CampoEmConflito> lista = new ArrayList<>();
        if (!CamposComBase.iguais(kmServidor, kmProposto, true)) {
            lista.add(new CamposComBase.CampoEmConflito(campoKm, null, kmServidor, kmProposto));
        }
        if (!CamposComBase.iguais(dataServidor, dataProposta, false)) {
            lista.add(new CamposComBase.CampoEmConflito(campoData, null, dataServidor, dataProposta));
        }
        // Corrida: entre a recusa e esta leitura, os valores ficaram iguais aos pedidos. É o mesmo fato.
        Resultado r = lista.isEmpty() ? Resultado.aceita(op.id(), List.of())
            : Resultado.emConflito(op.id(), conflitos.registrar(ator, op.id(), "VIAGEM", op.entidadeId(),
                op.entidadeId(), lista, registrada.por(), registrada.em()), List.of(), List.of());
        registrar(ator, op, hash, r, null);
        return r;
    }

    // ------------------------------------------------------------------ operacoes_processadas

    private Optional<Registrada> buscar(UUID usuarioId, UUID operacaoId) {
        return jdbc.sql("""
                SELECT hash_operacao, resultado::text AS resultado FROM operacoes_processadas
                 WHERE usuario_id = :u AND operacao_id = :o
                """)
            .param("u", usuarioId).param("o", operacaoId)
            .query((rs, i) -> new Registrada(rs.getBytes("hash_operacao"),
                json.readValue(rs.getString("resultado"), Resultado.class)))
            .optional();
    }

    private void registrar(UsuarioAutenticado ator, Operacao op, byte[] hash, Resultado r, JsonNode dadosSeRecusada) {
        jdbc.sql("""
                INSERT INTO operacoes_processadas (id, usuario_id, dispositivo_id, operacao_id, tipo_operacao,
                    entidade, entidade_id, hash_operacao, status_processamento, resultado, codigo_erro,
                    mensagem_erro, dados, criado_em_dispositivo, processado_em)
                VALUES (:id, :u, :d, :o, :tipo, :entidade, :entidadeId, :hash, :status, CAST(:resultado AS jsonb),
                    :codigo, :mensagem, CAST(:dados AS jsonb), :noAparelho, :agora)
                """)
            .param("id", UUID.randomUUID()).param("u", ator.usuarioId()).param("d", ator.dispositivoId())
            .param("o", op.id()).param("tipo", limitar(op.tipo(), 30))
            .param("entidade", limitar(op.entidade() == null ? "?" : op.entidade(), 20))
            .param("entidadeId", op.entidadeId()).param("hash", hash).param("status", r.situacao().name())
            .param("resultado", json.writeValueAsString(r)).param("codigo", r.codigo())
            .param("mensagem", limitar(r.mensagem(), 500))
            .param("dados", dadosSeRecusada == null ? null : json.writeValueAsString(dadosSeRecusada))
            .param("noAparelho", op.criadoEmDispositivo())
            .param("agora", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
            .update();
    }

    // ------------------------------------------------------------------ leitura dos dados da operação

    private static void exigirEntidade(Operacao op, String esperada) {
        if (!esperada.equals(op.entidade())) {
            throw ErroAplicacao.dadosInvalidos("OPERACAO_INVALIDA", op.tipo() + " deve ser sobre " + esperada + ".");
        }
    }

    private static String texto(JsonNode no, String campo) {
        JsonNode v = no == null ? null : no.get(campo);
        return v == null || v.isNull() ? null : v.asString();
    }

    private static int inteiro(JsonNode d, String... campos) {
        for (String c : campos) {
            JsonNode v = d.get(c);
            if (v != null && !v.isNull()) {
                if (v.isIntegralNumber()) {
                    return v.asInt();
                }
                try {
                    return Integer.parseInt(v.asString().strip());
                } catch (NumberFormatException e) {
                    break;
                }
            }
        }
        throw ErroAplicacao.dadosInvalidos("KM_OBRIGATORIO", "Informe o KM.");
    }

    private static LocalDate data(JsonNode d, String... campos) {
        for (String c : campos) {
            String t = texto(d, c);
            if (t != null) {
                try {
                    return LocalDate.parse(t);
                } catch (RuntimeException e) {
                    throw ErroAplicacao.dadosInvalidos("DATA_INVALIDA", "Data inválida: " + t + ".");
                }
            }
        }
        throw ErroAplicacao.dadosInvalidos("DATA_OBRIGATORIA", "Informe a data.");
    }

    private static UUID uuid(JsonNode d, String campo) {
        try {
            return UUID.fromString(texto(d, campo));
        } catch (RuntimeException e) {
            throw ErroAplicacao.dadosInvalidos("OPERACAO_INVALIDA", "Identificador inválido em " + campo + ".");
        }
    }

    private static String limitar(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    private static Map<String, Object> mapa(Object... pares) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < pares.length; i += 2) {
            m.put((String) pares[i], pares[i + 1] == null ? null : String.valueOf(pares[i + 1]));
        }
        return m;
    }
}
