package br.com.gestaofrota.financeiro.api;

import br.com.gestaofrota.compartilhado.dominio.Dinheiro;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.financeiro.aplicacao.Despesas;
import br.com.gestaofrota.financeiro.aplicacao.Recebimentos;
import br.com.gestaofrota.financeiro.dominio.Despesa;
import br.com.gestaofrota.financeiro.dominio.Recebimento;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Despesas (gestor e motorista) e recebimentos (só gestor) — docs/API.md §3 e §4.
 * As rotas /api/motorista/** só aceitam MOTORISTA e /api/gestor/** só GESTOR (SegurancaConfig).
 */
@RestController
class FinanceiroController {

    /** {@code responsavelId}: só gestor e só em multa (Fase 10). */
    record DespesaRequisicao(UUID id, Despesa.Categoria categoria, String valor, String litros, LocalDate data,
                             String descricao, Instant ocorridoEm, String justificativa, UUID responsavelId) {

        Despesa.Dados dados() {
            return new Despesa.Dados(categoria, Dinheiro.ler(valor, "valor"), FinanceiroController.litros(litros), data,
                descricao, responsavelId);
        }
    }

    record CorrecaoDespesaRequisicao(@NotNull Long versao, Despesa.Categoria categoria, String valor, String litros,
                                     LocalDate data, String descricao, String justificativa, UUID responsavelId) {
    }

    record MotivoRequisicao(String motivo) {
    }

    record RecebimentoRequisicao(UUID id, String valor, LocalDate data, Recebimento.Forma forma, String descricao) {
    }

    /** Valores como texto decimal; o motorista recebe a MESMA forma (despesa não é dado restrito para ele). */
    record DespesaDto(UUID id, long versao, UUID viagemId, Despesa.Categoria categoria, String valor, String litros,
                      LocalDate data, String descricao, Instant ocorridoEm, boolean cancelada,
                      String motivoCancelamento, UUID responsavelId,
                      @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                      Boolean lancadaPorVoce) {

        static DespesaDto de(Despesas.DespesaResumo d) {
            return new DespesaDto(d.id(), d.versao(), d.viagemId(), d.categoria(), Dinheiro.texto(d.valor()),
                d.litros() == null ? null : d.litros().stripTrailingZeros().toPlainString(), d.data(), d.descricao(),
                d.ocorridoEm(), d.cancelada(), d.motivoCancelamento(), d.responsavelId(), d.lancadaPorVoce());
        }
    }

    record DespesaAcaoDto(DespesaDto despesa, List<String> avisos) {

        static DespesaAcaoDto de(Despesas.ResultadoDespesa r) {
            return new DespesaAcaoDto(DespesaDto.de(r.despesa()), r.avisos());
        }
    }

    record RecebimentoDto(UUID id, long versao, UUID viagemId, String valor, LocalDate data, Recebimento.Forma forma,
                          String descricao, boolean estornado, String motivoEstorno, Instant criadoEm) {

        static RecebimentoDto de(Recebimentos.RecebimentoResumo r) {
            return new RecebimentoDto(r.id(), r.versao(), r.viagemId(), Dinheiro.texto(r.valor()), r.data(), r.forma(),
                r.descricao(), r.estornado(), r.motivoEstorno(), r.criadoEm());
        }
    }

    private static final Pattern LITROS = Pattern.compile("^\\d{1,7}(\\.\\d{1,3})?$");

    private final Despesas despesas;
    private final Recebimentos recebimentos;

    FinanceiroController(Despesas despesas, Recebimentos recebimentos) {
        this.despesas = despesas;
        this.recebimentos = recebimentos;
    }

    // ------------------------------------------------------------------ despesas: gestor

    @GetMapping("/api/gestor/viagens/{viagemId}/despesas")
    List<DespesaDto> listarGestor(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID viagemId) {
        return despesas.listar(ator, viagemId).stream().map(DespesaDto::de).toList();
    }

    @PostMapping("/api/gestor/viagens/{viagemId}/despesas")
    @ResponseStatus(HttpStatus.CREATED)
    DespesaAcaoDto lancarGestor(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID viagemId,
                                @RequestBody DespesaRequisicao r) {
        return lancar(ator, viagemId, r);
    }

    @PatchMapping("/api/gestor/despesas/{id}")
    DespesaAcaoDto corrigirGestor(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                                  @Valid @RequestBody CorrecaoDespesaRequisicao r) {
        return corrigir(ator, id, r);
    }

    @PostMapping("/api/gestor/despesas/{id}/cancelar")
    DespesaDto cancelarGestor(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                              @RequestBody MotivoRequisicao r) {
        return DespesaDto.de(despesas.cancelar(ator, id, r.motivo()));
    }

    // ------------------------------------------------------------------ despesas: motorista

    @GetMapping("/api/motorista/viagens/{viagemId}/despesas")
    List<DespesaDto> listarMotorista(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID viagemId) {
        return despesas.listar(ator, viagemId).stream().map(DespesaDto::de).toList();
    }

    @PostMapping("/api/motorista/viagens/{viagemId}/despesas")
    @ResponseStatus(HttpStatus.CREATED)
    DespesaAcaoDto lancarMotorista(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID viagemId,
                                   @RequestBody DespesaRequisicao r) {
        return lancar(ator, viagemId, r);
    }

    @PatchMapping("/api/motorista/despesas/{id}")
    DespesaAcaoDto corrigirMotorista(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                                     @Valid @RequestBody CorrecaoDespesaRequisicao r) {
        return corrigir(ator, id, r);
    }

    @PostMapping("/api/motorista/despesas/{id}/cancelar")
    DespesaDto cancelarMotorista(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                                 @RequestBody MotivoRequisicao r) {
        return DespesaDto.de(despesas.cancelar(ator, id, r.motivo()));
    }

    // ------------------------------------------------------------------ recebimentos: só gestor

    @GetMapping("/api/gestor/viagens/{viagemId}/recebimentos")
    List<RecebimentoDto> listarRecebimentos(@AuthenticationPrincipal UsuarioAutenticado ator,
                                            @PathVariable UUID viagemId) {
        return recebimentos.listar(ator, viagemId).stream().map(RecebimentoDto::de).toList();
    }

    @PostMapping("/api/gestor/viagens/{viagemId}/recebimentos")
    @ResponseStatus(HttpStatus.CREATED)
    RecebimentoDto registrarRecebimento(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID viagemId,
                                        @RequestBody RecebimentoRequisicao r) {
        return RecebimentoDto.de(recebimentos.registrar(ator, viagemId, new Recebimentos.NovoRecebimento(r.id(),
            Dinheiro.ler(r.valor(), "valor"), r.data(), r.forma(), r.descricao())));
    }

    @PostMapping("/api/gestor/recebimentos/{id}/estornar")
    RecebimentoDto estornar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                            @RequestBody MotivoRequisicao r) {
        return RecebimentoDto.de(recebimentos.estornar(ator, id, r.motivo()));
    }

    // ------------------------------------------------------------------ apoio

    private DespesaAcaoDto lancar(UsuarioAutenticado ator, UUID viagemId, DespesaRequisicao r) {
        return DespesaAcaoDto.de(despesas.lancar(ator, viagemId,
            new Despesas.NovaDespesa(r.id(), r.dados(), r.ocorridoEm(), r.justificativa())));
    }

    private DespesaAcaoDto corrigir(UsuarioAutenticado ator, UUID id, CorrecaoDespesaRequisicao r) {
        var dados = new Despesa.Dados(r.categoria(), Dinheiro.ler(r.valor(), "valor"), litros(r.litros()), r.data(),
            r.descricao(), r.responsavelId());
        return DespesaAcaoDto.de(despesas.corrigir(ator, id, r.versao(), dados, r.justificativa()));
    }

    /** Litros não é dinheiro: até 3 casas (ex.: "312.450"). Também chega como texto, pelo mesmo motivo. */
    static BigDecimal litros(String texto) {
        if (texto == null || texto.isBlank()) {
            return null;
        }
        if (!LITROS.matcher(texto.strip()).matches()) {
            throw ErroAplicacao.dadosInvalidos("LITROS_INVALIDOS", "Litros: use número com ponto e até 3 casas.");
        }
        return new BigDecimal(texto.strip()).setScale(3);
    }
}
