package br.com.gestaofrota.frota.dominio;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CaminhaoRepositorio extends JpaRepository<Caminhao, UUID> {

    Optional<Caminhao> findByPlaca(String placa);

    List<Caminhao> findAllByOrderByAtivoDescPlacaAsc();

    /**
     * {@code SELECT ... FOR UPDATE}: quem desativa o caminhão e quem inicia uma viagem com ele disputam a mesma linha,
     * então as duas operações acontecem uma depois da outra, nunca "ao mesmo tempo".
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Caminhao c WHERE c.id = :id")
    Optional<Caminhao> bloquear(@Param("id") UUID id);
}
