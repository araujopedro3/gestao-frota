package br.com.gestaofrota.backup.ferramenta;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.Map;

/**
 * Grava o resultado de cada execução na tabela {@code backups} do banco de produção, de onde o sistema tira a faixa
 * de aviso do gestor. O papel {@code backup_frota} só pode INSERIR nessa tabela (não altera nem apaga nada).
 * O horário oficial é o do banco ({@code registrado_em DEFAULT now()}).
 *
 * <p>Se a gravação falhar (ex.: Neon suspenso), o resultado do backup NÃO muda: a falha vai para o log, e a faixa
 * do gestor acaba aparecendo por atraso (36 h sem sucesso).
 */
class EstadoNoBanco {

    enum Tipo { BACKUP, TESTE_RESTAURACAO }

    private final ConfigBackup cfg;
    private final Registro registro;

    EstadoNoBanco(ConfigBackup cfg, Registro registro) {
        this.cfg = cfg;
        this.registro = registro;
    }

    void gravar(Tipo tipo, boolean sucesso, Instant iniciadoEm, String arquivo, Long bytes, String etapa,
                String mensagem) {
        if (!cfg.registrarEstado()) {
            return;
        }
        try (Connection c = cfg.origem().exigir().abrir(); PreparedStatement ps = c.prepareStatement("""
            INSERT INTO backups (tipo, sucesso, iniciado_em, arquivo, bytes, etapa, mensagem)
            VALUES (?, ?, ?, ?, ?, ?, ?)""")) {
            ps.setString(1, tipo.name());
            ps.setBoolean(2, sucesso);
            ps.setTimestamp(3, Timestamp.from(iniciadoEm));
            ps.setString(4, arquivo);
            if (bytes == null) {
                ps.setNull(5, Types.BIGINT);
            } else {
                ps.setLong(5, bytes);
            }
            ps.setString(6, etapa);
            ps.setString(7, mensagem == null ? null : mensagem.substring(0, Math.min(500, mensagem.length())));
            ps.executeUpdate();
            registro.evento("estado-gravado", true, Map.of("tipo", tipo.name(), "sucesso", sucesso));
        } catch (SQLException | BackupException e) {
            registro.evento("estado-gravado", false, Map.of("erro", e.getMessage()));
        }
    }
}
