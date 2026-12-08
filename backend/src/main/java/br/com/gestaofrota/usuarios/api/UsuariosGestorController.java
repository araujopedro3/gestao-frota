package br.com.gestaofrota.usuarios.api;

import br.com.gestaofrota.usuarios.aplicacao.GestaoDeUsuarios;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import br.com.gestaofrota.usuarios.dominio.Usuario;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Aba "Usuários" do gestor (docs/API.md §3). O papel GESTOR é exigido em SegurancaConfig e de novo no serviço. */
@RestController
@RequestMapping("/api/gestor")
class UsuariosGestorController {

    record ConfirmacaoDeSenha(@NotNull @Size(max = 200) String senhaConfirmacao) {
    }

    record CodigosEmergencia(List<String> codigos) {
    }

    private final GestaoDeUsuarios gestao;

    UsuariosGestorController(GestaoDeUsuarios gestao) {
        this.gestao = gestao;
    }

    @GetMapping("/usuarios")
    List<GestaoDeUsuarios.UsuarioResumo> listar(@AuthenticationPrincipal UsuarioAutenticado ator,
                                                @RequestParam(required = false) Usuario.Situacao situacao) {
        return gestao.listar(ator, situacao);
    }

    @PostMapping("/usuarios/{id}/aprovar")
    GestaoDeUsuarios.UsuarioResumo aprovar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id) {
        return gestao.aprovar(ator, id);
    }

    @PostMapping("/usuarios/{id}/desativar")
    GestaoDeUsuarios.UsuarioResumo desativar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id) {
        return gestao.desativar(ator, id);
    }

    @PostMapping("/usuarios/{id}/promover")
    GestaoDeUsuarios.UsuarioResumo promover(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                                            @Valid @RequestBody ConfirmacaoDeSenha r) {
        return gestao.promover(ator, id, r.senhaConfirmacao());
    }

    @PostMapping("/usuarios/{id}/codigo-redefinicao")
    GestaoDeUsuarios.CodigoGerado codigoDeRedefinicao(@AuthenticationPrincipal UsuarioAutenticado ator,
                                                      @PathVariable UUID id) {
        return gestao.gerarCodigoDeRedefinicao(ator, id);
    }

    @GetMapping("/usuarios/{id}/dispositivos")
    List<GestaoDeUsuarios.DispositivoResumo> dispositivos(@AuthenticationPrincipal UsuarioAutenticado ator,
                                                          @PathVariable UUID id) {
        return gestao.dispositivos(ator, id);
    }

    @PostMapping("/dispositivos/{id}/revogar")
    ResponseEntity<Void> revogar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id) {
        gestao.revogarDispositivo(ator, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/eu/codigos-emergencia")
    CodigosEmergencia novosCodigosDeEmergencia(@AuthenticationPrincipal UsuarioAutenticado ator,
                                               @Valid @RequestBody ConfirmacaoDeSenha r) {
        return new CodigosEmergencia(gestao.gerarNovosCodigosDeEmergencia(ator, r.senhaConfirmacao()));
    }
}
