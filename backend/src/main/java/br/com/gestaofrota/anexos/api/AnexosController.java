package br.com.gestaofrota.anexos.api;

import br.com.gestaofrota.anexos.aplicacao.Anexos;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import java.io.IOException;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Anexos de comprovantes (etapa 10.8, D-057). Gestor e motorista; as regras de quem vê estão em {@link Anexos}. */
@RestController
class AnexosController {

    private final Anexos anexos;

    AnexosController(Anexos anexos) {
        this.anexos = anexos;
    }

    record Remocao(String motivo) {
    }

    @GetMapping("/api/anexos")
    Anexos.ListaDeAnexos listar(@AuthenticationPrincipal UsuarioAutenticado ator, @RequestParam UUID viagemId) {
        return anexos.listarDaViagem(ator, viagemId);
    }

    @PostMapping(path = "/api/anexos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    Anexos.AnexoResumo enviar(@AuthenticationPrincipal UsuarioAutenticado ator, @RequestParam UUID id,
                              @RequestParam Anexos.Alvo alvo, @RequestParam UUID alvoId,
                              @RequestPart("arquivo") MultipartFile arquivo) throws IOException {
        if (arquivo.getSize() > Anexos.TAMANHO_MAXIMO) {
            throw ErroAplicacao.dadosInvalidos("ARQUIVO_GRANDE", "O arquivo precisa ter até 5 MB.");
        }
        return anexos.enviar(ator, id, alvo, alvoId, arquivo.getOriginalFilename(), arquivo.getBytes());
    }

    /**
     * O arquivo, só para quem pode ver o lançamento. {@code nosniff} e {@code sandbox}: um PDF aberto no navegador não
     * roda script com a origem do sistema. Sem cache compartilhado.
     */
    @GetMapping("/api/anexos/{id}/arquivo")
    ResponseEntity<byte[]> arquivo(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id) {
        Anexos.Arquivo a = anexos.ler(ator, id);
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(a.tipo()))
            .header("Content-Disposition", ContentDisposition.inline()
                .filename(a.nome(), java.nio.charset.StandardCharsets.UTF_8).build().toString())
            .header("Cache-Control", "private, no-store")
            .header("X-Content-Type-Options", "nosniff")
            .header("Content-Security-Policy", "sandbox; default-src 'none'; img-src 'self'; style-src 'unsafe-inline'")
            .body(a.conteudo());
    }

    @PostMapping("/api/anexos/{id}/remover")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remover(@AuthenticationPrincipal UsuarioAutenticado ator, @PathVariable UUID id,
                 @RequestBody Remocao corpo) {
        anexos.remover(ator, id, corpo.motivo());
    }
}
