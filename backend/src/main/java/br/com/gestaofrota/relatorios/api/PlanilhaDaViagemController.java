package br.com.gestaofrota.relatorios.api;

import br.com.gestaofrota.relatorios.aplicacao.FichaDaViagem;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Planilha de uma viagem (etapa 10.6). Só o gestor: a rota está sob /api/gestor (SegurancaConfig). */
@RestController
class PlanilhaDaViagemController {

    private final FichaDaViagem fichas;

    PlanilhaDaViagemController(FichaDaViagem fichas) {
        this.fichas = fichas;
    }

    @GetMapping("/api/gestor/viagens/{id}/planilha")
    ResponseEntity<byte[]> planilha(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id)
        throws IOException {
        FichaDaViagem.Ficha f = fichas.montar(ator, id);
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        PlanilhaDaViagem.escrever(f, saida);
        String data = f.viagem().dataSaida() != null ? "_" + f.viagem().dataSaida() : "";
        String nome = "viagem_" + f.viagem().placa() + data + ".xlsx";
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(nome).build().toString())
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(saida.toByteArray());
    }
}
