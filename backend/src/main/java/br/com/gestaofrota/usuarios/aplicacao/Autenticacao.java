package br.com.gestaofrota.usuarios.aplicacao;

import br.com.gestaofrota.auditoria.aplicacao.Auditoria;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.usuarios.dominio.Dispositivo;
import br.com.gestaofrota.usuarios.dominio.DispositivoRepositorio;
import br.com.gestaofrota.usuarios.dominio.Email;
import br.com.gestaofrota.usuarios.dominio.Papel;
import br.com.gestaofrota.usuarios.dominio.Sessao;
import br.com.gestaofrota.usuarios.dominio.SessaoRepositorio;
import br.com.gestaofrota.usuarios.dominio.Usuario;
import br.com.gestaofrota.usuarios.dominio.UsuarioRepositorio;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Login, renovação, saída e validação do token a cada requisição (D-006, docs/SEGURANCA.md §1).
 *
 * <p>Os métodos públicos não são {@code @Transactional} de propósito: o BCrypt (lento com 0,1 CPU) roda FORA da
 * transação, para não segurar uma das 3 conexões do pool enquanto calcula; e a falha de login precisa ser registrada
 * mesmo quando o login é recusado. As partes que gravam usam {@link TransactionTemplate}.
 */
@Service
public class Autenticacao {

    public record DadosDispositivo(UUID identificador, String nome, Dispositivo.Plataforma plataforma) {
    }

    public record ResultadoLogin(ParDeTokens tokens, UUID usuarioId, String nome, Papel papel) {
    }

    private static final String SENHA_FICTICIA = "senha-ficticia-para-tempo-constante";

    private final UsuarioRepositorio usuarios;
    private final DispositivoRepositorio dispositivos;
    private final SessaoRepositorio sessoesRepositorio;
    private final Sessoes sessoes;
    private final LimiteDeTentativas limite;
    private final PasswordEncoder senhas;
    private final Auditoria auditoria;
    private final ConfiguracaoDeSessao config;
    private final TransactionTemplate transacao;
    private final Clock relogio;
    private volatile String hashFicticio;

    Autenticacao(UsuarioRepositorio usuarios, DispositivoRepositorio dispositivos, SessaoRepositorio sessoesRepositorio,
                 Sessoes sessoes, LimiteDeTentativas limite, PasswordEncoder senhas, Auditoria auditoria,
                 ConfiguracaoDeSessao config, TransactionTemplate transacao, Clock relogio) {
        this.usuarios = usuarios;
        this.dispositivos = dispositivos;
        this.sessoesRepositorio = sessoesRepositorio;
        this.sessoes = sessoes;
        this.limite = limite;
        this.senhas = senhas;
        this.auditoria = auditoria;
        this.config = config;
        this.transacao = transacao;
        this.relogio = relogio;
    }

    public ResultadoLogin entrar(String emailDigitado, String senha, DadosDispositivo aparelho, String ip) {
        String email = Email.normalizar(emailDigitado);
        limite.verificar(LimiteDeTentativas.Tipo.LOGIN, email, ip);

        Optional<Usuario> encontrado = usuarios.findByEmail(email);
        boolean senhaConfere;
        if (encontrado.isPresent()) {
            senhaConfere = senhas.matches(senha, encontrado.get().getSenhaHash());
        } else {
            // E-mail inexistente também paga um BCrypt (resultado descartado): o tempo de resposta fica parecido
            // e não revela quais e-mails estão cadastrados.
            senhas.matches(senha, hashFicticio());
            senhaConfere = false;
        }
        if (!senhaConfere) {
            limite.registrar(LimiteDeTentativas.Tipo.LOGIN, email, ip, false);
            throw new ErroAplicacao(ErroAplicacao.Categoria.NAO_AUTENTICADO, "CREDENCIAIS_INVALIDAS",
                "E-mail ou senha inválidos.");
        }
        limite.registrar(LimiteDeTentativas.Tipo.LOGIN, email, ip, true);

        // Só depois de a senha conferir é que se revela a situação da conta (docs/SEGURANCA.md §1.5).
        Usuario usuario = encontrado.get();
        if (!usuario.isAtivo()) {
            throw usuario.situacao() == Usuario.Situacao.AGUARDANDO
                ? new ErroAplicacao(ErroAplicacao.Categoria.PERMISSAO_NEGADA, "AGUARDANDO_APROVACAO",
                    "Sua conta ainda aguarda a aprovação do gestor.")
                : new ErroAplicacao(ErroAplicacao.Categoria.PERMISSAO_NEGADA, "USUARIO_DESATIVADO",
                    "Sua conta foi desativada. Fale com o gestor.");
        }

        ParDeTokens tokens = transacao.execute(tx -> {
            Instant agora = relogio.instant();
            Dispositivo dispositivo = dispositivos
                .findByUsuarioIdAndIdentificadorDispositivo(usuario.getId(), aparelho.identificador())
                .orElseGet(() -> dispositivos.save(new Dispositivo(usuario.getId(), aparelho.identificador(),
                    aparelho.nome(), aparelho.plataforma(), agora)));
            dispositivo.atualizarIdentificacao(aparelho.nome(), aparelho.plataforma());
            if (dispositivo.reativarSeRevogado()) {
                auditoria.registrar(Auditoria.Registro.de(usuario.getId(), dispositivo.getId(), "DISPOSITIVO",
                    dispositivo.getId(), "DISPOSITIVO_REATIVADO_POR_LOGIN"));
            }
            // Uma sessão ativa por usuário e aparelho: um login novo encerra a anterior do mesmo aparelho.
            sessoesRepositorio.findByUsuarioIdAndDispositivoIdAndRevogadaEmIsNull(usuario.getId(), dispositivo.getId())
                .forEach(s -> s.revogar(Sessao.MotivoRevogacao.NOVO_LOGIN, agora));
            return sessoes.abrir(usuario.getId(), dispositivo.getId());
        });
        return new ResultadoLogin(tokens, usuario.getId(), usuario.getNome(), usuario.getPapel());
    }

    /**
     * Troca o token de renovação por um par novo (rotação). Se receber um token já trocado fora da tolerância, alguém
     * copiou o token: a sessão inteira é revogada (detecção de reuso, docs/SEGURANCA.md §1.4).
     */
    public Renovacao renovar(String tokenRenovacao) {
        if (tokenRenovacao == null || tokenRenovacao.isBlank()) {
            throw sessaoInvalida();
        }
        byte[] hash = Tokens.hash(tokenRenovacao);
        Resultado resultado = transacao.execute(tx -> {
            Instant agora = relogio.instant();
            Optional<Sessao> atual = sessoesRepositorio.findByTokenRenovacaoHash(hash);
            if (atual.isPresent()) {
                Sessao s = atual.get();
                if (!s.ativa() || s.renovacaoExpirada(agora) || !contaEAparelhoAtivos(s)) {
                    return Resultado.INVALIDA;
                }
                return new Resultado(sessoes.rotacionar(s), s.getUsuarioId());
            }
            Optional<Sessao> anterior = sessoesRepositorio.findByRenovacaoAnteriorHash(hash);
            if (anterior.isPresent() && anterior.get().ativa()) {
                Sessao s = anterior.get();
                if (s.dentroDaToleranciaDeReuso(agora, config.toleranciaReuso()) && !s.renovacaoExpirada(agora)
                    && contaEAparelhoAtivos(s)) {
                    return new Resultado(sessoes.rotacionar(s), s.getUsuarioId());
                }
                s.revogar(Sessao.MotivoRevogacao.REUSO_DETECTADO, agora);
                auditoria.registrar(Auditoria.Registro.de(s.getUsuarioId(), s.getDispositivoId(), "SESSAO", s.getId(),
                    "REUSO_DE_TOKEN_DETECTADO"));
                return Resultado.INVALIDA;
            }
            return Resultado.INVALIDA;
        });
        // A revogação por reuso já foi gravada (a transação terminou); só agora a requisição é recusada.
        if (resultado.tokens() == null) {
            throw sessaoInvalida();
        }
        return new Renovacao(resultado.tokens(), resultado.usuarioId());
    }

    /**
     * Tokens novos e DE QUEM são. Abas do mesmo navegador dividem o cookie: se outra pessoa entrou numa aba, a
     * renovação feita na outra devolve a sessão dessa pessoa, e o aplicativo precisa perceber a troca.
     */
    public record Renovacao(ParDeTokens tokens, UUID usuarioId) {
    }

    /** Encerra a sessão do token de renovação informado. Sem token, ou com token desconhecido, não faz nada. */
    public void sair(String tokenRenovacao) {
        if (tokenRenovacao == null || tokenRenovacao.isBlank()) {
            return;
        }
        transacao.executeWithoutResult(tx -> sessoesRepositorio.findByTokenRenovacaoHash(Tokens.hash(tokenRenovacao))
            .ifPresent(s -> s.revogar(Sessao.MotivoRevogacao.LOGOUT, relogio.instant())));
    }

    /**
     * Validação de cada requisição: uma consulta que junta sessão, usuário e aparelho. Usuário inativo ou aparelho
     * revogado ficam de fora na hora, sem esperar o token expirar.
     */
    public Optional<UsuarioAutenticado> autenticar(String tokenAcesso) {
        if (tokenAcesso == null || tokenAcesso.isBlank() || tokenAcesso.length() > 100) {
            return Optional.empty();
        }
        Instant agora = relogio.instant();
        return transacao.execute(tx -> sessoesRepositorio.buscarValidaPorTokenDeAcesso(Tokens.hash(tokenAcesso), agora)
            .map(v -> {
                if (v.ultimoUsoEm().plus(config.intervaloRegistroUso()).isBefore(agora)) {
                    sessoesRepositorio.registrarUso(v.sessaoId(), agora);
                }
                return new UsuarioAutenticado(v.usuarioId(), v.papel(), v.sessaoId(), v.dispositivoId());
            }));
    }

    private boolean contaEAparelhoAtivos(Sessao s) {
        boolean usuarioAtivo = usuarios.findById(s.getUsuarioId()).map(Usuario::isAtivo).orElse(false);
        boolean aparelhoAtivo = dispositivos.findById(s.getDispositivoId()).map(Dispositivo::isAtivo).orElse(false);
        return usuarioAtivo && aparelhoAtivo;
    }

    private String hashFicticio() {
        if (hashFicticio == null) {
            hashFicticio = senhas.encode(SENHA_FICTICIA);
        }
        return hashFicticio;
    }

    private static ErroAplicacao sessaoInvalida() {
        return new ErroAplicacao(ErroAplicacao.Categoria.NAO_AUTENTICADO, "SESSAO_INVALIDA",
            "Sua sessão expirou. Entre novamente.");
    }

    private record Resultado(ParDeTokens tokens, UUID usuarioId) {
        static final Resultado INVALIDA = new Resultado(null, null);
    }
}
