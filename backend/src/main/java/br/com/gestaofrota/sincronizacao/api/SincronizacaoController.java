package br.com.gestaofrota.sincronizacao.api;

import br.com.gestaofrota.sincronizacao.aplicacao.ConsultaDeAlteracoes;
import br.com.gestaofrota.sincronizacao.aplicacao.EnvioDeOperacoes;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sincronização do aparelho (docs/API.md §6, SINCRONIZACAO.md §3–4). Autenticada como o resto de {@code /api};
 * a identidade de cada operação é conferida contra o token, nunca aceita do corpo.
 */
@RestController
@RequestMapping("/api/sync")
class SincronizacaoController {

    record EnvioRequisicao(List<EnvioDeOperacoes.Operacao> operacoes) {
    }

    record EnvioResposta(List<EnvioDeOperacoes.Resultado> resultados) {
    }

    private final EnvioDeOperacoes envio;
    private final ConsultaDeAlteracoes consulta;

    SincronizacaoController(EnvioDeOperacoes envio, ConsultaDeAlteracoes consulta) {
        this.envio = envio;
        this.consulta = consulta;
    }

    @PostMapping("/push")
    EnvioResposta push(@AuthenticationPrincipal UsuarioAutenticado ator, @RequestBody EnvioRequisicao corpo) {
        return new EnvioResposta(envio.processar(ator, corpo.operacoes()));
    }

    @GetMapping("/pull")
    ConsultaDeAlteracoes.Pagina pull(@AuthenticationPrincipal UsuarioAutenticado ator,
                                     @RequestParam(required = false) String cursor) {
        return consulta.buscar(ator, cursor);
    }
}
