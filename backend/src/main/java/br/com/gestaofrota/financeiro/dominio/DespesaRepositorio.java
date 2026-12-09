package br.com.gestaofrota.financeiro.dominio;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DespesaRepositorio extends JpaRepository<Despesa, UUID> {

    List<Despesa> findByViagemIdOrderByDataAscCriadoEmAsc(UUID viagemId);

    @Query("SELECT d.id FROM Despesa d WHERE d.viagemId = :viagem")
    List<UUID> idsDaViagem(@Param("viagem") UUID viagemId);
}
