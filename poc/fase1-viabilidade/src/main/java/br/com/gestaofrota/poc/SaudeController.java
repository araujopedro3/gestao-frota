package br.com.gestaofrota.poc;

import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SaudeController {

    private final DataSource dataSource;
    private final RegistroRepository registros;
    private final byte[] token;

    SaudeController(DataSource dataSource, RegistroRepository registros, @Value("${POC_TOKEN:}") String token) {
        this.dataSource = dataSource;
        this.registros = registros;
        this.token = token.getBytes(StandardCharsets.UTF_8);
    }

    /** Liveness: não toca no banco. Mede apenas se a aplicação está de pé. */
    @GetMapping("/health")
    Map<String, Object> health() {
        var r = new LinkedHashMap<String, Object>();
        r.put("status", "UP");
        r.put("inicializacaoMs", PocApplication.inicializacaoMs);
        r.put("prontaEm", String.valueOf(PocApplication.prontaEm));
        r.put("uptimeMs", ManagementFactory.getRuntimeMXBean().getUptime());
        r.put("agora", Instant.now().toString());
        return r;
    }

    /**
     * Verifica o banco: tempo para obter a conexão (inclui o Neon acordando) e tempo do SELECT 1.
     * Com o banco fora do ar, responde 503 em até connection-timeout, sem derrubar a aplicação.
     */
    @GetMapping("/health/db")
    ResponseEntity<Map<String, Object>> db() {
        var r = new LinkedHashMap<String, Object>();
        long t0 = System.nanoTime();
        try (Connection c = dataSource.getConnection()) {
            long t1 = System.nanoTime();
            try (var st = c.createStatement(); var rs = st.executeQuery("SELECT 1, version()")) {
                rs.next();
                long t2 = System.nanoTime();
                r.put("status", "UP");
                r.put("conexaoMs", (t1 - t0) / 1_000_000);
                r.put("consultaMs", (t2 - t1) / 1_000_000);
                r.put("totalMs", (t2 - t0) / 1_000_000);
                r.put("versao", rs.getString(2));
                return ResponseEntity.ok(r);
            }
        } catch (Exception e) {
            r.put("status", "DOWN");
            r.put("totalMs", (System.nanoTime() - t0) / 1_000_000);
            r.put("erro", e.getClass().getSimpleName());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(r);
        }
    }

    @GetMapping("/poc/memoria")
    Map<String, Object> memoria() {
        return Memoria.resumo();
    }

    /**
     * Exercita JPA/Hibernate e transação: grava um registro com valor monetário (BigDecimal/NUMERIC) e conta.
     * Protegido por token (POC_TOKEN): sem token configurado, o endpoint fica desligado.
     */
    @PostMapping("/poc/registros")
    ResponseEntity<Map<String, Object>> gravar(@RequestHeader(value = "X-Poc-Token", required = false) String informado) {
        if (token.length == 0 || informado == null || !MessageDigest.isEqual(token, informado.getBytes(StandardCharsets.UTF_8))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        long t0 = System.nanoTime();
        try {
            registros.save(new Registro(UUID.randomUUID(), new BigDecimal("1234.56")));
            long total = registros.count();
            var r = new LinkedHashMap<String, Object>();
            r.put("registros", total);
            r.put("totalMs", (System.nanoTime() - t0) / 1_000_000);
            return ResponseEntity.ok(r);
        } catch (Exception e) {
            var r = new LinkedHashMap<String, Object>();
            r.put("status", "DOWN");
            r.put("erro", e.getClass().getSimpleName());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(r);
        }
    }
}
