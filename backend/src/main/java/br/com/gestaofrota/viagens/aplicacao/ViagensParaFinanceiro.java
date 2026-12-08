package br.com.gestaofrota.viagens.aplicacao;

import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.viagens.dominio.Viagem;
import br.com.gestaofrota.viagens.dominio.ViagemRepositorio;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** O que o módulo {@code financeiro} pode pedir ao módulo {@code viagens}. */
@Service
public class ViagensParaFinanceiro {

    public enum Status { PLANEJADA, EM_ANDAMENTO, CONCLUIDA, CANCELADA }

    public record ViagemFinanceira(UUID id, Status status, UUID motoristaId, LocalDate dataSaida, LocalDate dataChegada,
                                   BigDecimal valorFrete) {

        static ViagemFinanceira de(Viagem v) {
            return new ViagemFinanceira(v.getId(), Status.valueOf(v.getStatus().name()), v.getMotoristaId(),
                v.getDataSaida(), v.getDataChegada(), v.getValorFrete());
        }

        /** DS7: só aviso, nunca bloqueio. */
        public boolean foraDoPeriodo(LocalDate data) {
            return (dataSaida != null && data.isBefore(dataSaida)) || (dataChegada != null && data.isAfter(dataChegada));
        }
    }

    private final ViagemRepositorio viagens;

    ViagensParaFinanceiro(ViagemRepositorio viagens) {
        this.viagens = viagens;
    }

    /** Bloqueia a linha da viagem até o fim da transação: a fila única do dinheiro daquela viagem (R3). */
    @Transactional(propagation = Propagation.MANDATORY)
    public ViagemFinanceira bloquear(UUID id) {
        return viagens.bloquear(id).map(ViagemFinanceira::de)
            .orElseThrow(() -> ErroAplicacao.naoEncontrado("Viagem não encontrada."));
    }

    /** Para o motorista, a viagem de outra pessoa simplesmente "não existe" (404, não 403: não confirma o ID). */
    @Transactional(propagation = Propagation.MANDATORY)
    public ViagemFinanceira bloquearDoMotorista(UUID id, UUID motoristaId) {
        ViagemFinanceira v = bloquear(id);
        if (!v.motoristaId().equals(motoristaId)) {
            throw ErroAplicacao.naoEncontrado("Viagem não encontrada.");
        }
        return v;
    }

    @Transactional(readOnly = true)
    public ViagemFinanceira buscar(UUID id) {
        return viagens.findById(id).map(ViagemFinanceira::de)
            .orElseThrow(() -> ErroAplicacao.naoEncontrado("Viagem não encontrada."));
    }

    @Transactional(readOnly = true)
    public ViagemFinanceira buscarDoMotorista(UUID id, UUID motoristaId) {
        ViagemFinanceira v = buscar(id);
        if (!v.motoristaId().equals(motoristaId)) {
            throw ErroAplicacao.naoEncontrado("Viagem não encontrada.");
        }
        return v;
    }
}
