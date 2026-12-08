package br.com.gestaofrota.sincronizacao.aplicacao;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * SHA-256 do conteúdo canônico de uma operação (SINCRONIZACAO.md §3.3): {@code tipo + entidadeId + dados}, com
 * chaves em ordem alfabética e números de dinheiro normalizados. Assim, {@code "37.4"} e {@code "37.40"} são a
 * mesma operação, e a ordem em que o aparelho escreveu as chaves não importa. Já um valor diferente muda o hash:
 * é assim que o servidor percebe "mesmo ID, outro conteúdo" (cenário H).
 */
final class HashDeOperacao {

    private HashDeOperacao() {
    }

    static byte[] calcular(JsonMapper json, String tipo, UUID entidadeId, JsonNode dados) {
        Map<String, Object> raiz = new TreeMap<>();
        raiz.put("tipo", tipo);
        raiz.put("entidadeId", String.valueOf(entidadeId));
        raiz.put("dados", dados == null || dados.isNull() ? null : canonico(null, json.treeToValue(dados, Object.class)));
        try {
            return MessageDigest.getInstance("SHA-256")
                .digest(json.writeValueAsString(raiz).getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    static Object canonico(String chave, Object valor) {
        if (valor instanceof Map<?, ?> mapa) {
            Map<String, Object> ordenado = new TreeMap<>();
            ((Map<String, Object>) mapa).forEach((k, v) -> ordenado.put(k, canonico(k, v)));
            return ordenado;
        }
        if (valor instanceof List<?> lista) {
            List<Object> r = new ArrayList<>();
            lista.forEach(v -> r.add(canonico(chave, v)));
            return r;
        }
        if (valor instanceof String texto && chave != null) {
            // Números decimais em texto (dinheiro e litros, inclusive dentro de {"base", "novo"}): sem zeros à
            // direita, "37.4", "37.40" e "37.400" ficam iguais. Inteiros como "40" continuam "40".
            boolean numerico = switch (chave) {
                case "valor", "valorFrete", "litros", "pesoKg", "base", "novo" -> true;
                default -> false;
            };
            if (numerico && texto.matches("-?\\d+(\\.\\d+)?")) {
                return new BigDecimal(texto).stripTrailingZeros().toPlainString();
            }
            return texto.strip();
        }
        if (valor instanceof Number n) {
            return new BigDecimal(n.toString()).stripTrailingZeros().toPlainString();
        }
        return valor;
    }
}
