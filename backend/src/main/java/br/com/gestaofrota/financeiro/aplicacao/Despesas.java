package br.com.gestaofrota.financeiro.aplicacao;

import br.com.gestaofrota.auditoria.aplicacao.Auditoria;
import br.com.gestaofrota.compartilhado.aplicacao.CamposComBase;
import br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.financeiro.dominio.Despesa;
import br.com.gestaofrota.financeiro.dominio.DespesaRepositorio;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import br.com.gestaofrota.usuarios.aplicacao.UsuariosParaOutrosModulos;
import br.com.gestaofrota.viagens.aplicacao.ViagensParaFinanceiro;
import br.com.gestaofrota.viagens.aplicacao.ViagensParaFinanceiro.Status;
import br.com.gestaofrota.viagens.aplicacao.ViagensParaFinanceiro.ViagemFinanceira;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Despesas (§8.3, DS1–DS8). As regras de quem pode o quê:
 * <ul>
 *   <li>Motorista: lança só na própria viagem EM_ANDAMENTO (DS4); corrige e cancela só as que ELE lançou, e só
 *       enquanto a viagem está em andamento (DS5).</li>
 *   <li>Gestor: qualquer viagem; em viagem concluída ou cancelada, com justificativa (DS8).</li>
 * </ul>
 * Toda operação bloqueia a linha da viagem: assim um cancelamento da viagem não "cruza" com uma despesa nova.
 */
@Service
public class Despesas {

    public record NovaDespesa(UUID id, Despesa.Dados dados, Instant ocorridoEm, String justificativa) {
    }

    /**
     * {@code lancadaPorVoce}: só na visão do motorista (Fase 10, D-051), para a tela saber o que ele pode cancelar;
     * nulo na do gestor.
     */
    public record DespesaResumo(UUID id, long versao, UUID viagemId, Despesa.Categoria categoria, BigDecimal valor,
                                BigDecimal litros, java.time.LocalDate data, String descricao, Instant ocorridoEm,
                                boolean cancelada, String motivoCancelamento, UUID responsavelId, UUID criadoPor,
                                Boolean lancadaPorVoce) {

        static DespesaResumo de(Despesa d) {
            return new DespesaResumo(d.getId(), d.getVersao(), d.getViagemId(), d.getCategoria(), d.getValor(),
                d.getLitros(), d.getData(), d.getDescricao(), d.getOcorridoEm(), !d.valida(),
                d.getMotivoCancelamento(), d.getResponsavelId(), d.getCriadoPor(), null);
        }

        /**
         * Visão do motorista: todas as despesas da viagem dele (D-051), mas o responsável pela multa só quando é ele
         * mesmo (D-049), e com a marca do que ele mesmo lançou.
         */
        DespesaResumo vistaPeloMotorista(UUID motoristaId) {
            return new DespesaResumo(id, versao, viagemId, categoria, valor, litros, data, descricao, ocorridoEm,
                cancelada, motivoCancelamento, motoristaId.equals(responsavelId) ? responsavelId : null, criadoPor,
                motoristaId.equals(criadoPor));
        }
    }

    public record ResultadoDespesa(DespesaResumo despesa, List<String> avisos) {
    }

    private final DespesaRepositorio despesas;
    private final ViagensParaFinanceiro viagens;
    private final Auditoria auditoria;
    private final RegistroDeAlteracoes alteracoes;
    private final UsuariosParaOutrosModulos usuarios;
    private final Clock relogio;

    Despesas(DespesaRepositorio despesas, ViagensParaFinanceiro viagens, Auditoria auditoria,
             RegistroDeAlteracoes alteracoes, UsuariosParaOutrosModulos usuarios, Clock relogio) {
        this.despesas = despesas;
        this.viagens = viagens;
        this.auditoria = auditoria;
        this.alteracoes = alteracoes;
        this.usuarios = usuarios;
        this.relogio = relogio;
    }

    /** O resumo como esta pessoa pode ver (o gestor vê tudo). */
    private static DespesaResumo resumo(UsuarioAutenticado ator, Despesa d) {
        DespesaResumo r = DespesaResumo.de(d);
        return ator.ehMotorista() ? r.vistaPeloMotorista(ator.usuarioId()) : r;
    }

    /**
     * Fase 10 (D-049): só o gestor escolhe o responsável, e ele precisa ser um usuário cadastrado (ativo ou não: um
     * ex-motorista continua respondendo pela multa que tomou). O motorista nunca muda o responsável; numa correção
     * dele, o responsável atual é mantido.
     */
    private Despesa.Dados conferirResponsavel(UsuarioAutenticado ator, Despesa.Dados dados, UUID atual) {
        if (ator.ehMotorista()) {
            if (dados.responsavelId() != null && !dados.responsavelId().equals(atual)) {
                throw ErroAplicacao.regra("RESPONSAVEL_SO_GESTOR", "Só o gestor define quem responde pela multa.");
            }
            return dados.comResponsavel(atual);
        }
        if (dados.responsavelId() != null && dados.categoria() == Despesa.Categoria.MULTA) {
            if (usuarios.buscarVarios(List.of(dados.responsavelId())).isEmpty()) {
                throw ErroAplicacao.dadosInvalidos("RESPONSAVEL_INVALIDO", "Responsável não encontrado.");
            }
        }
        return dados;
    }

    /** Pull do gestor (Fase 6): todas as despesas, inclusive canceladas e administrativas. */
    @Transactional(readOnly = true)
    public List<UUID> idsParaSincronizacao() {
        return despesas.findAll(org.springframework.data.domain.Sort.by("id")).stream().map(Despesa::getId).toList();
    }

    @Transactional(readOnly = true)
    public List<DespesaResumo> porIds(java.util.Collection<UUID> ids) {
        return ids.isEmpty() ? List.of() : despesas.findAllById(ids).stream().map(DespesaResumo::de).toList();
    }

    /** Fase 10 (D-051): o motorista vê todas as despesas da viagem dele, inclusive as do gestor e as canceladas. */
    @Transactional(readOnly = true)
    public List<DespesaResumo> listar(UsuarioAutenticado ator, UUID viagemId) {
        if (ator.ehMotorista()) {
            viagens.buscarDoMotorista(viagemId, ator.usuarioId());
            return despesas.findByViagemIdOrderByDataAscCriadoEmAsc(viagemId).stream()
                .map(d -> resumo(ator, d)).toList();
        }
        viagens.buscar(viagemId);
        return despesas.findByViagemIdOrderByDataAscCriadoEmAsc(viagemId).stream().map(DespesaResumo::de).toList();
    }

    @Transactional
    public ResultadoDespesa lancar(UsuarioAutenticado ator, UUID viagemId, NovaDespesa n) {
        ViagemFinanceira v = ator.ehMotorista()
            ? viagens.bloquearDoMotorista(viagemId, ator.usuarioId())
            : viagens.bloquear(viagemId);
        exigirPermissao(ator, v, n.justificativa());
        UUID id = n.id() != null ? n.id() : UUID.randomUUID();
        if (despesas.existsById(id)) {
            throw ErroAplicacao.conflito("ID_JA_USADO", "Já existe uma despesa com este identificador.");
        }
        Despesa d = new Despesa(id, viagemId, conferirResponsavel(ator, n.dados(), null), n.ocorridoEm(),
            ator.usuarioId(), relogio.instant());
        despesas.saveAndFlush(d);
        var registro = Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "DESPESA", d.getId(), "LANCAMENTO")
            .comAntesEDepois(null, retrato(d));
        auditoria.registrar(justificar(registro, ator, v, n.justificativa()));
        registrarAlteracao(d, v);
        return new ResultadoDespesa(resumo(ator, d), avisos(v, d));
    }

    @Transactional
    public ResultadoDespesa corrigir(UsuarioAutenticado ator, UUID despesaId, long versao, Despesa.Dados dados,
                                     String justificativa) {
        Despesa d = encontrar(despesaId);
        ViagemFinanceira v = bloquearParaAlterar(ator, d);
        exigirPermissao(ator, v, justificativa);
        if (d.getVersao() != versao) {
            throw ErroAplicacao.conflito("VERSAO_DESATUALIZADA",
                "Esta despesa foi alterada por outra pessoa. Recarregue para ver a versão atual.");
        }
        return aplicarCorrecao(ator, d, v, dados, justificativa);
    }

    /**
     * Lançamento vindo da sincronização: os campos chegam como texto, no mesmo formato da API
     * ({@code categoria, valor, litros, data, descricao}), e passam pelas mesmas regras do lançamento online.
     */
    @Transactional
    public ResultadoDespesa lancarDeTexto(UsuarioAutenticado ator, UUID viagemId, UUID despesaId,
                                          Map<String, String> campos, Instant noAparelho, String justificativa) {
        return lancar(ator, viagemId, new NovaDespesa(despesaId, deTexto(campos), noAparelho, justificativa));
    }

    static final java.util.Set<String> CAMPOS = java.util.Set.of("categoria", "valor", "litros", "data", "descricao",
        "responsavelId");
    private static final java.util.Set<String> NUMERICOS = java.util.Set.of("valor", "litros");

    /** Valores atuais da despesa em texto (formato da API), para a tela de conflitos. */
    @Transactional(readOnly = true)
    public Map<String, String> valoresDosCampos(UUID despesaId) {
        return comoTexto(encontrar(despesaId));
    }

    /** Viagem a que a despesa pertence (contexto do conflito). */
    @Transactional(readOnly = true)
    public UUID viagemDa(UUID despesaId) {
        return encontrar(despesaId).getViagemId();
    }

    /**
     * Correção com valor-base por campo (SINCRONIZACAO.md §6.1, {@link CamposComBase}). Campo com o valor-base:
     * aplica; já com o novo: nada a fazer; com um terceiro valor: CONFLITO, devolvido para o gestor decidir, sem
     * mexer nesse campo. Campos diferentes não se atrapalham: o motorista corrige o valor e o gestor a descrição,
     * e os dois valem.
     */
    @Transactional
    public CamposComBase.ResultadoPorCampos corrigirPorCampos(UsuarioAutenticado ator, UUID despesaId,
                                                             Map<String, CamposComBase.Campo> campos,
                                                             String justificativa) {
        Despesa d = encontrar(despesaId);
        ViagemFinanceira v = bloquearParaAlterar(ator, d);
        exigirPermissao(ator, v, justificativa);
        if (!d.valida()) {
            throw ErroAplicacao.regra("DESPESA_CANCELADA", "Esta despesa já foi cancelada.");
        }
        for (String nome : campos.keySet()) {
            if (!CAMPOS.contains(nome)) {
                throw ErroAplicacao.dadosInvalidos("CAMPO_DESCONHECIDO", "Campo desconhecido: " + nome + ".");
            }
            if (nome.equals("responsavelId") && ator.ehMotorista()) {
                throw ErroAplicacao.regra("RESPONSAVEL_SO_GESTOR", "Só o gestor define quem responde pela multa.");
            }
        }
        UUID alteradoPor = d.getAtualizadoPor();
        Instant alteradoEm = d.getAtualizadoEm();
        Map<String, String> atual = comoTexto(d);
        var combinacao = CamposComBase.combinar(atual, campos, NUMERICOS);
        List<String> avisos;
        if (combinacao.aplicar().isEmpty()) {
            avisos = avisos(v, d);
        } else {
            Map<String, String> resultado = new LinkedHashMap<>(atual);
            resultado.putAll(combinacao.aplicar());
            avisos = aplicarCorrecao(ator, d, v, deTexto(resultado), justificativa).avisos();
        }
        return new CamposComBase.ResultadoPorCampos(combinacao.aplicados(), combinacao.conflitos(), avisos,
            alteradoPor, alteradoEm);
    }

    private ResultadoDespesa aplicarCorrecao(UsuarioAutenticado ator, Despesa d, ViagemFinanceira v,
                                             Despesa.Dados dados, String justificativa) {
        Map<String, Object> antes = retrato(d);
        d.corrigir(conferirResponsavel(ator, dados, d.getResponsavelId()), ator.usuarioId(), relogio.instant());
        despesas.saveAndFlush(d);
        var registro = Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "DESPESA", d.getId(), "CORRECAO")
            .comAntesEDepois(antes, retrato(d));
        auditoria.registrar(justificar(registro, ator, v, justificativa));
        registrarAlteracao(d, v);
        return new ResultadoDespesa(resumo(ator, d), avisos(v, d));
    }

    private static Map<String, String> comoTexto(Despesa d) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("categoria", d.getCategoria().name());
        m.put("valor", d.getValor().toPlainString());
        m.put("litros", d.getLitros() == null ? null : d.getLitros().toPlainString());
        m.put("data", d.getData().toString());
        m.put("descricao", d.getDescricao());
        m.put("responsavelId", d.getResponsavelId() == null ? null : d.getResponsavelId().toString());
        return m;
    }

    private static Despesa.Dados deTexto(Map<String, String> m) {
        Despesa.Categoria categoria;
        try {
            categoria = Despesa.Categoria.valueOf(String.valueOf(m.get("categoria")));
        } catch (RuntimeException e) {
            throw ErroAplicacao.dadosInvalidos("CATEGORIA_INVALIDA", "Categoria de despesa inválida.");
        }
        java.time.LocalDate data;
        try {
            data = java.time.LocalDate.parse(String.valueOf(m.get("data")));
        } catch (RuntimeException e) {
            throw ErroAplicacao.dadosInvalidos("DATA_INVALIDA", "Data inválida.");
        }
        UUID responsavel;
        try {
            String t = m.get("responsavelId");
            responsavel = t == null || t.isBlank() ? null : UUID.fromString(t.strip());
        } catch (RuntimeException e) {
            throw ErroAplicacao.dadosInvalidos("RESPONSAVEL_INVALIDO", "Responsável inválido.");
        }
        return new Despesa.Dados(categoria, br.com.gestaofrota.compartilhado.dominio.Dinheiro.ler(m.get("valor"), "valor"),
            litros(m.get("litros")), data, m.get("descricao"), responsavel);
    }

    /** Litros: até 3 casas, como no formulário (o mesmo formato da API). */
    public static BigDecimal litros(String texto) {
        if (texto == null || texto.isBlank()) {
            return null;
        }
        if (!texto.strip().matches("\\d{1,7}(\\.\\d{1,3})?")) {
            throw ErroAplicacao.dadosInvalidos("LITROS_INVALIDOS", "Litros: use número com ponto e até 3 casas.");
        }
        return new BigDecimal(texto.strip()).setScale(3);
    }

    /** Valores numéricos comparados pelo número ("37.4" = "37.40"); textos, ignorando vazio × nulo. */
    @Transactional
    public DespesaResumo cancelar(UsuarioAutenticado ator, UUID despesaId, String motivo) {
        Despesa d = encontrar(despesaId);
        ViagemFinanceira v = bloquearParaAlterar(ator, d);
        if (!d.valida()) {
            // Já cancelada (por outra pessoa, ou um reenvio): o efeito pedido já existe.
            return resumo(ator, d);
        }
        // No cancelamento o próprio motivo serve de justificativa (DS8).
        exigirPermissao(ator, v, motivo);
        d.cancelar(motivo, ator.usuarioId(), relogio.instant());
        despesas.saveAndFlush(d);
        auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "DESPESA", d.getId(),
                "CANCELAMENTO").comAntesEDepois(Map.of("cancelada", false), Map.of("cancelada", true))
            .comJustificativa(d.getMotivoCancelamento()));
        registrarAlteracao(d, v);
        return resumo(ator, d);
    }

    // ------------------------------------------------------------------ regras de permissão

    private void exigirPermissao(UsuarioAutenticado ator, ViagemFinanceira v, String justificativa) {
        if (ator.ehMotorista()) {
            if (v.status() != Status.EM_ANDAMENTO) {                                           // DS4/DS5
                if (v.status() == Status.CANCELADA) {
                    throw ErroAplicacao.regra("VIAGEM_CANCELADA",
                        "A viagem foi cancelada pelo gestor; a despesa não pode entrar nela.");
                }
                throw ErroAplicacao.regra("VIAGEM_NAO_EM_ANDAMENTO",
                    "Despesas só podem ser lançadas ou alteradas com a viagem em andamento.");
            }
            return;
        }
        if ((v.status() == Status.CONCLUIDA || v.status() == Status.CANCELADA)                // DS8
            && (justificativa == null || justificativa.strip().length() < 5)) {
            throw ErroAplicacao.dadosInvalidos("JUSTIFICATIVA_OBRIGATORIA",
                "Esta viagem já foi encerrada. Informe a justificativa (pelo menos 5 caracteres).");
        }
    }

    /**
     * DS5: o motorista mexe só nas despesas que ele mesmo lançou. Despesa de viagem de outro motorista "não existe"
     * para ele (404); a do gestor na viagem dele ele vê (D-051), mas não altera (422).
     */
    private ViagemFinanceira bloquearParaAlterar(UsuarioAutenticado ator, Despesa d) {
        if (ator.ehMotorista()) {
            ViagemFinanceira v = viagens.bloquearDoMotorista(d.getViagemId(), ator.usuarioId());
            if (!d.getCriadoPor().equals(ator.usuarioId())) {
                throw ErroAplicacao.regra("DESPESA_DE_OUTRA_PESSOA",
                    "Esta despesa foi lançada pelo gestor. Só ele pode alterá-la.");
            }
            return v;
        }
        return viagens.bloquear(d.getViagemId());
    }

    private static List<String> avisos(ViagemFinanceira v, Despesa d) {
        List<String> avisos = new ArrayList<>();
        if (v.foraDoPeriodo(d.getData())) {                                                    // DS7
            avisos.add("DATA_FORA_DO_PERIODO");
        }
        return avisos;
    }

    private static Auditoria.Registro justificar(Auditoria.Registro r, UsuarioAutenticado ator, ViagemFinanceira v,
                                                 String justificativa) {
        boolean encerrada = v.status() == Status.CONCLUIDA || v.status() == Status.CANCELADA;
        return ator.ehGestor() && encerrada ? r.comJustificativa(justificativa.strip()) : r;
    }

    /** O motorista da viagem recebe no pull todas as despesas dela (SINCRONIZACAO.md §4.3, D-051). */
    private void registrarAlteracao(Despesa d, ViagemFinanceira v) {
        alteracoes.registrar(RegistroDeAlteracoes.Entidade.DESPESA, d.getId(), v.motoristaId());
    }

    /**
     * Troca de motorista (D-051): as despesas da viagem vão para o aparelho do novo motorista e saem do anterior
     * (o pull do anterior devolve REMOVIDA, porque a viagem não é mais dele). Roda na mesma transação da troca.
     */
    @org.springframework.context.event.EventListener
    void aoTrocarMotorista(br.com.gestaofrota.viagens.aplicacao.MotoristaDaViagemTrocado e) {
        for (UUID id : despesas.idsDaViagem(e.viagemId())) {
            alteracoes.registrar(RegistroDeAlteracoes.Entidade.DESPESA, id, e.motoristaNovo(), e.motoristaAnterior());
        }
    }

    /**
     * Para os anexos (etapa 10.8): de que viagem é a despesa e se quem pede pode anexar nela. Ver segue a mesma
     * regra da lista (o motorista vê as despesas das viagens dele, D-051; senão 404). Anexar: o gestor em qualquer
     * despesa válida; o motorista só nas que ele lançou.
     */
    public record AlvoDeAnexo(UUID viagemId, boolean podeAnexar) {
    }

    @Transactional(readOnly = true)
    public AlvoDeAnexo paraAnexo(UsuarioAutenticado ator, UUID despesaId) {
        Despesa d = encontrar(despesaId);
        if (ator.ehMotorista()) {
            viagens.buscarDoMotorista(d.getViagemId(), ator.usuarioId());
            return new AlvoDeAnexo(d.getViagemId(), d.valida() && ator.usuarioId().equals(d.getCriadoPor()));
        }
        viagens.buscar(d.getViagemId());
        return new AlvoDeAnexo(d.getViagemId(), d.valida());
    }

    private Despesa encontrar(UUID id) {
        return despesas.findById(id).orElseThrow(() -> ErroAplicacao.naoEncontrado("Despesa não encontrada."));
    }

    private static Map<String, Object> retrato(Despesa d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("viagemId", d.getViagemId().toString());
        m.put("categoria", d.getCategoria().name());
        m.put("valor", d.getValor().toPlainString());
        m.put("litros", d.getLitros() == null ? null : d.getLitros().toPlainString());
        m.put("data", d.getData().toString());
        m.put("descricao", d.getDescricao());
        m.put("responsavelId", d.getResponsavelId() == null ? null : d.getResponsavelId().toString());
        return m;
    }
}
