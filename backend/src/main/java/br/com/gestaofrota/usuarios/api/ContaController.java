package br.com.gestaofrota.usuarios.api;

import br.com.gestaofrota.usuarios.aplicacao.Conta;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** O próprio usuário logado, de qualquer papel (docs/API.md §2). */
@RestController
@RequestMapping("/api/eu")
class ContaController {

    record TrocaDeSenha(@NotNull @Size(max = 200) String senhaAtual, @NotNull String novaSenha) {
    }

    private final Conta conta;

    ContaController(Conta conta) {
        this.conta = conta;
    }

    @GetMapping
    Conta.Perfil eu(@AuthenticationPrincipal UsuarioAutenticado ator) {
        return conta.perfil(ator);
    }

    @PostMapping("/senha")
    ResponseEntity<Void> trocarSenha(@AuthenticationPrincipal UsuarioAutenticado ator,
                                     @Valid @RequestBody TrocaDeSenha r) {
        conta.trocarSenha(ator, r.senhaAtual(), r.novaSenha());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/sessoes")
    List<Conta.SessaoResumo> sessoes(@AuthenticationPrincipal UsuarioAutenticado ator) {
        return conta.sessoes(ator);
    }

    @DeleteMapping("/sessoes/{id}")
    ResponseEntity<Void> encerrar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id) {
        conta.encerrarSessao(ator, id);
        return ResponseEntity.noContent().build();
    }
}
