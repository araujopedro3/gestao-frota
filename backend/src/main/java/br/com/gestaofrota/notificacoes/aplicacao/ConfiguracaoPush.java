package br.com.gestaofrota.notificacoes.aplicacao;

/**
 * As chaves VAPID deste servidor, ou {@code null} quando as variáveis não foram configuradas no Render. Sem elas,
 * nada é gravado nem enviado, e a tela "Minha conta" explica que as notificações ainda não estão disponíveis.
 */
public record ConfiguracaoPush(WebPush.Chaves chaves) {

    public boolean ativa() {
        return chaves != null;
    }
}
