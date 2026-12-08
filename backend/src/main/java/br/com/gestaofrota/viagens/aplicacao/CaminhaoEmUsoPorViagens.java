package br.com.gestaofrota.viagens.aplicacao;

import br.com.gestaofrota.frota.aplicacao.CaminhaoEmUso;
import br.com.gestaofrota.viagens.dominio.Viagem;
import br.com.gestaofrota.viagens.dominio.ViagemRepositorio;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Implementa, em {@code viagens}, a pergunta que {@code frota} declarou (C5). */
@Component
class CaminhaoEmUsoPorViagens implements CaminhaoEmUso {

    private final ViagemRepositorio viagens;

    CaminhaoEmUsoPorViagens(ViagemRepositorio viagens) {
        this.viagens = viagens;
    }

    @Override
    public boolean temViagemEmAndamento(UUID caminhaoId) {
        return viagens.existsByCaminhaoIdAndStatus(caminhaoId, Viagem.Status.EM_ANDAMENTO);
    }
}
