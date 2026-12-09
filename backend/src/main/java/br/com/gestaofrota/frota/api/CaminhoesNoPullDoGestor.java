package br.com.gestaofrota.frota.api;

import br.com.gestaofrota.compartilhado.aplicacao.FormatoDoGestor;
import br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes;
import br.com.gestaofrota.frota.aplicacao.GestaoDeCaminhoes;
import br.com.gestaofrota.frota.api.CaminhoesController.CaminhaoDto;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Caminhões no pull do gestor: o mesmo {@link CaminhaoDto} de {@code GET /api/gestor/caminhoes}. */
@Component
class CaminhoesNoPullDoGestor implements FormatoDoGestor {

    private final GestaoDeCaminhoes gestao;

    CaminhoesNoPullDoGestor(GestaoDeCaminhoes gestao) {
        this.gestao = gestao;
    }

    @Override
    public RegistroDeAlteracoes.Entidade entidade() {
        return RegistroDeAlteracoes.Entidade.CAMINHAO;
    }

    @Override
    public List<UUID> todos() {
        return gestao.idsParaSincronizacao();
    }

    @Override
    public Map<UUID, Object> buscar(Collection<UUID> ids) {
        Map<UUID, Object> r = new LinkedHashMap<>();
        gestao.porIds(ids).forEach(c -> r.put(c.id(), CaminhaoDto.de(c)));
        return r;
    }
}
