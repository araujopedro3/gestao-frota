package br.com.gestaofrota.usuarios.api;

import br.com.gestaofrota.compartilhado.api.TratadorDeErros;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.usuarios.aplicacao.Autenticacao;
import br.com.gestaofrota.usuarios.aplicacao.CadastroDeUsuario;
import br.com.gestaofrota.usuarios.aplicacao.ConfiguracaoDeSessao;
import br.com.gestaofrota.usuarios.aplicacao.ParDeTokens;
import br.com.gestaofrota.usuarios.aplicacao.RedefinicaoDeSenha;
import br.com.gestaofrota.usuarios.dominio.Dispositivo;
import br.com.gestaofrota.usuarios.dominio.Papel;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/** Rotas públicas de autenticação (docs/API.md §2). */
@RestController
@RequestMapping("/api/auth")
class AutenticacaoController {

    static final String COOKIE = "frota_renovacao";
    static final String CAMINHO_COOKIE = "/api/auth";
    static final String CABECALHO_CSRF = "X-Frota-Csrf";

    record CadastroRequisicao(
        @NotBlank @Size(max = 120) String nome,
        @NotBlank @Size(max = 300) String email,
        @NotNull String senha,
        @Size(max = 20) String telefone) {
    }

    record CadastroResposta(String situacao, List<String> codigosEmergencia) {
    }

    record DispositivoRequisicao(@NotNull UUID identificador, @Size(max = 60) String nome,
                                 @NotNull Dispositivo.Plataforma plataforma) {
    }

    record LoginRequisicao(@NotBlank @Size(max = 254) String email, @NotNull @Size(max = 200) String senha,
                           @NotNull @Valid DispositivoRequisicao dispositivo) {
    }

    record UsuarioLogado(UUID id, String nome, Papel papel) {
    }

    record LoginResposta(String tokenAcesso, Instant expiraEm, UsuarioLogado usuario) {
    }

    /** {@code usuarioId}: de quem é o token (correção da 10.5: abas que dividem o cookie). */
    record RenovacaoResposta(String tokenAcesso, Instant expiraEm, UUID usuarioId) {
    }

    record RedefinicaoRequisicao(@NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 40) String codigo,
                                 @NotNull String novaSenha) {
    }

    private final CadastroDeUsuario cadastro;
    private final Autenticacao autenticacao;
    private final RedefinicaoDeSenha redefinicao;
    private final ConfiguracaoDeSessao config;

    AutenticacaoController(CadastroDeUsuario cadastro, Autenticacao autenticacao, RedefinicaoDeSenha redefinicao,
                           ConfiguracaoDeSessao config) {
        this.cadastro = cadastro;
        this.autenticacao = autenticacao;
        this.redefinicao = redefinicao;
        this.config = config;
    }

    @PostMapping("/cadastro")
    ResponseEntity<CadastroResposta> cadastrar(@Valid @RequestBody CadastroRequisicao r, HttpServletRequest req) {
        var resultado = cadastro.cadastrar(
            new CadastroDeUsuario.NovoCadastro(r.nome(), r.email(), r.senha(), r.telefone()), req.getRemoteAddr());
        boolean gestor = !resultado.codigosEmergencia().isEmpty();
        return ResponseEntity.status(HttpStatus.CREATED).body(new CadastroResposta(
            gestor ? "GESTOR_ATIVO" : "AGUARDANDO_APROVACAO", gestor ? resultado.codigosEmergencia() : null));
    }

    @PostMapping("/login")
    ResponseEntity<LoginResposta> entrar(@Valid @RequestBody LoginRequisicao r, HttpServletRequest req) {
        var d = r.dispositivo();
        var resultado = autenticacao.entrar(r.email(), r.senha(),
            new Autenticacao.DadosDispositivo(d.identificador(), d.nome(), d.plataforma()), req.getRemoteAddr());
        ParDeTokens t = resultado.tokens();
        return ResponseEntity.ok()
            .header(HttpHeaders.SET_COOKIE, cookie(t.renovacao(), Duration.between(Instant.now(), t.renovacaoExpiraEm())))
            .body(new LoginResposta(t.acesso(), t.acessoExpiraEm(),
                new UsuarioLogado(resultado.usuarioId(), resultado.nome(), resultado.papel())));
    }

    @PostMapping("/renovar")
    ResponseEntity<?> renovar(@CookieValue(name = COOKIE, required = false) String token,
                                              @RequestHeader(name = CABECALHO_CSRF, required = false) String csrf,
                                              HttpServletRequest req) {
        exigirMesmaOrigem(csrf, req);
        Autenticacao.Renovacao r;
        try {
            r = autenticacao.renovar(token);
        } catch (ErroAplicacao e) {
            // Cookie inválido é apagado, para o aplicativo não insistir com ele.
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO))
                .body(TratadorDeErros.problema(HttpStatus.UNAUTHORIZED, e.codigo(), e.getMessage()));
        }
        ParDeTokens t = r.tokens();
        return ResponseEntity.ok()
            .header(HttpHeaders.SET_COOKIE, cookie(t.renovacao(), Duration.between(Instant.now(), t.renovacaoExpiraEm())))
            .body(new RenovacaoResposta(t.acesso(), t.acessoExpiraEm(), r.usuarioId()));
    }

    @PostMapping("/sair")
    ResponseEntity<Void> sair(@CookieValue(name = COOKIE, required = false) String token,
                              @RequestHeader(name = CABECALHO_CSRF, required = false) String csrf,
                              HttpServletRequest req) {
        exigirMesmaOrigem(csrf, req);
        autenticacao.sair(token);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).build();
    }

    @PostMapping("/redefinir")
    ResponseEntity<Void> redefinir(@Valid @RequestBody RedefinicaoRequisicao r, HttpServletRequest req) {
        redefinicao.redefinir(r.email(), r.codigo(), r.novaSenha(), req.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    private String cookie(String valor, Duration validade) {
        return ResponseCookie.from(COOKIE, valor)
            .httpOnly(true)
            .secure(config.cookieSeguro())
            .sameSite("Strict")
            .path(CAMINHO_COOKIE)
            .maxAge(validade.isNegative() ? Duration.ZERO : validade)
            .build()
            .toString();
    }

    /**
     * Proteção das rotas que usam cookie (docs/SEGURANCA.md §2): exige o cabeçalho {@code X-Frota-Csrf: 1}, que um
     * formulário de outro site não consegue enviar, e, quando o navegador informa {@code Origin}, que seja este site.
     */
    private static void exigirMesmaOrigem(String csrf, HttpServletRequest req) {
        String origem = req.getHeader(HttpHeaders.ORIGIN);
        String esperado = ServletUriComponentsBuilder.fromContextPath(req).replacePath(null).build().toUriString();
        if (!"1".equals(csrf) || (origem != null && !Objects.equals(origem, esperado))) {
            throw new ErroAplicacao(ErroAplicacao.Categoria.PERMISSAO_NEGADA, "ORIGEM_INVALIDA",
                "Requisição recusada por segurança.");
        }
    }
}
