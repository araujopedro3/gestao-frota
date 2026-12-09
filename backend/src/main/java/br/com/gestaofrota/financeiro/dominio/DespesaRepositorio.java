package br.com.gestaofrota.financeiro.dominio;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DespesaRepositorio extends JpaRepository<Despesa, UUID> {

    List<Despesa> findByViagemIdOrderByDataAscCriadoEmAsc(UUID viagemId);

    List<Despesa> findByViagemIdAndCriadoPorOrderByDataAscCriadoEmAsc(UUID viagemId, UUID criadoPor);

    /** Fase 10: as que o motorista lançou e as multas em que ele é o responsável. */
    @Query("""
        SELECT d FROM Despesa d WHERE d.viagemId = :viagem
           AND (d.criadoPor = :motorista OR (d.categoria = br.com.gestaofrota.financeiro.dominio.Despesa.Categoria.MULTA
                AND d.responsavelId = :motorista))
         ORDER BY d.data, d.criadoEm""")
    List<Despesa> visiveisParaMotorista(@Param("viagem") UUID viagemId, @Param("motorista") UUID motoristaId);
}
