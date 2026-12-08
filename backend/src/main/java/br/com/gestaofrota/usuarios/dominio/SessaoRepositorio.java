package br.com.gestaofrota.usuarios.dominio;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SessaoRepositorio extends JpaRepository<Sessao, UUID> {

    /** Dados mínimos para autorizar uma requisição, obtidos em uma única consulta (docs/SEGURANCA.md §1.3). */
    record SessaoValida(UUID sessaoId, UUID usuarioId, UUID dispositivoId, Papel papel, Instant ultimoUsoEm) {
    }

    @Query("""
        SELECT new br.com.gestaofrota.usuarios.dominio.SessaoRepositorio$SessaoValida(
                   s.id, s.usuarioId, s.dispositivoId, u.papel, s.ultimoUsoEm)
          FROM Sessao s, Usuario u, Dispositivo d
         WHERE s.tokenAcessoHash = :hash
           AND u.id = s.usuarioId AND d.id = s.dispositivoId
           AND s.revogadaEm IS NULL AND s.acessoExpiraEm > :agora
           AND u.ativo = true AND d.ativo = true
        """)
    Optional<SessaoValida> buscarValidaPorTokenDeAcesso(@Param("hash") byte[] hash, @Param("agora") Instant agora);

    Optional<Sessao> findByTokenRenovacaoHash(byte[] hash);

    Optional<Sessao> findByRenovacaoAnteriorHash(byte[] hash);

    List<Sessao> findByUsuarioIdAndRevogadaEmIsNullOrderByUltimoUsoEmDesc(UUID usuarioId);

    List<Sessao> findByUsuarioIdAndDispositivoIdAndRevogadaEmIsNull(UUID usuarioId, UUID dispositivoId);

    List<Sessao> findByDispositivoIdAndRevogadaEmIsNull(UUID dispositivoId);

    /** Atualiza o "último uso" sem carregar a entidade; chamado no máximo a cada poucos minutos por sessão. */
    @Modifying
    @Query("UPDATE Sessao s SET s.ultimoUsoEm = :agora WHERE s.id = :id")
    void registrarUso(@Param("id") UUID id, @Param("agora") Instant agora);
}
