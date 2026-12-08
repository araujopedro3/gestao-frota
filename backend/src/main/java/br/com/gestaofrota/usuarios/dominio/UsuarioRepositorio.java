package br.com.gestaofrota.usuarios.dominio;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Porta de persistência de usuários; o Spring Data gera a implementação. */
public interface UsuarioRepositorio extends JpaRepository<Usuario, UUID> {

    /** Recebe o e-mail já normalizado ({@link Email#normalizar}). */
    Optional<Usuario> findByEmail(String email);

    List<Usuario> findAllByOrderByCriadoEmDesc();
}
