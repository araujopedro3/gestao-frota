package br.com.gestaofrota.notificacoes.aplicacao;

import java.io.IOException;
import java.util.Map;

/** Entrega uma mensagem já cifrada ao serviço de push do aparelho. Devolve o status HTTP. */
public interface CanalPush {

    int enviar(String endpoint, Map<String, String> cabecalhos, byte[] corpo) throws IOException, InterruptedException;
}
