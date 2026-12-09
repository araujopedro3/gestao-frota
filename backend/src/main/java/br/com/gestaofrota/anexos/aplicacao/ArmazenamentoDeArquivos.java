package br.com.gestaofrota.anexos.aplicacao;

import java.io.IOException;
import java.util.Map;

/** Onde ficam os arquivos dos anexos (produção: Google Drive da conta A). Nos testes, um armazenamento em memória. */
public interface ArmazenamentoDeArquivos {

    /** Falso quando as credenciais não foram configuradas: os anexos ficam desligados. */
    boolean ativo();

    /** Guarda o arquivo e devolve o identificador dele no armazenamento. */
    String guardar(String nome, String tipo, byte[] conteudo, Map<String, String> propriedades) throws IOException;

    byte[] ler(String arquivoId) throws IOException;

    /** Usado quando as credenciais não existem. */
    ArmazenamentoDeArquivos DESLIGADO = new ArmazenamentoDeArquivos() {
        @Override
        public boolean ativo() {
            return false;
        }

        @Override
        public String guardar(String nome, String tipo, byte[] conteudo, Map<String, String> propriedades)
            throws IOException {
            throw new IOException("Armazenamento de anexos desligado.");
        }

        @Override
        public byte[] ler(String arquivoId) throws IOException {
            throw new IOException("Armazenamento de anexos desligado.");
        }
    };
}
