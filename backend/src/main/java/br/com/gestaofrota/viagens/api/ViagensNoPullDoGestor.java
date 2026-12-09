package br.com.gestaofrota.viagens.api;

import br.com.gestaofrota.compartilhado.aplicacao.FormatoDoGestor;
import br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes;
import br.com.gestaofrota.viagens.aplicacao.ConsultaDeViagens;
import br.com.gestaofrota.viagens.api.ViagemDtos.ViagemGestorDto;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Viagens no pull do gestor: o mesmo {@link ViagemGestorDto} de {@code GET /api/gestor/viagens/{id}}. */
@Component
class ViagensNoPullDoGestor implements FormatoDoGestor {

    private final ConsultaDeViagens consulta;

    ViagensNoPullDoGestor(ConsultaDeViagens consulta) {
        this.consulta = consulta;
    }

    @Override
    public RegistroDeAlteracoes.Entidade entidade() {
        return RegistroDeAlteracoes.Entidade.VIAGEM;
    }

    @Override
    public List<UUID> todos() {
        return consulta.idsParaSincronizacao();
    }

    @Override
    public Map<UUID, Object> buscar(Collection<UUID> ids) {
        Map<UUID, Object> r = new LinkedHashMap<>();
        consulta.paraGestorPorIds(ids).forEach(v -> r.put(v.id(), ViagemGestorDto.de(v)));
        return r;
    }
}
