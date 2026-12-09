package br.com.gestaofrota.usuarios.api;

import br.com.gestaofrota.compartilhado.aplicacao.FormatoDoGestor;
import br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes;
import br.com.gestaofrota.usuarios.aplicacao.GestaoDeUsuarios;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Pessoas no pull do gestor: o mesmo resumo de {@code GET /api/gestor/usuarios}. */
@Component
class UsuariosNoPullDoGestor implements FormatoDoGestor {

    private final GestaoDeUsuarios gestao;

    UsuariosNoPullDoGestor(GestaoDeUsuarios gestao) {
        this.gestao = gestao;
    }

    @Override
    public RegistroDeAlteracoes.Entidade entidade() {
        return RegistroDeAlteracoes.Entidade.USUARIO;
    }

    @Override
    public List<UUID> todos() {
        return gestao.idsParaSincronizacao();
    }

    @Override
    public Map<UUID, Object> buscar(Collection<UUID> ids) {
        Map<UUID, Object> r = new LinkedHashMap<>();
        gestao.porIds(ids).forEach(u -> r.put(u.id(), u));
        return r;
    }
}
