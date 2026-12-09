package br.com.gestaofrota.financeiro.api;

import br.com.gestaofrota.compartilhado.aplicacao.FormatoDoGestor;
import br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes;
import br.com.gestaofrota.financeiro.aplicacao.Despesas;
import br.com.gestaofrota.financeiro.aplicacao.Recebimentos;
import br.com.gestaofrota.financeiro.api.FinanceiroController.DespesaDto;
import br.com.gestaofrota.financeiro.api.FinanceiroController.RecebimentoDto;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Despesas e recebimentos no pull do gestor, com os mesmos DTOs das rotas online (API.md §5.3 e §5.4). */
@Configuration
class FinanceiroNoPullDoGestor {

    @Bean
    FormatoDoGestor despesasNoPull(Despesas despesas) {
        return new FormatoDoGestor() {
            @Override
            public RegistroDeAlteracoes.Entidade entidade() {
                return RegistroDeAlteracoes.Entidade.DESPESA;
            }

            @Override
            public List<UUID> todos() {
                return despesas.idsParaSincronizacao();
            }

            @Override
            public Map<UUID, Object> buscar(Collection<UUID> ids) {
                Map<UUID, Object> r = new LinkedHashMap<>();
                despesas.porIds(ids).forEach(d -> r.put(d.id(), DespesaDto.de(d)));
                return r;
            }
        };
    }

    @Bean
    FormatoDoGestor recebimentosNoPull(Recebimentos recebimentos) {
        return new FormatoDoGestor() {
            @Override
            public RegistroDeAlteracoes.Entidade entidade() {
                return RegistroDeAlteracoes.Entidade.RECEBIMENTO;
            }

            @Override
            public List<UUID> todos() {
                return recebimentos.idsParaSincronizacao();
            }

            @Override
            public Map<UUID, Object> buscar(Collection<UUID> ids) {
                Map<UUID, Object> r = new LinkedHashMap<>();
                recebimentos.porIds(ids).forEach(x -> r.put(x.id(), RecebimentoDto.de(x)));
                return r;
            }
        };
    }
}
