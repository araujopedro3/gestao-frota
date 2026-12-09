package br.com.gestaofrota.backup.ferramenta;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Registro estruturado: uma linha JSON por etapa na saída padrão (que vira o log do GitHub Actions) e, se
 * configurado, também num arquivo por mês. Nunca recebe senhas, tokens nem a chave.
 */
class Registro {

    private final Path pasta;
    private final Clock relogio;
    private final JsonMapper json = JsonMapper.builder().build();
    final String execucao = UUID.randomUUID().toString().substring(0, 8);

    Registro(ConfigBackup cfg, Clock relogio) {
        this.pasta = cfg.registros();
        this.relogio = relogio;
    }

    String agora() {
        return OffsetDateTime.now(relogio).withNano(0).toString();
    }

    synchronized void evento(String etapa, boolean ok, Map<String, ?> detalhes) {
        ObjectNode n = json.createObjectNode();
        n.put("dataHora", agora()).put("execucao", execucao).put("etapa", etapa).put("resultado", ok ? "OK" : "FALHA");
        detalhes.forEach(n::putPOJO);
        String linha = json.writeValueAsString(n);
        System.out.println(linha);
        if (pasta == null) {
            return;
        }
        try {
            Files.createDirectories(pasta);
            Files.writeString(pasta.resolve("backup-" + agora().substring(0, 7) + ".jsonl"), linha + "\n",
                StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            System.err.println("Aviso: não foi possível gravar o registro de backup: " + e.getMessage());
        }
    }
}
