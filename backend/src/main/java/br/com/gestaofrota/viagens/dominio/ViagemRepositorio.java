package br.com.gestaofrota.viagens.dominio;

import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ViagemRepositorio extends JpaRepository<Viagem, UUID> {

    /**
     * {@code SELECT ... FOR UPDATE} na linha da viagem. É a fila única de tudo que mexe no dinheiro da viagem:
     * registrar recebimento, mudar o frete, lançar despesa. Duas dessas operações na mesma viagem nunca se cruzam
     * (R3, R5, V14).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Viagem v WHERE v.id = :id")
    Optional<Viagem> bloquear(@Param("id") UUID id);

    boolean existsByCaminhaoIdAndStatus(UUID caminhaoId, Viagem.Status status);

    boolean existsByMotoristaIdAndStatus(UUID motoristaId, Viagem.Status status);

    /** Lista do gestor, com filtros opcionais; período pela data de saída (D-017). Planejadas sem data entram sempre. */
    @Query("""
        SELECT v FROM Viagem v
         WHERE (:status IS NULL OR v.status = :status)
           AND (:motorista IS NULL OR v.motoristaId = :motorista)
           AND (:caminhao IS NULL OR v.caminhaoId = :caminhao)
           AND (CAST(:de AS LocalDate) IS NULL OR v.dataSaida IS NULL OR v.dataSaida >= :de)
           AND (CAST(:ate AS LocalDate) IS NULL OR v.dataSaida IS NULL OR v.dataSaida <= :ate)
         ORDER BY v.dataSaida DESC NULLS FIRST, v.criadoEm DESC
        """)
    List<Viagem> filtrar(@Param("status") Viagem.Status status, @Param("motorista") UUID motorista,
                         @Param("caminhao") UUID caminhao, @Param("de") LocalDate de, @Param("ate") LocalDate ate,
                         Pageable pagina);

    List<Viagem> findByMotoristaIdAndStatusInOrderByDataSaidaDescCriadoEmDesc(UUID motoristaId,
                                                                             Collection<Viagem.Status> status,
                                                                             Pageable pagina);

    List<Viagem> findByCaminhaoIdAndStatus(UUID caminhaoId, Viagem.Status status);
}
