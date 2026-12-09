package br.com.gestaofrota.anexos.aplicacao;

import br.com.gestaofrota.auditoria.aplicacao.Auditoria;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.financeiro.aplicacao.Despesas;
import br.com.gestaofrota.financeiro.aplicacao.Recebimentos;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Anexos de comprovantes (etapa 10.8, D-057).
 *
 * <p>Quem vê e quem anexa segue as listas do financeiro: o motorista vê os anexos das despesas das viagens dele e anexa
 * só nas despesas que ele lançou; o gestor vê e anexa em tudo. Anexo de recebimento nunca chega ao motorista (nem na
 * lista, nem pelo ID: 404).
 *
 * <p>O arquivo vai primeiro para o Drive e só depois a linha é gravada: o Drive não participa da transação do banco.
 * Se a gravação falhar depois do envio, sobra um arquivo sem uso na pasta (inofensivo, anotado no log).
 */
@Service
public class Anexos {

    private static final Logger LOG = LoggerFactory.getLogger(Anexos.class);
    public static final int MAXIMO_POR_LANCAMENTO = 10;
    public static final int TAMANHO_MAXIMO = 5 * 1024 * 1024;
    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        .withZone(ZoneId.of("America/Sao_Paulo"));

    public enum Alvo { DESPESA, RECEBIMENTO }

    public record AnexoResumo(UUID id, Alvo alvo, UUID alvoId, String tipo, int tamanhoBytes, String nomeOriginal,
                              Instant enviadoEm, boolean enviadoPorVoce) {
    }

    public record ListaDeAnexos(boolean ativo, List<AnexoResumo> anexos) {
    }

    public record Arquivo(String tipo, String nome, byte[] conteudo) {
    }

    private record Linha(UUID id, UUID viagemId, Alvo alvo, UUID alvoId, String tipo, int tamanho, String sha256,
                         String nome, String driveId, UUID enviadoPor, Instant enviadoEm, boolean removido) {

        AnexoResumo resumo(UsuarioAutenticado ator) {
            return new AnexoResumo(id, alvo, alvoId, tipo, tamanho, nome, enviadoEm, ator.usuarioId().equals(enviadoPor));
        }
    }

    private final JdbcClient jdbc;
    private final Despesas despesas;
    private final Recebimentos recebimentos;
    private final ArmazenamentoDeArquivos armazenamento;
    private final Auditoria auditoria;
    private final TransactionTemplate transacao;
    private final Clock relogio;

    Anexos(JdbcClient jdbc, Despesas despesas, Recebimentos recebimentos, ArmazenamentoDeArquivos armazenamento,
           Auditoria auditoria, TransactionTemplate transacao, Clock relogio) {
        this.jdbc = jdbc;
        this.despesas = despesas;
        this.recebimentos = recebimentos;
        this.armazenamento = armazenamento;
        this.auditoria = auditoria;
        this.transacao = transacao;
        this.relogio = relogio;
    }

    /** Os anexos visíveis de uma viagem; {@code ativo: false} quando o Drive não foi configurado. */
    public ListaDeAnexos listarDaViagem(UsuarioAutenticado ator, UUID viagemId) {
        if (ator.ehMotorista()) {
            despesas.listar(ator, viagemId); // a mesma conferência da lista de despesas: viagem de outro → 404
        }
        List<AnexoResumo> anexos = jdbc.sql("SELECT * FROM anexos WHERE viagem_id = :v AND removido_em IS NULL"
                + (ator.ehMotorista() ? " AND despesa_id IS NOT NULL" : "") + " ORDER BY enviado_em, id")
            .param("v", viagemId).query(Anexos::linha).list().stream().map(l -> l.resumo(ator)).toList();
        return new ListaDeAnexos(armazenamento.ativo(), anexos);
    }

    public AnexoResumo enviar(UsuarioAutenticado ator, UUID id, Alvo alvo, UUID alvoId, String nomeOriginal,
                              byte[] conteudo) {
        if (!armazenamento.ativo()) {
            throw ErroAplicacao.regra("ANEXOS_DESLIGADOS", "Os anexos ainda não foram configurados no servidor.");
        }
        if (id == null || alvo == null || alvoId == null) {
            throw ErroAplicacao.dadosInvalidos("DADOS_INVALIDOS", "Informe o anexo, o lançamento e o arquivo.");
        }
        Despesas.AlvoDeAnexo destino = destino(ator, alvo, alvoId);
        if (!destino.podeAnexar()) {
            throw ErroAplicacao.regra("ANEXO_NAO_PERMITIDO",
                "Este lançamento não aceita anexos: foi cancelado ou foi lançado por outra pessoa.");
        }
        if (conteudo == null || conteudo.length == 0 || conteudo.length > TAMANHO_MAXIMO) {
            throw ErroAplicacao.dadosInvalidos("ARQUIVO_GRANDE", "O arquivo precisa ter até 5 MB.");
        }
        String tipo = TipoDeArquivo.detectar(conteudo);
        if (tipo == null) {
            throw ErroAplicacao.dadosInvalidos("TIPO_NAO_ACEITO", "Envie uma foto (JPEG, PNG ou WebP) ou um PDF.");
        }
        String sha = sha256(conteudo);
        Optional<AnexoResumo> repetido = repeticao(ator, id, alvoId, sha);
        if (repetido.isPresent()) {
            return repetido.get();
        }
        long ativos = jdbc.sql("SELECT count(*) FROM anexos WHERE " + coluna(alvo) + " = :a AND removido_em IS NULL")
            .param("a", alvoId).query(Long.class).single();
        if (ativos >= MAXIMO_POR_LANCAMENTO) {
            throw ErroAplicacao.regra("LIMITE_DE_ANEXOS", "Este lançamento já tem " + MAXIMO_POR_LANCAMENTO
                + " anexos. Remova um para enviar outro.");
        }
        String nome = limparNome(nomeOriginal, tipo);
        Instant agora = relogio.instant();
        String driveId;
        try {
            driveId = armazenamento.guardar(DIA.format(agora) + " " + alvo.name().toLowerCase() + " " + id + "."
                    + TipoDeArquivo.extensao(tipo), tipo, conteudo,
                Map.of("anexoId", id.toString(), "viagemId", destino.viagemId().toString(), "alvo", alvo.name(),
                    "alvoId", alvoId.toString()));
        } catch (IOException | RuntimeException e) {
            LOG.warn("Anexo {} não foi guardado no Drive: {}", id, e.getMessage());
            throw ErroAplicacao.indisponivel("ARMAZENAMENTO_INDISPONIVEL",
                "Não foi possível guardar o arquivo agora. Tente de novo em alguns minutos.");
        }
        Linha nova = new Linha(id, destino.viagemId(), alvo, alvoId, tipo, conteudo.length, sha, nome, driveId,
            ator.usuarioId(), agora, false);
        Boolean gravou = transacao.execute(s -> {
            int n = jdbc.sql("""
                    INSERT INTO anexos (id, viagem_id, despesa_id, recebimento_id, tipo, tamanho_bytes, sha256,
                                        nome_original, drive_arquivo_id, enviado_por, enviado_em)
                    VALUES (:id, :viagem, :despesa, :recebimento, :tipo, :tamanho, :sha, :nome, :drive, :por, :em)
                    ON CONFLICT (id) DO NOTHING
                    """)
                .param("id", id).param("viagem", destino.viagemId())
                .param("despesa", alvo == Alvo.DESPESA ? alvoId : null)
                .param("recebimento", alvo == Alvo.RECEBIMENTO ? alvoId : null)
                .param("tipo", tipo).param("tamanho", conteudo.length).param("sha", sha).param("nome", nome)
                .param("drive", driveId).param("por", ator.usuarioId())
                .param("em", java.sql.Timestamp.from(agora)).update();
            if (n == 1) {
                Map<String, Object> depois = new LinkedHashMap<>();
                depois.put("alvo", alvo.name());
                depois.put("alvoId", alvoId);
                depois.put("viagemId", destino.viagemId());
                depois.put("tipo", tipo);
                depois.put("tamanhoBytes", conteudo.length);
                depois.put("nomeOriginal", nome);
                depois.put("sha256", sha);
                auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "ANEXO", id, "ENVIO")
                    .comAntesEDepois(null, depois));
            }
            return n == 1;
        });
        if (!Boolean.TRUE.equals(gravou)) {
            // Dois envios do mesmo anexo ao mesmo tempo: o outro gravou primeiro.
            LOG.info("Anexo {}: envio repetido; o arquivo {} ficou sem uso no Drive.", id, driveId);
            return repeticao(ator, id, alvoId, sha).orElseThrow();
        }
        return nova.resumo(ator);
    }

    public Arquivo ler(UsuarioAutenticado ator, UUID id) {
        Linha l = visivel(ator, id);
        try {
            return new Arquivo(l.tipo(), l.nome(), armazenamento.ler(l.driveId()));
        } catch (IOException | RuntimeException e) {
            LOG.warn("Anexo {} não foi lido do Drive: {}", id, e.getMessage());
            throw ErroAplicacao.indisponivel("ARMAZENAMENTO_INDISPONIVEL",
                "Não foi possível abrir o arquivo agora. Tente de novo em alguns minutos.");
        }
    }

    /** Sem exclusão física: o anexo some das listas, com motivo e auditoria; o arquivo continua no Drive. */
    public void remover(UsuarioAutenticado ator, UUID id, String motivo) {
        String texto = motivo == null ? "" : motivo.trim();
        if (texto.length() < 5 || texto.length() > 500) {
            throw ErroAplicacao.dadosInvalidos("MOTIVO_OBRIGATORIO", "Explique o motivo (de 5 a 500 caracteres).");
        }
        Linha l = visivel(ator, id);
        if (ator.ehMotorista() && !ator.usuarioId().equals(l.enviadoPor())) {
            throw new ErroAplicacao(ErroAplicacao.Categoria.PERMISSAO_NEGADA, "SEM_PERMISSAO",
                "Só quem enviou o anexo ou o gestor pode removê-lo.");
        }
        transacao.executeWithoutResult(s -> {
            int n = jdbc.sql("""
                    UPDATE anexos SET removido_em = :em, removido_por = :por, motivo_remocao = :motivo
                    WHERE id = :id AND removido_em IS NULL
                    """)
                .param("em", java.sql.Timestamp.from(relogio.instant())).param("por", ator.usuarioId())
                .param("motivo", texto).param("id", id).update();
            if (n == 1) {
                auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "ANEXO", id,
                    "REMOCAO").comJustificativa(texto));
            }
        });
    }

    /** O anexo, se quem pede pode vê-lo; senão 404 (inclusive anexo de recebimento pedido pelo motorista). */
    private Linha visivel(UsuarioAutenticado ator, UUID id) {
        Linha l = jdbc.sql("SELECT * FROM anexos WHERE id = :id").param("id", id).query(Anexos::linha).optional()
            .filter(x -> !x.removido())
            .filter(x -> !(ator.ehMotorista() && x.alvo() == Alvo.RECEBIMENTO))
            .orElseThrow(() -> ErroAplicacao.naoEncontrado("Anexo não encontrado."));
        destino(ator, l.alvo(), l.alvoId());
        return l;
    }

    private Despesas.AlvoDeAnexo destino(UsuarioAutenticado ator, Alvo alvo, UUID alvoId) {
        if (alvo == Alvo.RECEBIMENTO && ator.ehMotorista()) {
            throw ErroAplicacao.naoEncontrado("Recebimento não encontrado.");
        }
        return alvo == Alvo.DESPESA ? despesas.paraAnexo(ator, alvoId) : recebimentos.paraAnexo(ator, alvoId);
    }

    /** Reenvio do mesmo anexo (mesmo ID, mesmo lançamento, mesmo conteúdo) devolve o que já existe. */
    private Optional<AnexoResumo> repeticao(UsuarioAutenticado ator, UUID id, UUID alvoId, String sha) {
        Optional<Linha> existente = jdbc.sql("SELECT * FROM anexos WHERE id = :id").param("id", id)
            .query(Anexos::linha).optional();
        if (existente.isEmpty()) {
            return Optional.empty();
        }
        Linha l = existente.get();
        if (!l.alvoId().equals(alvoId) || !l.sha256().equals(sha)) {
            throw ErroAplicacao.conflito("ID_JA_USADO", "Já existe outro anexo com este identificador.");
        }
        return Optional.of(l.resumo(ator));
    }

    private static String coluna(Alvo alvo) {
        return alvo == Alvo.DESPESA ? "despesa_id" : "recebimento_id";
    }

    /** Só o nome (sem pasta), sem caracteres de controle, até 200 caracteres; vazio vira "anexo.ext". */
    static String limparNome(String original, String tipo) {
        String nome = original == null ? "" : original;
        nome = nome.substring(Math.max(nome.lastIndexOf('/'), nome.lastIndexOf('\\')) + 1);
        nome = nome.replaceAll("[\\p{Cntrl}\"]", "").strip();
        if (nome.isEmpty()) {
            nome = "anexo." + TipoDeArquivo.extensao(tipo);
        }
        return nome.length() > 200 ? nome.substring(nome.length() - 200) : nome;
    }

    private static String sha256(byte[] conteudo) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(conteudo));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Linha linha(ResultSet rs, int n) throws SQLException {
        UUID despesa = rs.getObject("despesa_id", UUID.class);
        return new Linha(rs.getObject("id", UUID.class), rs.getObject("viagem_id", UUID.class),
            despesa != null ? Alvo.DESPESA : Alvo.RECEBIMENTO,
            despesa != null ? despesa : rs.getObject("recebimento_id", UUID.class), rs.getString("tipo"),
            rs.getInt("tamanho_bytes"), rs.getString("sha256"), rs.getString("nome_original"),
            rs.getString("drive_arquivo_id"), rs.getObject("enviado_por", UUID.class),
            rs.getTimestamp("enviado_em").toInstant(), rs.getTimestamp("removido_em") != null);
    }
}
