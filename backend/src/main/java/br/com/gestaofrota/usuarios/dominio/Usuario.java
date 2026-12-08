package br.com.gestaofrota.usuarios.dominio;

import br.com.gestaofrota.compartilhado.dominio.EntidadeComIdAtribuido;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/**
 * Usuário do sistema (§7.1, regras U1–U7 de docs/REGRAS-NEGOCIO.md). As transições de situação (aprovar, desativar,
 * promover) ficam aqui, para que nenhum caso de uso consiga, por exemplo, promover um usuário inativo.
 */
@Entity
@Table(name = "usuarios")
public class Usuario extends EntidadeComIdAtribuido {

    public enum Situacao {
        AGUARDANDO,
        ATIVO,
        INATIVO
    }

    @Column(nullable = false, length = 120)
    private String nome;

    @Column(nullable = false, length = 254)
    private String email;

    @Column(name = "senha_hash", nullable = false, length = 100)
    private String senhaHash;

    @Column(length = 20)
    private String telefone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Papel papel;

    @Column(nullable = false)
    private boolean ativo;

    @Column(name = "aprovado_em")
    private Instant aprovadoEm;

    @Column(name = "aprovado_por")
    private UUID aprovadoPor;

    @Column(name = "desativado_em")
    private Instant desativadoEm;

    @Column(name = "desativado_por")
    private UUID desativadoPor;

    @Column(name = "senha_alterada_em", nullable = false)
    private Instant senhaAlteradaEm;

    @Version
    private long versao;

    @Column(name = "criado_em", nullable = false)
    private Instant criadoEm;

    @Column(name = "atualizado_em", nullable = false)
    private Instant atualizadoEm;

    @Column(name = "criado_por")
    private UUID criadoPor;

    @Column(name = "atualizado_por")
    private UUID atualizadoPor;

    protected Usuario() {
    }

    private Usuario(UUID id, String nome, String email, String senhaHash, String telefone, Instant agora) {
        super(id);
        this.nome = nome.strip();
        this.email = Email.normalizar(email);
        this.senhaHash = senhaHash;
        this.telefone = telefone == null || telefone.isBlank() ? null : telefone.strip();
        this.papel = Papel.MOTORISTA;
        this.ativo = false;
        this.senhaAlteradaEm = agora;
        this.criadoEm = agora;
        this.atualizadoEm = agora;
    }

    /** Todo cadastro público nasce MOTORISTA e inativo (U3). O papel nunca vem da requisição. */
    public static Usuario cadastrar(UUID id, String nome, String email, String senhaHash, String telefone, Instant agora) {
        return new Usuario(id, nome, email, senhaHash, telefone, agora);
    }

    /** Usado só quando o cadastro venceu a disputa atômica pelo primeiro gestor (U2). */
    public void tornarGestorInicial(Instant agora) {
        this.papel = Papel.GESTOR;
        this.ativo = true;
        this.aprovadoEm = agora;
        this.aprovadoPor = getId();
        tocar(getId(), agora);
    }

    public void aprovar(UUID gestorId, Instant agora) {
        if (ativo) {
            throw ErroAplicacao.regra("USUARIO_JA_ATIVO", "Este usuário já está ativo.");
        }
        this.ativo = true;
        this.aprovadoEm = agora;
        this.aprovadoPor = gestorId;
        this.desativadoEm = null;
        this.desativadoPor = null;
        tocar(gestorId, agora);
    }

    public void desativar(UUID gestorId, Instant agora) {
        if (getId().equals(gestorId)) {
            throw ErroAplicacao.regra("NAO_PODE_DESATIVAR_A_SI_MESMO", "Você não pode desativar a sua própria conta.");
        }
        if (!ativo) {
            throw ErroAplicacao.regra("USUARIO_JA_INATIVO", "Este usuário já está inativo.");
        }
        this.ativo = false;
        this.desativadoEm = agora;
        this.desativadoPor = gestorId;
        tocar(gestorId, agora);
    }

    /** D-010: só um usuário ativo e motorista pode ser promovido. */
    public void promoverAGestor(UUID gestorId, Instant agora) {
        if (!ativo) {
            throw ErroAplicacao.regra("USUARIO_INATIVO", "Só é possível promover um usuário ativo.");
        }
        if (papel == Papel.GESTOR) {
            throw ErroAplicacao.regra("USUARIO_JA_GESTOR", "Este usuário já é gestor.");
        }
        this.papel = Papel.GESTOR;
        tocar(gestorId, agora);
    }

    public void trocarSenha(String novoHash, UUID quemAlterou, Instant agora) {
        this.senhaHash = novoHash;
        this.senhaAlteradaEm = agora;
        tocar(quemAlterou, agora);
    }

    public Situacao situacao() {
        if (ativo) {
            return Situacao.ATIVO;
        }
        return aprovadoEm == null ? Situacao.AGUARDANDO : Situacao.INATIVO;
    }

    private void tocar(UUID quem, Instant agora) {
        this.atualizadoPor = quem;
        this.atualizadoEm = agora;
    }

    public String getNome() {
        return nome;
    }

    public String getEmail() {
        return email;
    }

    public String getSenhaHash() {
        return senhaHash;
    }

    public String getTelefone() {
        return telefone;
    }

    public Papel getPapel() {
        return papel;
    }

    public boolean isAtivo() {
        return ativo;
    }

    public Instant getAprovadoEm() {
        return aprovadoEm;
    }

    public Instant getDesativadoEm() {
        return desativadoEm;
    }

    public Instant getCriadoEm() {
        return criadoEm;
    }

    public long getVersao() {
        return versao;
    }
}
