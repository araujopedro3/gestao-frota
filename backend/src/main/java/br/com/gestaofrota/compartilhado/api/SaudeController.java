package br.com.gestaofrota.compartilhado.api;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Verificação de vida: usada pelo health check do Render e pelo PWA para saber se o servidor responde.
 * Não toca no banco, para que o Neon possa dormir.
 */
@RestController
class SaudeController {

    @GetMapping("/api/saude")
    Map<String, String> saude() {
        return Map.of("status", "UP");
    }
}
