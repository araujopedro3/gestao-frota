package br.com.gestaofrota.frota.api;

import br.com.gestaofrota.compartilhado.dominio.Dinheiro;
import br.com.gestaofrota.frota.aplicacao.GestaoDeCaminhoes;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Caminhões (docs/API.md §3). Dinheiro e peso trafegam como texto decimal; KM como inteiro. */
@RestController
@RequestMapping("/api/gestor/caminhoes")
class CaminhoesController {

    record CaminhaoRequisicao(UUID id, @NotNull String placa, @NotNull String modelo, @NotNull Integer ano,
                              @NotNull String capacidadeKg, Integer kmAtual, Long versao) {

        GestaoDeCaminhoes.DadosCaminhao dados() {
            return new GestaoDeCaminhoes.DadosCaminhao(placa, modelo, ano, Dinheiro.ler(capacidadeKg, "capacidadeKg"),
                kmAtual);
        }
    }

    record CaminhaoDto(UUID id, long versao, String placa, String modelo, int ano, String capacidadeKg, boolean ativo,
                       Integer ultimaKmConhecida) {

        static CaminhaoDto de(GestaoDeCaminhoes.CaminhaoResumo c) {
            return new CaminhaoDto(c.id(), c.versao(), c.placa(), c.modelo(), c.ano(), Dinheiro.texto(c.capacidadeKg()),
                c.ativo(), c.ultimaKmConhecida());
        }
    }

    private final GestaoDeCaminhoes gestao;

    CaminhoesController(GestaoDeCaminhoes gestao) {
        this.gestao = gestao;
    }

    @GetMapping
    List<CaminhaoDto> listar(@AuthenticationPrincipal UsuarioAutenticado ator) {
        return gestao.listar(ator).stream().map(CaminhaoDto::de).toList();
    }

    @GetMapping("/{id}")
    CaminhaoDto buscar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id) {
        return CaminhaoDto.de(gestao.buscar(ator, id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CaminhaoDto cadastrar(@AuthenticationPrincipal UsuarioAutenticado ator, @Valid @RequestBody CaminhaoRequisicao r) {
        return CaminhaoDto.de(gestao.cadastrar(ator, r.id(), r.dados()));
    }

    @PatchMapping("/{id}")
    CaminhaoDto editar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                       @Valid @RequestBody CaminhaoRequisicao r) {
        if (r.versao() == null) {
            throw br.com.gestaofrota.compartilhado.dominio.ErroAplicacao.dadosInvalidos("VERSAO_OBRIGATORIA",
                "Informe a versão que a tela leu.");
        }
        return CaminhaoDto.de(gestao.editar(ator, id, r.versao(), r.dados()));
    }

    @PostMapping("/{id}/desativar")
    CaminhaoDto desativar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id) {
        return CaminhaoDto.de(gestao.desativar(ator, id));
    }

    @PostMapping("/{id}/reativar")
    CaminhaoDto reativar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id) {
        return CaminhaoDto.de(gestao.reativar(ator, id));
    }
}
