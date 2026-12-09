package br.com.gestaofrota.backup.api;

import br.com.gestaofrota.backup.aplicacao.EspacoNoBanco;
import br.com.gestaofrota.backup.aplicacao.EstadoDoBackup;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Situação do backup, só para o gestor (o acesso a {@code /api/gestor/**} exige o papel GESTOR). A mensagem de erro
 * técnica não sai daqui: o gestor vê a etapa que falhou; o detalhe fica no log do GitHub Actions.
 */
@RestController
class BackupController {

    private final EstadoDoBackup estado;
    private final EspacoNoBanco espaco;

    BackupController(EstadoDoBackup estado, EspacoNoBanco espaco) {
        this.estado = estado;
        this.espaco = espaco;
    }

    @GetMapping("/api/gestor/backup")
    EstadoDoBackup.Estado consultar() {
        return estado.consultar();
    }

    /** Fase 9: quanto do limite do banco já foi usado. Também só para o gestor. */
    @GetMapping("/api/gestor/espaco")
    EspacoNoBanco.Espaco espaco() {
        return espaco.consultar();
    }
}
