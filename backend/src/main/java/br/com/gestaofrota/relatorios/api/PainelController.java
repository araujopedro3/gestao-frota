package br.com.gestaofrota.relatorios.api;

import br.com.gestaofrota.compartilhado.dominio.Dinheiro;
import br.com.gestaofrota.relatorios.aplicacao.PainelDoGestor;
import br.com.gestaofrota.relatorios.aplicacao.PainelDoGestor.Filtro;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Painel do gestor (API.md §5.6). Só leitura, só gestor (o caso de uso confere o papel: motorista recebe 403).
 * Dinheiro em texto decimal ("12500.00"), como no resto da API; indicador sem base para calcular vem nulo.
 */
@RestController
class PainelController {

    private final PainelDoGestor painel;

    PainelController(PainelDoGestor painel) {
        this.painel = painel;
    }

    record ResultadoDto(int viagens, String frete, String despesas, String lucro, String margemPercentual, long km,
                        String fretePorKm, String custoPorKm, String consumoKmPorLitro) {
        static ResultadoDto de(PainelDoGestor.Resultado r) {
            return new ResultadoDto(r.viagens(), t(r.frete()), t(r.despesas()), t(r.lucro()), t(r.margemPercentual()),
                r.km(), t(r.fretePorKm()), t(r.custoPorKm()), r.consumoKmPorLitro() == null ? null
                    : r.consumoKmPorLitro().toPlainString());
        }
    }

    record CaixaDto(String recebimentos, String despesasPagas, String saldo) {
    }

    record EmAbertoDto(int viagens, String frete) {
    }

    record MesDto(String mes, String frete, String despesas, String lucro) {
    }

    record CategoriaDto(String categoria, String total) {
    }

    record GrupoDto(UUID id, String nome, String detalhe, ResultadoDto resultado) {
    }

    record ViagemDto(UUID id, LocalDate dataChegada, String origem, String destino, String placa, String motorista,
                     String frete, String despesas, String lucro, String recebido, Integer km) {
    }

    record PainelDto(LocalDate de, LocalDate ate, ResultadoDto resultado, CaixaDto caixa, String aReceberGeral,
                     EmAbertoDto emAndamento, EmAbertoDto planejadas, List<MesDto> mensal,
                     List<CategoriaDto> porCategoria, List<GrupoDto> porCaminhao, List<GrupoDto> porMotorista,
                     List<ViagemDto> viagens) {

        static PainelDto de(PainelDoGestor.Painel p) {
            return new PainelDto(p.filtro().de(), p.filtro().ate(), ResultadoDto.de(p.resultado()),
                new CaixaDto(t(p.caixa().recebimentos()), t(p.caixa().despesasPagas()), t(p.caixa().saldo())),
                t(p.aReceberGeral()), new EmAbertoDto(p.emAndamento().viagens(), t(p.emAndamento().frete())),
                new EmAbertoDto(p.planejadas().viagens(), t(p.planejadas().frete())),
                p.mensal().stream().map(m -> new MesDto(m.mes().toString(), t(m.frete()), t(m.despesas()),
                    t(m.lucro()))).toList(),
                p.porCategoria().stream().map(c -> new CategoriaDto(c.categoria(), t(c.total()))).toList(),
                grupos(p.porCaminhao()), grupos(p.porMotorista()),
                p.viagens().stream().map(v -> new ViagemDto(v.id(), v.dataChegada(), v.origem(), v.destino(),
                    v.placa(), v.motorista(), t(v.frete()), t(v.despesas()), t(v.lucro()), t(v.recebido()), v.km()))
                    .toList());
        }

        private static List<GrupoDto> grupos(List<PainelDoGestor.Grupo> l) {
            return l.stream().map(g -> new GrupoDto(g.id(), g.nome(), g.detalhe(), ResultadoDto.de(g.resultado())))
                .toList();
        }
    }

    @GetMapping("/api/gestor/painel")
    PainelDto painel(@AuthenticationPrincipal UsuarioAutenticado ator, @RequestParam(required = false)
                     @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate de,
                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate ate,
                     @RequestParam(required = false) UUID caminhaoId, @RequestParam(required = false) UUID motoristaId) {
        return PainelDto.de(painel.montar(ator, new Filtro(de, ate, caminhaoId, motoristaId)));
    }

    /** O mesmo painel, em planilha Excel (.xlsx), com os filtros aplicados. */
    @GetMapping("/api/gestor/painel/planilha")
    ResponseEntity<byte[]> planilha(@AuthenticationPrincipal UsuarioAutenticado ator, @RequestParam(required = false)
                                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate de,
                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                    LocalDate ate, @RequestParam(required = false) UUID caminhaoId,
                                    @RequestParam(required = false) UUID motoristaId) throws IOException {
        PainelDoGestor.Painel p = painel.montar(ator, new Filtro(de, ate, caminhaoId, motoristaId));
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        PlanilhaDoPainel.escrever(p, saida);
        String nome = "painel_" + p.filtro().de() + "_a_" + p.filtro().ate() + ".xlsx";
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(nome).build().toString())
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(saida.toByteArray());
    }

    private static String t(BigDecimal v) {
        return v == null ? null : Dinheiro.texto(v);
    }
}
