package br.com.gestaofrota.backup.api;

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

    BackupController(EstadoDoBackup estado) {
        this.estado = estado;
    }

    @GetMapping("/api/gestor/backup")
    EstadoDoBackup.Estado consultar() {
        return estado.consultar();
    }
}
