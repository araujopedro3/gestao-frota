package br.com.gestaofrota.usuarios.dominio;

import br.com.gestaofrota.compartilhado.dominio.EntidadeComIdAtribuido;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Código de uso único para redefinir a senha sem e-mail (D-007). Guarda só o hash.
 * {@code REDEFINICAO}: gerado por um gestor, vale 24 h. {@code EMERGENCIA}: entregue ao gestor no cadastro, sem prazo.
 */
@Entity
@Table(name = "codigos_redefinicao")
public class CodigoRedefinicao extends EntidadeComIdAtribuido {

    public enum Tipo {
        REDEFINICAO,
        EMERGENCIA
    }

    @Column(name = "usuario_id", nullable = false)
    private UUID usuarioId;

    @Column(name = "codigo_hash", nullable = false)
    private byte[] codigoHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Tipo tipo;

    @Column(name = "expira_em")
    private Instant expiraEm;

    @Column(name = "usado_em")
    private Instant usadoEm;

    @Column(name = "invalidado_em")
    private Instant invalidadoEm;

    @Column(name = "criado_por")
    private UUID criadoPor;

    @Column(name = "criado_em", nullable = false)
    private Instant criadoEm;

    protected CodigoRedefinicao() {
    }

    public CodigoRedefinicao(UUID usuarioId, byte[] codigoHash, Tipo tipo, Instant expiraEm, UUID criadoPor,
                             Instant agora) {
        super(UUID.randomUUID());
        this.usuarioId = usuarioId;
        this.codigoHash = codigoHash;
        this.tipo = tipo;
        this.expiraEm = expiraEm;
        this.criadoPor = criadoPor;
        this.criadoEm = agora;
    }

    public boolean valido(Instant agora) {
        return usadoEm == null && invalidadoEm == null && (expiraEm == null || agora.isBefore(expiraEm));
    }

    public void usar(Instant agora) {
        this.usadoEm = agora;
    }

    public void invalidar(Instant agora) {
        if (usadoEm == null && invalidadoEm == null) {
            this.invalidadoEm = agora;
        }
    }

    public byte[] getCodigoHash() {
        return codigoHash;
    }

    public Tipo getTipo() {
        return tipo;
    }
}
