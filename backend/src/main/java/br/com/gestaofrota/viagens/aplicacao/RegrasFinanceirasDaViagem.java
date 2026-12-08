package br.com.gestaofrota.viagens.aplicacao;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * O que {@code viagens} precisa do módulo {@code financeiro}, sem depender dele (docs/ARQUITETURA.md §2.3): a
 * interface mora aqui, a implementação mora em {@code financeiro}. Sem isso haveria ciclo, porque financeiro já
 * depende de viagens.
 */
public interface RegrasFinanceirasDaViagem {

    record Totais(BigDecimal despesas, BigDecimal recebido) {
        public static final Totais ZERO = new Totais(BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2));
    }

    /**
     * R5/V14: recusa um frete menor que a soma dos recebimentos válidos. Chamado com a linha da viagem já
     * bloqueada, então nenhum recebimento novo entra entre a soma e a gravação do frete.
     */
    void exigirFreteNaoMenorQueRecebido(UUID viagemId, BigDecimal novoFrete);

    Map<UUID, Totais> totais(Collection<UUID> viagens);
}
