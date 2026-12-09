package br.com.gestaofrota.sincronizacao.api;

import br.com.gestaofrota.sincronizacao.aplicacao.Conflitos;
import br.com.gestaofrota.sincronizacao.aplicacao.PendenciasDaFrota;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Conflitos e Pendências da frota (API.md §7, SINCRONIZACAO.md §6.3 e §7). Só o gestor, e só com conexão: decidir
 * exige ver o valor atual do servidor (decisão B da Fase 6).
 */
@RestController
@RequestMapping("/api/gestor")
class ConflitosController {

    record Contagem(long conflitos, long pendencias) {
    }

    record ResolucaoRequisicao(Conflitos.Resolucao resolucao, String valor, String atualVisto, String justificativa) {
    }

    record TratamentoRequisicao(String justificativa) {
    }

    record DespesaLancada(UUID despesaId) {
    }

    private final Conflitos conflitos;
    private final PendenciasDaFrota pendencias;

    ConflitosController(Conflitos conflitos, PendenciasDaFrota pendencias) {
        this.conflitos = conflitos;
        this.pendencias = pendencias;
    }

    /** Para o número no menu: quantos conflitos abertos e quantas pendências da frota. */
    @GetMapping("/atencao")
    Contagem contagem(@AuthenticationPrincipal UsuarioAutenticado ator) {
        return new Contagem(conflitos.contarAbertos(ator), pendencias.contar(ator));
    }

    @GetMapping("/conflitos")
    List<Conflitos.ConflitoParaGestor> conflitos(@AuthenticationPrincipal UsuarioAutenticado ator) {
        return conflitos.abertos(ator);
    }

    @PostMapping("/conflitos/{id}/resolver")
    void resolver(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                  @RequestBody ResolucaoRequisicao r) {
        conflitos.resolver(ator, id, r.resolucao(), r.valor(), r.atualVisto(), r.justificativa());
    }

    @GetMapping("/pendencias-da-frota")
    List<PendenciasDaFrota.Pendencia> pendencias(@AuthenticationPrincipal UsuarioAutenticado ator) {
        return pendencias.listar(ator);
    }

    @PostMapping("/pendencias-da-frota/{id}/arquivar")
    void arquivar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                  @RequestBody TratamentoRequisicao r) {
        pendencias.arquivar(ator, id, r.justificativa());
    }

    @PostMapping("/pendencias-da-frota/{id}/lancar-como-administrativa")
    DespesaLancada lancar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                          @RequestBody TratamentoRequisicao r) {
        return new DespesaLancada(pendencias.lancarComoAdministrativa(ator, id, r.justificativa()));
    }
}
