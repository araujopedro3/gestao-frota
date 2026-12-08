package br.com.gestaofrota.financeiro.aplicacao;

import br.com.gestaofrota.auditoria.aplicacao.Auditoria;
import br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.financeiro.dominio.Despesa;
import br.com.gestaofrota.financeiro.dominio.DespesaRepositorio;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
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

    public record DespesaResumo(UUID id, long versao, UUID viagemId, Despesa.Categoria categoria, BigDecimal valor,
                                BigDecimal litros, java.time.LocalDate data, String descricao, Instant ocorridoEm,
                                boolean cancelada, String motivoCancelamento) {

        static DespesaResumo de(Despesa d) {
            return new DespesaResumo(d.getId(), d.getVersao(), d.getViagemId(), d.getCategoria(), d.getValor(),
                d.getLitros(), d.getData(), d.getDescricao(), d.getOcorridoEm(), !d.valida(),
                d.getMotivoCancelamento());
        }
    }

    public record ResultadoDespesa(DespesaResumo despesa, List<String> avisos) {
    }

    private final DespesaRepositorio despesas;
    private final ViagensParaFinanceiro viagens;
    private final Auditoria auditoria;
    private final RegistroDeAlteracoes alteracoes;
    private final Clock relogio;

    Despesas(DespesaRepositorio despesas, ViagensParaFinanceiro viagens, Auditoria auditoria,
             RegistroDeAlteracoes alteracoes, Clock relogio) {
        this.despesas = despesas;
        this.viagens = viagens;
        this.auditoria = auditoria;
        this.alteracoes = alteracoes;
        this.relogio = relogio;
    }

    /** O motorista vê só as despesas que ele lançou; as administrativas do gestor não aparecem para ele. */
    @Transactional(readOnly = true)
    public List<DespesaResumo> listar(UsuarioAutenticado ator, UUID viagemId) {
        if (ator.ehMotorista()) {
            viagens.buscarDoMotorista(viagemId, ator.usuarioId());
            return despesas.findByViagemIdAndCriadoPorOrderByDataAscCriadoEmAsc(viagemId, ator.usuarioId()).stream()
                .map(DespesaResumo::de).toList();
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
        Despesa d = new Despesa(id, viagemId, n.dados(), n.ocorridoEm(), ator.usuarioId(), relogio.instant());
        despesas.saveAndFlush(d);
        var registro = Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "DESPESA", d.getId(), "LANCAMENTO")
            .comAntesEDepois(null, retrato(d));
        auditoria.registrar(justificar(registro, ator, v, n.justificativa()));
        registrarAlteracao(d, v);
        return new ResultadoDespesa(DespesaResumo.de(d), avisos(v, d));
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
        Map<String, Object> antes = retrato(d);
        d.corrigir(dados, ator.usuarioId(), relogio.instant());
        despesas.saveAndFlush(d);
        var registro = Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "DESPESA", d.getId(), "CORRECAO")
            .comAntesEDepois(antes, retrato(d));
        auditoria.registrar(justificar(registro, ator, v, justificativa));
        registrarAlteracao(d, v);
        return new ResultadoDespesa(DespesaResumo.de(d), avisos(v, d));
    }

    @Transactional
    public DespesaResumo cancelar(UsuarioAutenticado ator, UUID despesaId, String motivo) {
        Despesa d = encontrar(despesaId);
        ViagemFinanceira v = bloquearParaAlterar(ator, d);
        // No cancelamento o próprio motivo serve de justificativa (DS8).
        exigirPermissao(ator, v, motivo);
        d.cancelar(motivo, ator.usuarioId(), relogio.instant());
        despesas.saveAndFlush(d);
        auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "DESPESA", d.getId(),
                "CANCELAMENTO").comAntesEDepois(Map.of("cancelada", false), Map.of("cancelada", true))
            .comJustificativa(d.getMotivoCancelamento()));
        registrarAlteracao(d, v);
        return DespesaResumo.de(d);
    }

    // ------------------------------------------------------------------ regras de permissão

    private void exigirPermissao(UsuarioAutenticado ator, ViagemFinanceira v, String justificativa) {
        if (ator.ehMotorista()) {
            if (v.status() != Status.EM_ANDAMENTO) {                                           // DS4/DS5
                throw ErroAplicacao.regra(v.status() == Status.CANCELADA ? "VIAGEM_CANCELADA" : "VIAGEM_NAO_EM_ANDAMENTO",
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

    /** DS5: o motorista mexe só nas despesas que ele mesmo lançou; as outras "não existem" para ele (404). */
    private ViagemFinanceira bloquearParaAlterar(UsuarioAutenticado ator, Despesa d) {
        if (ator.ehMotorista()) {
            if (!d.getCriadoPor().equals(ator.usuarioId())) {
                throw ErroAplicacao.naoEncontrado("Despesa não encontrada.");
            }
            return viagens.bloquearDoMotorista(d.getViagemId(), ator.usuarioId());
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

    /** O motorista só recebe no pull as despesas que ele lançou na própria viagem (SINCRONIZACAO.md §4.3). */
    private void registrarAlteracao(Despesa d, ViagemFinanceira v) {
        UUID paraMotorista = d.getCriadoPor().equals(v.motoristaId()) ? v.motoristaId() : null;
        alteracoes.registrar(RegistroDeAlteracoes.Entidade.DESPESA, d.getId(), paraMotorista);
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
        return m;
    }
}
