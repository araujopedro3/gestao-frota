package br.com.gestaofrota.usuarios.dominio;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CodigoRedefinicaoRepositorio extends JpaRepository<CodigoRedefinicao, UUID> {

    List<CodigoRedefinicao> findByUsuarioIdAndUsadoEmIsNullAndInvalidadoEmIsNull(UUID usuarioId);

    List<CodigoRedefinicao> findByUsuarioIdAndTipoAndUsadoEmIsNullAndInvalidadoEmIsNull(
        UUID usuarioId, CodigoRedefinicao.Tipo tipo);
}
