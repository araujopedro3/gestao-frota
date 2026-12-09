package br.com.gestaofrota.compartilhado.aplicacao;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Como uma entidade chega ao aparelho do GESTOR no pull (SINCRONIZACAO.md §4.3). Cada módulo implementa na sua
 * camada {@code api}, com os MESMOS DTOs das rotas online: o formato do pull é igual ao da tela por construção, e o
 * módulo de sincronização não precisa conhecer as classes de nenhum outro módulo.
 */
public interface FormatoDoGestor {

    RegistroDeAlteracoes.Entidade entidade();

    /** Todos os identificadores, para a primeira carga (em ordem estável, para paginar). */
    List<UUID> todos();

    /** Estado atual de cada ID pedido, já no formato da API do gestor. IDs que não existem ficam de fora. */
    Map<UUID, Object> buscar(Collection<UUID> ids);
}
