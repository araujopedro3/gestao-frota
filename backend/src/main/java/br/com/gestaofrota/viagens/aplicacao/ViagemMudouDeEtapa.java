package br.com.gestaofrota.viagens.aplicacao;

import java.util.UUID;

/**
 * Publicado DENTRO da transação quando uma viagem é criada, iniciada ou finalizada de fato (reenvios idempotentes
 * não publicam). Quem ouve (ex.: notificações, etapa 10.7) grava na mesma transação: se ela desfizer, o registro
 * some junto, e um evento feito offline é publicado uma vez só, quando a operação é aceita.
 */
public record ViagemMudouDeEtapa(UUID viagemId, Etapa etapa, UUID motoristaId, UUID autorId) {

    public enum Etapa { CRIADA, INICIADA, FINALIZADA }
}
