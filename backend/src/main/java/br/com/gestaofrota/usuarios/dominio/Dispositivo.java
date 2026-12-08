package br.com.gestaofrota.usuarios.dominio;

import br.com.gestaofrota.compartilhado.dominio.EntidadeComIdAtribuido;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Aparelho usado por um usuário (§7.6). O {@code identificadorDispositivo} é um UUID criado pelo aplicativo na
 * instalação: não é IMEI nem número de série. No mesmo celular, dois usuários têm registros diferentes (cenário I).
 */
@Entity
@Table(name = "dispositivos")
public class Dispositivo extends EntidadeComIdAtribuido {

    public enum Plataforma {
        ANDROID,
        IOS,
        DESKTOP,
        OUTRA
    }

    @Column(name = "usuario_id", nullable = false)
    private UUID usuarioId;

    @Column(name = "identificador_dispositivo", nullable = false)
    private UUID identificadorDispositivo;

    @Column(nullable = false, length = 60)
    private String nome;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Plataforma plataforma;

    @Column(name = "ultima_sincronizacao")
    private Instant ultimaSincronizacao;

    @Column(nullable = false)
    private boolean ativo;

    @Column(name = "revogado_em")
    private Instant revogadoEm;

    @Column(name = "revogado_por")
    private UUID revogadoPor;

    @Column(name = "criado_em", nullable = false)
    private Instant criadoEm;

    protected Dispositivo() {
    }

    public Dispositivo(UUID usuarioId, UUID identificador, String nome, Plataforma plataforma, Instant agora) {
        super(UUID.randomUUID());
        this.usuarioId = usuarioId;
        this.identificadorDispositivo = identificador;
        this.nome = limitar(nome);
        this.plataforma = plataforma;
        this.ativo = true;
        this.criadoEm = agora;
    }

    /** No login, o nome e a plataforma são atualizados (o usuário pode ter trocado de navegador). */
    public void atualizarIdentificacao(String nome, Plataforma plataforma) {
        this.nome = limitar(nome);
        this.plataforma = plataforma;
    }

    /**
     * Um login com senha correta reativa um aparelho revogado. A revogação serve para derrubar sessões que não exigem
     * senha (aparelho perdido com o aplicativo aberto); quem sabe a senha poderia entrar de qualquer outro aparelho.
     */
    public boolean reativarSeRevogado() {
        if (ativo) {
            return false;
        }
        this.ativo = true;
        this.revogadoEm = null;
        this.revogadoPor = null;
        return true;
    }

    public void revogar(UUID gestorId, Instant agora) {
        if (!ativo) {
            throw ErroAplicacao.regra("DISPOSITIVO_JA_REVOGADO", "Este aparelho já foi revogado.");
        }
        this.ativo = false;
        this.revogadoEm = agora;
        this.revogadoPor = gestorId;
    }

    private static String limitar(String nome) {
        String n = nome == null || nome.isBlank() ? "Aparelho" : nome.strip();
        return n.length() > 60 ? n.substring(0, 60) : n;
    }

    public UUID getUsuarioId() {
        return usuarioId;
    }

    public UUID getIdentificadorDispositivo() {
        return identificadorDispositivo;
    }

    public String getNome() {
        return nome;
    }

    public Plataforma getPlataforma() {
        return plataforma;
    }

    public Instant getUltimaSincronizacao() {
        return ultimaSincronizacao;
    }

    public boolean isAtivo() {
        return ativo;
    }

    public Instant getCriadoEm() {
        return criadoEm;
    }
}
