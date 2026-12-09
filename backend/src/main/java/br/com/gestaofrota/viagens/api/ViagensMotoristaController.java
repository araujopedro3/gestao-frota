package br.com.gestaofrota.viagens.api;

import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import br.com.gestaofrota.viagens.api.ViagemDtos.AcaoDto;
import br.com.gestaofrota.viagens.api.ViagemDtos.HistoricoMotoristaDto;
import br.com.gestaofrota.viagens.api.ViagemDtos.ViagemMotoristaDto;
import br.com.gestaofrota.viagens.aplicacao.ConsultaDeViagens;
import br.com.gestaofrota.viagens.aplicacao.ExecucaoDeViagens;
import br.com.gestaofrota.viagens.aplicacao.HistoricoDeViagens;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Viagens do motorista (docs/API.md §4). Tudo filtrado pelo motorista logado; viagem de outro responde 404.
 * As respostas usam só o {@link ViagemMotoristaDto}: nenhum campo financeiro existe nele.
 */
@RestController
@RequestMapping("/api/motorista")
class ViagensMotoristaController {

    record InicioRequisicao(Integer kmInicial, LocalDate dataSaida, Instant ocorridoEm) {
    }

    record FimRequisicao(Integer kmFinal, LocalDate dataChegada, Instant ocorridoEm, String observacao) {
    }

    private final ConsultaDeViagens consulta;
    private final ExecucaoDeViagens execucao;
    private final HistoricoDeViagens historico;

    ViagensMotoristaController(ConsultaDeViagens consulta, ExecucaoDeViagens execucao, HistoricoDeViagens historico) {
        this.consulta = consulta;
        this.execucao = execucao;
        this.historico = historico;
    }

    @GetMapping("/viagens")
    List<ViagemMotoristaDto> listar(@AuthenticationPrincipal UsuarioAutenticado ator,
                                    @RequestParam(defaultValue = "ATUAIS") ConsultaDeViagens.SituacaoMotorista situacao,
                                    @RequestParam(defaultValue = "0") int pagina,
                                    @RequestParam(defaultValue = "50") int tamanho) {
        return consulta.listarParaMotorista(ator, situacao, pagina, tamanho).stream().map(ViagemMotoristaDto::de)
            .toList();
    }

    @GetMapping("/viagens/{id}")
    ViagemMotoristaDto detalhar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id) {
        return ViagemMotoristaDto.de(consulta.detalharParaMotorista(ator, id));
    }

    @PostMapping("/viagens/{id}/iniciar")
    AcaoDto<ViagemMotoristaDto> iniciar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                                        @RequestBody InicioRequisicao r) {
        exigirData(r.dataSaida(), "a data de saída");
        return AcaoDto.motorista(execucao.iniciar(ator, id, new ExecucaoDeViagens.Transicao(
            ViagemDtos.km(r.kmInicial(), "KM inicial"), r.dataSaida(), null, r.ocorridoEm())));
    }

    @PostMapping("/viagens/{id}/finalizar")
    AcaoDto<ViagemMotoristaDto> finalizar(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                                          @RequestBody FimRequisicao r) {
        exigirData(r.dataChegada(), "a data de chegada");
        return AcaoDto.motorista(execucao.finalizar(ator, id, new ExecucaoDeViagens.Transicao(
            ViagemDtos.km(r.kmFinal(), "KM final"), r.dataChegada(), null, r.ocorridoEm(), r.observacao())));
    }

    @GetMapping("/viagens/{id}/historico")
    List<HistoricoMotoristaDto> historico(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id) {
        consulta.detalharParaMotorista(ator, id); // 404 se não for dele
        return historico.listar(id, true).stream().map(HistoricoMotoristaDto::de).toList();
    }

    private static void exigirData(LocalDate data, String oQue) {
        if (data == null) {
            throw ErroAplicacao.dadosInvalidos("DATA_OBRIGATORIA", "Informe " + oQue + ".");
        }
    }
}
