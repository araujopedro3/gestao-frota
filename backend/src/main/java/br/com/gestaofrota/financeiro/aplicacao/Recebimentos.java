package br.com.gestaofrota.financeiro.aplicacao;

import br.com.gestaofrota.auditoria.aplicacao.Auditoria;
import br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes;
import br.com.gestaofrota.compartilhado.dominio.Dinheiro;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.financeiro.dominio.Recebimento;
import br.com.gestaofrota.financeiro.dominio.RecebimentoRepositorio;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import br.com.gestaofrota.viagens.aplicacao.ViagensParaFinanceiro;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Recebimentos do frete (§8.4, R1–R6). Exclusivo do gestor: o motorista nunca vê recebimentos (§6). */
@Service
public class Recebimentos {

    public record NovoRecebimento(UUID id, BigDecimal valor, LocalDate data, Recebimento.Forma forma, String descricao) {
    }

    public record RecebimentoResumo(UUID id, long versao, UUID viagemId, BigDecimal valor, LocalDate data,
                                    Recebimento.Forma forma, String descricao, boolean estornado, String motivoEstorno,
                                    Instant criadoEm) {

        static RecebimentoResumo de(Recebimento r) {
            return new RecebimentoResumo(r.getId(), r.getVersao(), r.getViagemId(), r.getValor(), r.getData(),
                r.getForma(), r.getDescricao(), !r.valido(), r.getMotivoEstorno(), r.getCriadoEm());
        }
    }

    private final RecebimentoRepositorio recebimentos;
    private final ViagensParaFinanceiro viagens;
    private final RegrasFinanceiras regras;
    private final Auditoria auditoria;
    private final RegistroDeAlteracoes alteracoes;
    private final Clock relogio;

    Recebimentos(RecebimentoRepositorio recebimentos, ViagensParaFinanceiro viagens, RegrasFinanceiras regras,
                 Auditoria auditoria, RegistroDeAlteracoes alteracoes, Clock relogio) {
        this.recebimentos = recebimentos;
        this.viagens = viagens;
        this.regras = regras;
        this.auditoria = auditoria;
        this.alteracoes = alteracoes;
        this.relogio = relogio;
    }

    /** Pull do gestor (Fase 6). */
    @Transactional(readOnly = true)
    public List<UUID> idsParaSincronizacao() {
        return recebimentos.findAll(org.springframework.data.domain.Sort.by("id")).stream()
            .map(br.com.gestaofrota.financeiro.dominio.Recebimento::getId).toList();
    }

    @Transactional(readOnly = true)
    public List<RecebimentoResumo> porIds(java.util.Collection<UUID> ids) {
        return ids.isEmpty() ? List.of() : recebimentos.findAllById(ids).stream().map(RecebimentoResumo::de).toList();
    }

    @Transactional(readOnly = true)
    public List<RecebimentoResumo> listar(UsuarioAutenticado ator, UUID viagemId) {
        ator.exigirGestor();
        viagens.buscar(viagemId);
        return recebimentos.findByViagemIdOrderByDataAscCriadoEmAsc(viagemId).stream()
            .map(RecebimentoResumo::de).toList();
    }

    /** Para os anexos (etapa 10.8): só o gestor; de que viagem é e se ainda aceita anexo (não estornado). */
    @Transactional(readOnly = true)
    public Despesas.AlvoDeAnexo paraAnexo(UsuarioAutenticado ator, UUID recebimentoId) {
        ator.exigirGestor();
        Recebimento r = recebimentos.findById(recebimentoId)
            .orElseThrow(() -> ErroAplicacao.naoEncontrado("Recebimento não encontrado."));
        viagens.buscar(r.getViagemId());
        return new Despesas.AlvoDeAnexo(r.getViagemId(), r.valido());
    }

    /** Registro vindo da sincronização (gestor offline): campos em texto, no formato da API. */
    @Transactional
    public RecebimentoResumo registrarDeTexto(UsuarioAutenticado ator, UUID viagemId, UUID id, String valor,
                                              String data, String forma, String descricao) {
        Recebimento.Forma f;
        LocalDate d;
        try {
            f = Recebimento.Forma.valueOf(String.valueOf(forma));
        } catch (IllegalArgumentException e) {
            throw ErroAplicacao.dadosInvalidos("FORMA_INVALIDA", "Forma de recebimento inválida.");
        }
        try {
            d = LocalDate.parse(String.valueOf(data));
        } catch (RuntimeException e) {
            throw ErroAplicacao.dadosInvalidos("DATA_INVALIDA", "Data inválida.");
        }
        return registrar(ator, viagemId, new NovoRecebimento(id, Dinheiro.ler(valor, "valor"), d, f, descricao));
    }

    /**
     * R3: bloqueia a viagem, soma o que já foi recebido, confere e grava, tudo na mesma transação. Dois recebimentos
     * simultâneos na mesma viagem entram em fila no bloqueio; o segundo já enxerga o primeiro na soma.
     */
    @Transactional
    public RecebimentoResumo registrar(UsuarioAutenticado ator, UUID viagemId, NovoRecebimento n) {
        ator.exigirGestor();
        var viagem = viagens.bloquear(viagemId);
        if (viagem.status() == ViagensParaFinanceiro.Status.CANCELADA) {                     // R6
            throw ErroAplicacao.regra("VIAGEM_CANCELADA", "Viagem cancelada não recebe novos recebimentos.");
        }
        UUID id = n.id() != null ? n.id() : UUID.randomUUID();
        if (recebimentos.existsById(id)) {
            throw ErroAplicacao.conflito("ID_JA_USADO", "Já existe um recebimento com este identificador.");
        }
        Instant agora = relogio.instant();
        Recebimento r = new Recebimento(id, viagemId, n.valor(), n.data(), n.forma(), n.descricao(), ator.usuarioId(),
            agora);
        BigDecimal jaRecebido = regras.totalRecebido(viagemId);
        if (jaRecebido.add(r.getValor()).compareTo(viagem.valorFrete()) > 0) {
            throw ErroAplicacao.regra("RECEBIDO_ACIMA_DO_FRETE", "Este valor passaria do frete. Falta receber "
                + Dinheiro.exibir(viagem.valorFrete().subtract(jaRecebido)) + ".");
        }
        recebimentos.saveAndFlush(r);
        auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "RECEBIMENTO", r.getId(),
            "REGISTRO").comAntesEDepois(null, Map.of("viagemId", viagemId.toString(),
                "valor", r.getValor().toPlainString(), "forma", r.getForma().name(), "data", r.getData().toString())));
        alteracoes.registrar(RegistroDeAlteracoes.Entidade.RECEBIMENTO, r.getId(), null);   // o motorista nunca recebe
        return RecebimentoResumo.de(r);
    }

    /** R4 e R6: estorno sempre permitido (inclusive em viagem cancelada), com motivo. */
    @Transactional
    public RecebimentoResumo estornar(UsuarioAutenticado ator, UUID id, String motivo) {
        ator.exigirGestor();
        Recebimento r = recebimentos.findById(id)
            .orElseThrow(() -> ErroAplicacao.naoEncontrado("Recebimento não encontrado."));
        viagens.bloquear(r.getViagemId());
        r.estornar(motivo, ator.usuarioId(), relogio.instant());
        recebimentos.saveAndFlush(r);
        auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "RECEBIMENTO", r.getId(),
                "ESTORNO").comAntesEDepois(Map.of("estornado", false), Map.of("estornado", true))
            .comJustificativa(r.getMotivoEstorno()));
        alteracoes.registrar(RegistroDeAlteracoes.Entidade.RECEBIMENTO, r.getId(), null);
        return RecebimentoResumo.de(r);
    }
}
