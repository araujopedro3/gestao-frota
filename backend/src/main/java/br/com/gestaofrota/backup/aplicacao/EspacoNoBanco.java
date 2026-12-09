package br.com.gestaofrota.backup.aplicacao;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Espaço usado no banco (Fase 9; LIMITACOES.md: no plano gratuito do Neon, passado o limite, novas gravações falham).
 * O gestor vê uma faixa a partir de 70%: tempo para arquivar ou mudar de plano antes de o motorista ficar sem envio.
 *
 * <p>{@code pg_database_size} mede o banco inteiro (dados, índices, tabelas internas). O Neon cobra o "tamanho
 * lógico", que é parecido mas não idêntico: por isso o aviso começa com folga. O limite é configurável
 * ({@code BANCO_LIMITE_MB}) para quando o plano mudar.
 */
@Service
public class EspacoNoBanco {

    public enum Situacao { OK, ATENCAO, CRITICO }

    public record Espaco(Situacao situacao, long usadoBytes, long limiteBytes, int percentual) {
    }

    private final JdbcClient jdbc;
    private final long limiteBytes;

    EspacoNoBanco(JdbcClient jdbc, @Value("${app.banco.limite-mb:1024}") long limiteMb) {
        this.jdbc = jdbc;
        this.limiteBytes = limiteMb * 1024 * 1024;
    }

    @Transactional(readOnly = true)
    public Espaco consultar() {
        long usado = jdbc.sql("SELECT pg_database_size(current_database())").query(Long.class).single();
        return calcular(usado, limiteBytes);
    }

    /** Regra pura (testada sem banco): 70% → ATENCAO, 90% → CRITICO. */
    public static Espaco calcular(long usado, long limite) {
        int percentual = (int) Math.min(100, usado * 100 / limite);
        Situacao s = percentual >= 90 ? Situacao.CRITICO : percentual >= 70 ? Situacao.ATENCAO : Situacao.OK;
        return new Espaco(s, usado, limite, percentual);
    }
}
