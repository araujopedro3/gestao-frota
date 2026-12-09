package br.com.gestaofrota.viagens.api;

import br.com.gestaofrota.compartilhado.dominio.Dinheiro;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import br.com.gestaofrota.viagens.api.ViagemDtos.AcaoDto;
import br.com.gestaofrota.viagens.api.ViagemDtos.HistoricoGestorDto;
import br.com.gestaofrota.viagens.api.ViagemDtos.ViagemGestorDto;
import br.com.gestaofrota.viagens.aplicacao.ConsultaDeViagens;
import br.com.gestaofrota.viagens.aplicacao.ExecucaoDeViagens;
import br.com.gestaofrota.viagens.aplicacao.GestaoDeViagens;
import br.com.gestaofrota.viagens.aplicacao.HistoricoDeViagens;
import br.com.gestaofrota.viagens.aplicacao.Quilometragem;
import br.com.gestaofrota.viagens.dominio.Viagem;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Viagens e quilometragem, visão do gestor (docs/API.md §3). */
@RestController
@RequestMapping("/api/gestor")
class ViagensGestorController {

    /** Fase 10 (V8): coleta, entrega, data prevista de entrega e os valores da carga (só gestor), opcionais. */
    record DadosRequisicao(String cliente, String origem, String destino, String carga, String pesoKg,
                           String observacoes, String coletaLocal, String coletaEndereco, String coletaInfo, String entregaLocal,
                           String entregaEndereco, String entregaInfo, LocalDate dataPrevistaEntrega, String valorCarga,
                           String outrosValores, String outrosValoresDescricao) {

        Viagem.DadosOperacionais dados() {
            return new Viagem.DadosOperacionais(cliente, origem, destino, carga, Dinheiro.lerOpcional(pesoKg, "pesoKg"),
                observacoes, new Viagem.Detalhes(coletaLocal, coletaEndereco, coletaInfo, entregaLocal, entregaEndereco,
                    entregaInfo, dataPrevistaEntrega),
                new Viagem.ValoresDaCarga(Dinheiro.lerOpcional(valorCarga, "valorCarga"),
                    Dinheiro.lerOpcional(outrosValores, "outrosValores"), outrosValoresDescricao));
        }
    }

    record NovaViagemRequisicao(UUID id, @NotNull UUID motoristaId, @NotNull UUID caminhaoId, String cliente,
                                String origem, String destino, String carga, String pesoKg, String observacoes,
                                @NotNull String valorFrete, String coletaLocal, String coletaEndereco, String coletaInfo, String entregaLocal,
                           String entregaEndereco, String entregaInfo, LocalDate dataPrevistaEntrega, String valorCarga,
                           String outrosValores, String outrosValoresDescricao) {
    }

    /** PATCH: só os grupos enviados mudam. Os dados operacionais vão juntos (a tela manda o formulário inteiro). */
    record EdicaoRequisicao(@NotNull Long versao, DadosRequisicao dados, String valorFrete, UUID motoristaId,
                            UUID caminhaoId, LocalDate dataSaida, LocalDate dataChegada, String justificativa) {
    }

    record MotivoRequisicao(String motivo) {
    }

    /** {@code observacao}: só na finalização (no início é ignorada). */
    record TransicaoRequisicao(Integer km, LocalDate data, String justificativa, Instant ocorridoEm, String observacao) {
    }

    record CorrecaoKmRequisicao(Integer kmInicial, Integer kmFinal, String justificativa) {
    }

    record JustificativaRequisicao(String justificativa) {
    }

    private final ConsultaDeViagens consulta;
    private final GestaoDeViagens gestao;
    private final ExecucaoDeViagens execucao;
    private final HistoricoDeViagens historico;
    private final Quilometragem quilometragem;

    ViagensGestorController(ConsultaDeViagens consulta, GestaoDeViagens gestao, ExecucaoDeViagens execucao,
                            HistoricoDeViagens historico, Quilometragem quilometragem) {
        this.consulta = consulta;
        this.gestao = gestao;
        this.execucao = execucao;
        this.historico = historico;
        this.quilometragem = quilometragem;
    }

    @GetMapping("/viagens")
    List<ViagemGestorDto> listar(@AuthenticationPrincipal UsuarioAutenticado ator,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate de,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate ate,
                                 @RequestParam(required = false) Viagem.Status status,
                                 @RequestParam(required = false) UUID motoristaId,
                                 @RequestParam(required = false) UUID caminhaoId,
                                 @RequestParam(defaultValue = "0") int pagina,
                                 @RequestParam(defaultValue = "50") int tamanho) {
        return consulta.listarParaGestor(ator, new ConsultaDeViagens.Filtro(status, motoristaId, caminhaoId, de, ate),
            pagina, tamanho).stream().map(ViagemGestorDto::de).toList();
    }

    @PostMapping("/viagens")
    @ResponseStatus(HttpStatus.CREATED)
    AcaoDto<ViagemGestorDto> criar(@AuthenticationPrincipal UsuarioAutenticado ator,
                                   @Valid @RequestBody NovaViagemRequisicao r) {
        var dados = new DadosRequisicao(r.cliente(), r.origem(), r.destino(), r.carga(), r.pesoKg(), r.observacoes(),
            r.coletaLocal(), r.coletaEndereco(), r.coletaInfo(), r.entregaLocal(), r.entregaEndereco(), r.entregaInfo(),
            r.dataPrevistaEntrega(), r.valorCarga(), r.outrosValores(), r.outrosValoresDescricao());
        return AcaoDto.gestor(gestao.criar(ator, new GestaoDeViagens.NovaViagem(r.id(), r.motoristaId(), r.caminhaoId(),
            dados.dados(), Dinheiro.ler(r.valorFrete(), "valorFrete"))));
    }

    @GetMapping("/viagens/{id}")
    ViagemGestorDto detalhar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id) {
        return ViagemGestorDto.de(consulta.detalharParaGestor(ator, id));
    }

    @PatchMapping("/viagens/{id}")
    AcaoDto<ViagemGestorDto> editar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                                    @Valid @RequestBody EdicaoRequisicao r) {
        return AcaoDto.gestor(gestao.editar(ator, id, new GestaoDeViagens.Edicao(r.versao(),
            r.dados() == null ? null : r.dados().dados(), Dinheiro.lerOpcional(r.valorFrete(), "valorFrete"),
            r.motoristaId(), r.caminhaoId(), r.dataSaida(), r.dataChegada(), r.justificativa())));
    }

    @PostMapping("/viagens/{id}/cancelar")
    AcaoDto<ViagemGestorDto> cancelar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                                      @RequestBody MotivoRequisicao r) {
        return AcaoDto.gestor(gestao.cancelar(ator, id, r.motivo()));
    }

    /** D-011: o gestor inicia em nome do motorista, com justificativa. */
    @PostMapping("/viagens/{id}/iniciar")
    AcaoDto<ViagemGestorDto> iniciar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                                     @RequestBody TransicaoRequisicao r) {
        var t = transicao(r, "KM inicial");
        return AcaoDto.gestor(execucao.iniciar(ator, id, new ExecucaoDeViagens.Transicao(t.km(), t.data(),
            t.justificativa(), t.noAparelho())));
    }

    @PostMapping("/viagens/{id}/finalizar")
    AcaoDto<ViagemGestorDto> finalizar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                                       @RequestBody TransicaoRequisicao r) {
        return AcaoDto.gestor(execucao.finalizar(ator, id, transicao(r, "KM final")));
    }

    @PostMapping("/viagens/{id}/corrigir-km")
    AcaoDto<ViagemGestorDto> corrigirKm(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                                        @RequestBody CorrecaoKmRequisicao r) {
        return AcaoDto.gestor(gestao.corrigirKm(ator, id, r.kmInicial(), r.kmFinal(), r.justificativa()));
    }

    @GetMapping("/viagens/{id}/historico")
    List<HistoricoGestorDto> historico(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id) {
        consulta.detalharParaGestor(ator, id);
        return historico.listar(id, false).stream().map(HistoricoGestorDto::de).toList();
    }

    @GetMapping("/alertas-km")
    List<Quilometragem.Leitura> alertasKm(@AuthenticationPrincipal UsuarioAutenticado ator) {
        return quilometragem.alertasAbertos(ator);
    }

    @PostMapping("/registros-km/{id}/aceitar")
    Quilometragem.Leitura aceitar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                                  @RequestBody JustificativaRequisicao r) {
        return quilometragem.aceitar(ator, id, r.justificativa());
    }

    @GetMapping("/caminhoes/{id}/registros-km")
    List<Quilometragem.Leitura> registrosDoCaminhao(@AuthenticationPrincipal UsuarioAutenticado ator,
                                                    @PathVariable UUID id) {
        return quilometragem.doCaminhao(ator, id);
    }

    private static ExecucaoDeViagens.Transicao transicao(TransicaoRequisicao r, String campo) {
        if (r.data() == null) {
            throw ErroAplicacao.dadosInvalidos("DATA_OBRIGATORIA", "Informe a data.");
        }
        return new ExecucaoDeViagens.Transicao(ViagemDtos.km(r.km(), campo), r.data(), r.justificativa(),
            r.ocorridoEm(), r.observacao());
    }
}
