package br.com.gestaofrota.viagens.api;

import br.com.gestaofrota.compartilhado.aplicacao.FormatoDoGestor;
import br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes;
import br.com.gestaofrota.viagens.aplicacao.HistoricoDeViagens;
import br.com.gestaofrota.viagens.api.ViagemDtos.HistoricoGestorDto;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Histórico no pull do gestor: as chaves do {@link HistoricoGestorDto} da tela, mais {@code viagemId} (na tela a
 * viagem está na URL; no aparelho, o evento precisa saber de qual viagem é).
 */
@Component
class HistoricoNoPullDoGestor implements FormatoDoGestor {

    record HistoricoSincronizadoDto(UUID id, UUID viagemId, String evento, Map<String, Object> detalhes,
                                    ViagemDtos.PessoaDto usuario, Instant ocorridoEm) {
    }

    private final HistoricoDeViagens historico;

    HistoricoNoPullDoGestor(HistoricoDeViagens historico) {
        this.historico = historico;
    }

    @Override
    public RegistroDeAlteracoes.Entidade entidade() {
        return RegistroDeAlteracoes.Entidade.HISTORICO_VIAGEM;
    }

    @Override
    public List<UUID> todos() {
        return historico.idsParaSincronizacao();
    }

    @Override
    public Map<UUID, Object> buscar(Collection<UUID> ids) {
        Map<UUID, Object> r = new LinkedHashMap<>();
        historico.porIds(ids).forEach(h -> {
            HistoricoGestorDto d = HistoricoGestorDto.de(h.item());
            r.put(d.id(), new HistoricoSincronizadoDto(d.id(), h.viagemId(), d.evento(), d.detalhes(), d.usuario(),
                d.ocorridoEm()));
        });
        return r;
    }
}
