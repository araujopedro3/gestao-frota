package br.com.gestaofrota.usuarios.dominio;

import br.com.gestaofrota.compartilhado.dominio.EntidadeComIdAtribuido;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Sessão de um usuário em um aparelho (D-006, docs/SEGURANCA.md §1). Guarda só os hashes SHA-256 dos tokens:
 * quem ler o banco (ou um backup) não consegue usar as sessões.
 */
@Entity
@Table(name = "sessoes")
public class Sessao extends EntidadeComIdAtribuido {

    public enum MotivoRevogacao {
        LOGOUT,
        NOVO_LOGIN,
        REUSO_DETECTADO,
        USUARIO_DESATIVADO,
        DISPOSITIVO_REVOGADO,
        SENHA_ALTERADA,
        ENCERRADA_PELO_USUARIO
    }

    @Column(name = "usuario_id", nullable = false)
    private UUID usuarioId;

    @Column(name = "dispositivo_id", nullable = false)
    private UUID dispositivoId;

    @Column(name = "token_acesso_hash", nullable = false)
    private byte[] tokenAcessoHash;

    @Column(name = "acesso_expira_em", nullable = false)
    private Instant acessoExpiraEm;

    @Column(name = "token_renovacao_hash", nullable = false)
    private byte[] tokenRenovacaoHash;

    @Column(name = "renovacao_anterior_hash")
    private byte[] renovacaoAnteriorHash;

    @Column(name = "renovado_em")
    private Instant renovadoEm;

    @Column(name = "renovacao_expira_em", nullable = false)
    private Instant renovacaoExpiraEm;

    @Column(name = "criada_em", nullable = false)
    private Instant criadaEm;

    @Column(name = "ultimo_uso_em", nullable = false)
    private Instant ultimoUsoEm;

    @Column(name = "revogada_em")
    private Instant revogadaEm;

    @Enumerated(EnumType.STRING)
    @Column(name = "motivo_revogacao", length = 30)
    private MotivoRevogacao motivoRevogacao;

    protected Sessao() {
    }

    public Sessao(UUID usuarioId, UUID dispositivoId, byte[] acessoHash, Instant acessoExpira,
                  byte[] renovacaoHash, Instant renovacaoExpira, Instant agora) {
        super(UUID.randomUUID());
        this.usuarioId = usuarioId;
        this.dispositivoId = dispositivoId;
        this.tokenAcessoHash = acessoHash;
        this.acessoExpiraEm = acessoExpira;
        this.tokenRenovacaoHash = renovacaoHash;
        this.renovacaoExpiraEm = renovacaoExpira;
        this.criadaEm = agora;
        this.ultimoUsoEm = agora;
    }

    /** Rotação (§1.4): o token de renovação atual vira "anterior", e um par novo passa a valer. */
    public void rotacionar(byte[] novoAcessoHash, Instant acessoExpira, byte[] novaRenovacaoHash,
                           Instant renovacaoExpira, Instant agora) {
        this.renovacaoAnteriorHash = this.tokenRenovacaoHash;
        this.tokenAcessoHash = novoAcessoHash;
        this.acessoExpiraEm = acessoExpira;
        this.tokenRenovacaoHash = novaRenovacaoHash;
        this.renovacaoExpiraEm = renovacaoExpira;
        this.renovadoEm = agora;
        this.ultimoUsoEm = agora;
    }

    /** O token "anterior" ainda é aceito por um curto intervalo depois da rotação (resposta perdida na rede móvel). */
    public boolean dentroDaToleranciaDeReuso(Instant agora, Duration tolerancia) {
        return renovadoEm != null && !agora.isAfter(renovadoEm.plus(tolerancia));
    }

    public void revogar(MotivoRevogacao motivo, Instant agora) {
        if (revogadaEm == null) {
            this.revogadaEm = agora;
            this.motivoRevogacao = motivo;
        }
    }

    public boolean ativa() {
        return revogadaEm == null;
    }

    public boolean renovacaoExpirada(Instant agora) {
        return !agora.isBefore(renovacaoExpiraEm);
    }

    public UUID getUsuarioId() {
        return usuarioId;
    }

    public UUID getDispositivoId() {
        return dispositivoId;
    }

    public Instant getAcessoExpiraEm() {
        return acessoExpiraEm;
    }

    public Instant getCriadaEm() {
        return criadaEm;
    }

    public Instant getUltimoUsoEm() {
        return ultimoUsoEm;
    }

    public MotivoRevogacao getMotivoRevogacao() {
        return motivoRevogacao;
    }
}
