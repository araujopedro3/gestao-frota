package br.com.gestaofrota.financeiro.dominio;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DespesaRepositorio extends JpaRepository<Despesa, UUID> {

    List<Despesa> findByViagemIdOrderByDataAscCriadoEmAsc(UUID viagemId);

    List<Despesa> findByViagemIdAndCriadoPorOrderByDataAscCriadoEmAsc(UUID viagemId, UUID criadoPor);
}
