package br.com.gestaofrota.notificacoes.api;

import br.com.gestaofrota.notificacoes.aplicacao.Notificacoes;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Notificações do aparelho (etapa 10.7). Qualquer pessoa logada, gestor ou motorista; cada uma mexe só na própria
 * inscrição. O corpo da inscrição é o {@code PushSubscription.toJSON()} do navegador.
 */
@RestController
class NotificacoesController {

    private final Notificacoes notificacoes;

    NotificacoesController(Notificacoes notificacoes) {
        this.notificacoes = notificacoes;
    }

    record Chave(String chavePublica) {
    }

    record Chaves(String p256dh, String auth) {
    }

    record Inscricao(String endpoint, Chaves keys) {
    }

    record Endereco(String endpoint) {
    }

    record Situacao(boolean ativo) {
    }

    /** A chave pública VAPID; {@code chavePublica: null} quando o envio está desligado no servidor. */
    @GetMapping("/api/notificacoes/chave")
    Chave chave() {
        return new Chave(notificacoes.chavePublica());
    }

    @GetMapping("/api/notificacoes/inscricao")
    Situacao situacao(@AuthenticationPrincipal UsuarioAutenticado ator, @RequestParam String endpoint) {
        return new Situacao(notificacoes.ativo(ator, endpoint));
    }

    @PostMapping("/api/notificacoes/inscricao")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void inscrever(@AuthenticationPrincipal UsuarioAutenticado ator, @RequestBody Inscricao i) {
        notificacoes.inscrever(ator, i.endpoint(), i.keys() == null ? null : i.keys().p256dh(),
            i.keys() == null ? null : i.keys().auth());
    }

    @PostMapping("/api/notificacoes/inscricao/cancelar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancelar(@AuthenticationPrincipal UsuarioAutenticado ator, @RequestBody Endereco e) {
        notificacoes.cancelar(ator, e.endpoint());
    }
}
