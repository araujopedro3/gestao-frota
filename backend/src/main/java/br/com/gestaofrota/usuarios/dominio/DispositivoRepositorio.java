package br.com.gestaofrota.usuarios.dominio;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DispositivoRepositorio extends JpaRepository<Dispositivo, UUID> {

    Optional<Dispositivo> findByUsuarioIdAndIdentificadorDispositivo(UUID usuarioId, UUID identificador);

    List<Dispositivo> findByUsuarioIdOrderByCriadoEmDesc(UUID usuarioId);
}
