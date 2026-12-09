package br.com.gestaofrota.viagens.aplicacao;

import java.util.UUID;

/**
 * Publicado na mesma transação em que o gestor passa a viagem a outro motorista (Fase 10, D-051): o módulo
 * financeiro reenvia as despesas da viagem para o aparelho do novo motorista e as tira do anterior.
 */
public record MotoristaDaViagemTrocado(UUID viagemId, UUID motoristaNovo, UUID motoristaAnterior) {
}
