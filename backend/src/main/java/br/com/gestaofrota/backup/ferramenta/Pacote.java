package br.com.gestaofrota.backup.ferramenta;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** Pacote do backup (ZIP): banco.dump (formato custom do pg_dump) + manifesto.json com hashes e a impressão. */
final class Pacote {

    /** Reservado para a Fase 10 (anexos no Drive A, copiados cifrados para Arquivos/ do Drive B). */
    record ArquivoInfo(String nome, long bytes, String sha256) {
    }

    record Manifesto(int formato, String sistema, String criadoEm, String fuso, String chave, String versaoServidor,
                     String versaoPgDump, long bytesBanco, String sha256Banco, Impressao impressao,
                     List<String> tabelasSemDados, List<ArquivoInfo> arquivos) {
    }

    static final int FORMATO = 1;
    static final String BANCO = "banco.dump";
    static final String MANIFESTO = "manifesto.json";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private Pacote() {
    }

    static String sha256(Path arquivo) {
        return hash(arquivo, "SHA-256");
    }

    static String md5(Path arquivo) {
        return hash(arquivo, "MD5");
    }

    private static String hash(Path arquivo, String algoritmo) {
        try (InputStream in = Files.newInputStream(arquivo)) {
            return hash(in, algoritmo);
        } catch (IOException e) {
            throw new BackupException("Não foi possível ler " + arquivo.getFileName() + ".", e);
        }
    }

    private static String hash(InputStream in, String algoritmo) throws IOException {
        try {
            var md = MessageDigest.getInstance(algoritmo);
            try (var d = new DigestInputStream(in, md)) {
                d.transferTo(OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static void criar(Path destino, Path dump, Manifesto manifesto) {
        try (var zip = new ZipOutputStream(Files.newOutputStream(destino))) {
            // O dump já vem comprimido pelo pg_dump: comprimir de novo só gastaria tempo.
            zip.setLevel(1);
            zip.putNextEntry(new ZipEntry(MANIFESTO));
            zip.write(JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(manifesto));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry(BANCO));
            Files.copy(dump, zip);
            zip.closeEntry();
        } catch (IOException e) {
            throw new BackupException("Falha ao compactar o backup.", e);
        }
    }

    /** Confere estrutura, versão do formato, tamanho e hash do banco. Devolve o manifesto. */
    static Manifesto verificar(Path pacote) {
        try (var zip = new ZipFile(pacote.toFile())) {
            var em = zip.getEntry(MANIFESTO);
            var eb = zip.getEntry(BANCO);
            if (em == null || eb == null) {
                throw new BackupException("Pacote de backup incompleto.");
            }
            Manifesto m;
            try (var in = zip.getInputStream(em)) {
                m = JSON.readValue(in, Manifesto.class);
            }
            if (m.formato() != FORMATO) {
                throw new BackupException("Formato de backup desconhecido: " + m.formato());
            }
            String sha;
            try (var in = zip.getInputStream(eb)) {
                sha = hash(in, "SHA-256");
            }
            if (!sha.equals(m.sha256Banco())) {
                throw new BackupException("O conteúdo do banco no pacote não confere com o manifesto.");
            }
            if (eb.getSize() != m.bytesBanco()) {
                throw new BackupException("Tamanho do banco no pacote não confere.");
            }
            return m;
        } catch (IOException | JacksonException e) {
            throw new BackupException("Pacote de backup corrompido.", e);
        }
    }

    static void extrairBanco(Path pacote, Path destino) {
        try (var zip = new ZipFile(pacote.toFile()); var in = zip.getInputStream(zip.getEntry(BANCO))) {
            Files.copy(in, destino, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new BackupException("Não foi possível extrair o banco do pacote.", e);
        }
    }
}
