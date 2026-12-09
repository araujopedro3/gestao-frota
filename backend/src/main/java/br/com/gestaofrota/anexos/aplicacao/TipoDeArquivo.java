package br.com.gestaofrota.anexos.aplicacao;

/**
 * Descobre o tipo pelo conteúdo (os primeiros bytes), não pelo nome nem pelo que o navegador declarou: um arquivo
 * renomeado para ".jpg" não passa. Só foto (JPEG, PNG, WebP) e PDF.
 */
public final class TipoDeArquivo {

    private TipoDeArquivo() {
    }

    /** O tipo MIME, ou {@code null} quando o conteúdo não é de um tipo aceito. */
    public static String detectar(byte[] b) {
        if (b == null) {
            return null;
        }
        if (comeca(b, 0, 0xFF, 0xD8, 0xFF)) {
            return "image/jpeg";
        }
        if (comeca(b, 0, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
            return "image/png";
        }
        if (comeca(b, 0, 'R', 'I', 'F', 'F') && comeca(b, 8, 'W', 'E', 'B', 'P')) {
            return "image/webp";
        }
        if (comeca(b, 0, '%', 'P', 'D', 'F', '-')) {
            return "application/pdf";
        }
        return null;
    }

    public static String extensao(String tipo) {
        return switch (tipo) {
            case "image/jpeg" -> "jpg";
            case "image/png" -> "png";
            case "image/webp" -> "webp";
            case "application/pdf" -> "pdf";
            default -> throw new IllegalArgumentException(tipo);
        };
    }

    private static boolean comeca(byte[] b, int inicio, int... esperado) {
        if (b.length < inicio + esperado.length) {
            return false;
        }
        for (int i = 0; i < esperado.length; i++) {
            if ((b[inicio + i] & 0xFF) != esperado[i]) {
                return false;
            }
        }
        return true;
    }
}
