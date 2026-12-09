package br.com.gestaofrota.notificacoes.aplicacao;

import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPrivateKeySpec;
import java.security.spec.ECPublicKeySpec;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Web Push sem biblioteca de terceiros (etapa 10.7, D-056), só com o que o Java já traz:
 * <ul>
 *   <li><b>Cifra da mensagem</b> (RFC 8291, formato aes128gcm da RFC 8188): ECDH P-256 com a chave do aparelho,
 *       HKDF-SHA-256 e AES-128-GCM. Só o aparelho consegue ler; o serviço de push (Google, Apple, Mozilla) não.</li>
 *   <li><b>VAPID</b> (RFC 8292): um JWT ES256 que prova ao serviço de push que a mensagem vem deste servidor.</li>
 * </ul>
 * Conferido byte a byte contra o exemplo do apêndice A da RFC 8291 (WebPushTest).
 */
public final class WebPush {

    /** Tamanho de registro do aes128gcm: a mensagem cabe num registro só (o limite do push é 4 KB). */
    private static final int TAMANHO_DO_REGISTRO = 4096;
    private static final SecureRandom ACASO = new SecureRandom();
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

    /**
     * Serviços de push dos navegadores. O endereço da inscrição vem do aparelho; aceitar qualquer um faria o servidor
     * enviar requisições para onde quem se inscreveu quisesse (SSRF).
     */
    private static final List<String> SERVICOS = List.of("fcm.googleapis.com", "push.apple.com",
        "push.services.mozilla.com", "notify.windows.com");

    private WebPush() {
    }

    // ------------------------------------------------------------------ chaves

    /** As chaves VAPID deste servidor e o contato ({@code sub}) que o serviço de push pode usar. */
    public record Chaves(KeyPair par, byte[] publica, String contato) {

        public static Chaves de(byte[] publica, byte[] privada, String contato) throws GeneralSecurityException {
            return new Chaves(parDeChaves(publica, privada), publica, contato);
        }

        public String publicaBase64() {
            return B64.encodeToString(publica);
        }

        /** Cabeçalho Authorization para o endereço: o JWT vale 12 horas (o máximo da RFC 8292 é 24). */
        public String autorizacao(String endpoint, Instant agora) throws GeneralSecurityException {
            URI u = URI.create(endpoint);
            String aud = u.getScheme() + "://" + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : "");
            String cabecalho = B64.encodeToString("{\"typ\":\"JWT\",\"alg\":\"ES256\"}".getBytes(StandardCharsets.UTF_8));
            String corpo = B64.encodeToString(("{\"aud\":\"" + aud + "\",\"exp\":" + (agora.getEpochSecond() + 12 * 3600)
                + ",\"sub\":\"" + contato + "\"}").getBytes(StandardCharsets.UTF_8));
            Signature s = Signature.getInstance("SHA256withECDSAinP1363Format");
            s.initSign(par.getPrivate());
            s.update((cabecalho + "." + corpo).getBytes(StandardCharsets.US_ASCII));
            return "vapid t=" + cabecalho + "." + corpo + "." + B64.encodeToString(s.sign()) + ", k=" + publicaBase64();
        }
    }

    public static KeyPair novoParDeChaves() throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        return g.generateKeyPair();
    }

    /** Par de chaves P-256 a partir da pública não comprimida (65 bytes) e da privada (32 bytes). */
    public static KeyPair parDeChaves(byte[] publica, byte[] privada) throws GeneralSecurityException {
        ECParameterSpec p256 = parametros();
        PrivateKey priv = KeyFactory.getInstance("EC").generatePrivate(
            new ECPrivateKeySpec(new BigInteger(1, privada), p256));
        return new KeyPair(publicaDeBytes(publica), priv);
    }

    public static byte[] publicaEmBytes(KeyPair par) {
        ECPoint w = ((ECPublicKey) par.getPublic()).getW();
        byte[] r = new byte[65];
        r[0] = 4;
        System.arraycopy(fixo(w.getAffineX()), 0, r, 1, 32);
        System.arraycopy(fixo(w.getAffineY()), 0, r, 33, 32);
        return r;
    }

    public static byte[] privadaEmBytes(KeyPair par) {
        return fixo(((ECPrivateKey) par.getPrivate()).getS());
    }

    /** A chave do aparelho tem de ser um ponto P-256 válido (65 bytes) e o segredo, 16 bytes. */
    public static void validarChavesDoAparelho(byte[] p256dh, byte[] auth) {
        try {
            if (p256dh.length != 65 || p256dh[0] != 4 || auth.length != 16) {
                throw new GeneralSecurityException("tamanho");
            }
            publicaDeBytes(p256dh);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw ErroAplicacao.dadosInvalidos("INSCRICAO_INVALIDA", "A chave enviada pelo aparelho não é válida.");
        }
    }

    public static boolean servicoConhecido(String endpoint) {
        try {
            URI u = URI.create(endpoint);
            String host = u.getHost();
            if (!"https".equals(u.getScheme()) || host == null || u.getUserInfo() != null) {
                return false;
            }
            String h = host.toLowerCase(Locale.ROOT);
            return SERVICOS.stream().anyMatch(s -> h.equals(s) || h.endsWith("." + s));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ cifra (RFC 8291)

    /** Cifra para um aparelho com um par de chaves efêmero e um sal novos (o uso normal). */
    public static byte[] cifrar(byte[] texto, byte[] chaveDoAparelho, byte[] auth) throws GeneralSecurityException {
        byte[] sal = new byte[16];
        ACASO.nextBytes(sal);
        return cifrar(texto, chaveDoAparelho, auth, novoParDeChaves(), sal);
    }

    /** Com chaves e sal dados: só para conferir contra o exemplo da RFC. */
    public static byte[] cifrar(byte[] texto, byte[] chaveDoAparelho, byte[] auth, KeyPair servidor, byte[] sal)
        throws GeneralSecurityException {
        byte[] publicaDoServidor = publicaEmBytes(servidor);
        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(servidor.getPrivate());
        ka.doPhase(publicaDeBytes(chaveDoAparelho), true);
        byte[] segredo = ka.generateSecret();

        // ikm = HKDF(auth, segredo, "WebPush: info" || 0 || chave do aparelho || chave do servidor, 32)
        byte[] info = juntar("WebPush: info\0".getBytes(StandardCharsets.US_ASCII), chaveDoAparelho, publicaDoServidor);
        byte[] ikm = expandir(hmac(auth, segredo), info, 32);
        byte[] prk = hmac(sal, ikm);
        byte[] cek = expandir(prk, "Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII), 16);
        byte[] nonce = expandir(prk, "Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII), 12);

        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
        byte[] cifrado = c.doFinal(juntar(texto, new byte[] {2}));             // 2 = último registro, sem enchimento

        ByteBuffer cabecalho = ByteBuffer.allocate(16 + 4 + 1 + publicaDoServidor.length);
        cabecalho.put(sal).putInt(TAMANHO_DO_REGISTRO).put((byte) publicaDoServidor.length).put(publicaDoServidor);
        return juntar(cabecalho.array(), cifrado);
    }

    // ------------------------------------------------------------------ apoio

    private static ECParameterSpec parametros() throws GeneralSecurityException {
        var ap = java.security.AlgorithmParameters.getInstance("EC");
        ap.init(new ECGenParameterSpec("secp256r1"));
        return ap.getParameterSpec(ECParameterSpec.class);
    }

    /** Chave pública P-256 a partir do formato não comprimido (65 bytes, começando por 0x04). */
    public static PublicKey publicaDeBytes(byte[] b) throws GeneralSecurityException {
        if (b.length != 65 || b[0] != 4) {
            throw new GeneralSecurityException("Chave pública não comprimida esperada");
        }
        ECPoint w = new ECPoint(new BigInteger(1, Arrays.copyOfRange(b, 1, 33)),
            new BigInteger(1, Arrays.copyOfRange(b, 33, 65)));
        return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(w, parametros()));
    }

    private static byte[] fixo(BigInteger n) {
        byte[] b = n.toByteArray();
        byte[] r = new byte[32];
        int copiar = Math.min(b.length, 32);
        System.arraycopy(b, b.length - copiar, r, 32 - copiar, copiar);
        return r;
    }

    private static byte[] hmac(byte[] chave, byte[] dados) throws GeneralSecurityException {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(chave, "HmacSHA256"));
        return m.doFinal(dados);
    }

    /** HKDF-Expand com um bloco só (basta: nenhuma saída aqui passa de 32 bytes). */
    private static byte[] expandir(byte[] prk, byte[] info, int tamanho) throws GeneralSecurityException {
        return Arrays.copyOf(hmac(prk, juntar(info, new byte[] {1})), tamanho);
    }

    private static byte[] juntar(byte[]... partes) {
        ByteArrayOutputStream s = new ByteArrayOutputStream();
        for (byte[] p : partes) {
            s.writeBytes(p);
        }
        return s.toByteArray();
    }
}
