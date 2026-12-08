package br.com.gestaofrota.viagens.aplicacao;

import java.util.List;

/**
 * Resposta das ações sobre viagens: o estado atualizado e os avisos que não bloquearam a operação
 * (ex.: {@code KM_DIVERGENTE}, {@code PESO_ACIMA_DA_CAPACIDADE}, {@code DATA_FORA_DO_PERIODO}).
 * Os avisos ficam FORA do DTO da viagem, para não mudar a lista exata de chaves do motorista (API.md §5.2).
 */
public record Resultado<T>(T viagem, List<String> avisos) {
}
