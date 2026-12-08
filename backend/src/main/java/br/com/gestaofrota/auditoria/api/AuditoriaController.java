package br.com.gestaofrota.auditoria.api;

import br.com.gestaofrota.auditoria.aplicacao.ConsultaAuditoria;
import br.com.gestaofrota.auditoria.aplicacao.ConsultaAuditoria.ItemAuditoria;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Consulta da auditoria pelo gestor (online, D-008). O acesso a {@code /api/gestor/**} exige o papel GESTOR
 * (configuração de segurança).
 */
@RestController
@RequestMapping("/api/gestor/auditoria")
class AuditoriaController {

    private final ConsultaAuditoria consulta;

    AuditoriaController(ConsultaAuditoria consulta) {
        this.consulta = consulta;
    }

    @GetMapping
    List<ItemAuditoria> consultar(
        @RequestParam(required = false) String entidade,
        @RequestParam(required = false) UUID entidadeId,
        @RequestParam(required = false) UUID usuarioId,
        @RequestParam(required = false) LocalDate de,
        @RequestParam(required = false) LocalDate ate,
        @RequestParam(defaultValue = "0") int pagina,
        @RequestParam(defaultValue = "50") int tamanho) {
        return consulta.consultar(entidade, entidadeId, usuarioId, de, ate, pagina, tamanho);
    }
}
