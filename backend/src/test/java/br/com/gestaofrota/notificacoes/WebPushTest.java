package br.com.gestaofrota.notificacoes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.gestaofrota.notificacoes.aplicacao.WebPush;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/**
 * A criptografia do Web Push (RFC 8291 + RFC 8188) e a assinatura VAPID (RFC 8292), escritas com o que o Java já
 * traz. O teste principal reproduz, byte a byte, o exemplo do apêndice A da RFC 8291: com as mesmas chaves e o
 * mesmo "sal", a mensagem cifrada tem de sair idêntica à publicada.
 */
class WebPushTest {

    static byte[] b64(String s) {
        return Base64.getUrlDecoder().decode(s);
    }

    @Test
    void cifraIgualAoExemploDaRfc8291() throws Exception {
        byte[] texto = "When I grow up, I want to be a watermelon".getBytes(StandardCharsets.UTF_8);
        KeyPair servidor = WebPush.parDeChaves(
            b64("BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8"),
            b64("yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw"));
        byte[] aparelho = b64("BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4");
        byte[] auth = b64("BTBZMqHH6r4Tts7J_aSIgg");
        byte[] sal = b64("DGv6ra1nlYgDCS1FRnbzlw");

        byte[] cifrado = WebPush.cifrar(texto, aparelho, auth, servidor, sal);

        assertThat(Base64.getUrlEncoder().withoutPadding().encodeToString(cifrado)).isEqualTo(
            "DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN");
    }

    @Test
    void vapidAssinaParaOServicoDoAparelhoEAAssinaturaConfere() throws Exception {
        KeyPair par = WebPush.novoParDeChaves();
        var chaves = WebPush.Chaves.de(WebPush.publicaEmBytes(par), WebPush.privadaEmBytes(par),
            "https://frota.exemplo");
        Instant agora = Instant.parse("2026-12-09T12:00:00Z");

        String cabecalho = chaves.autorizacao("https://fcm.googleapis.com/fcm/send/abc", agora);

        assertThat(cabecalho).startsWith("vapid t=").contains(", k=" + chaves.publicaBase64());
        String jwt = cabecalho.substring("vapid t=".length(), cabecalho.indexOf(','));
        String[] partes = jwt.split("\\.");
        var corpo = new ObjectMapper().readTree(b64(partes[1]));
        assertThat(corpo.get("aud").asString()).isEqualTo("https://fcm.googleapis.com");
        assertThat(corpo.get("sub").asString()).isEqualTo("https://frota.exemplo");
        assertThat(corpo.get("exp").asLong()).isEqualTo(agora.getEpochSecond() + 12 * 3600);
        Signature ver = Signature.getInstance("SHA256withECDSAinP1363Format");
        ver.initVerify(par.getPublic());
        ver.update((partes[0] + "." + partes[1]).getBytes(StandardCharsets.US_ASCII));
        assertThat(ver.verify(b64(partes[2]))).isTrue();
    }

    @Test
    void soAceitaServicosDePushConhecidos() {
        assertThat(WebPush.servicoConhecido("https://fcm.googleapis.com/fcm/send/x")).isTrue();
        assertThat(WebPush.servicoConhecido("https://web.push.apple.com/QW1hem9u")).isTrue();
        assertThat(WebPush.servicoConhecido("https://updates.push.services.mozilla.com/wpush/v2/x")).isTrue();
        assertThat(WebPush.servicoConhecido("https://wns2-bl2p.notify.windows.com/w/?token=x")).isTrue();
        // Nada de endereço interno ou inventado: o servidor faria a requisição em nome de quem mandou (SSRF).
        assertThat(WebPush.servicoConhecido("http://fcm.googleapis.com/fcm/send/x")).isFalse();
        assertThat(WebPush.servicoConhecido("https://169.254.169.254/latest")).isFalse();
        assertThat(WebPush.servicoConhecido("https://fcm.googleapis.com.atacante.com/x")).isFalse();
        assertThat(WebPush.servicoConhecido("https://localhost:8080/api")).isFalse();
        assertThat(WebPush.servicoConhecido("não é url")).isFalse();
    }

    @Test
    void chaveDoAparelhoInvalidaERecusada() {
        assertThatThrownBy(() -> WebPush.validarChavesDoAparelho(new byte[10], new byte[16]))
            .hasMessageContaining("chave");
    }
}
