package br.com.gestaofrota.frota.aplicacao;

import java.util.UUID;

/**
 * O que {@code frota} precisa saber sobre viagens, sem depender do módulo {@code viagens} (que já depende de frota).
 * A interface mora aqui e a implementação mora em {@code viagens}: inversão de dependência, para não criar ciclo.
 */
public interface CaminhaoEmUso {

    boolean temViagemEmAndamento(UUID caminhaoId);
}
