package br.com.gestaofrota.compartilhado.aplicacao;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Combinação por campo com valor-base (SINCRONIZACAO.md §6.1). Cada campo pedido vem como
 * {@code {base: o que o aparelho via, novo: o que a pessoa quer}} e é comparado com o valor atual do servidor:
 * <ul>
 *   <li>atual = base → aplica o novo;</li>
 *   <li>atual = novo → nada a fazer (as duas pontas chegaram ao mesmo valor);</li>
 *   <li>atual diferente dos dois → CONFLITO neste campo, guardado para o gestor decidir.</li>
 * </ul>
 * Assim, o gestor mudar o frete e o motorista finalizar a viagem (campos diferentes) nunca vira conflito, e nenhum
 * valor é sobrescrito em silêncio.
 */
public final class CamposComBase {

    /** Um campo pedido: o valor que o aparelho via e o valor desejado, em texto (formato da API). */
    public record Campo(String base, String novo) {
    }

    /** Campo em conflito: os três valores que a tela de resolução mostra. */
    public record CampoEmConflito(String campo, String base, String servidor, String proposto) {
    }

    /**
     * Resultado da combinação. {@code aplicar} tem só os campos que mudam de fato. {@code alteradoPor/Em}: quem
     * gravou por último o registro no servidor (para a tela mostrar "alterado por Ana em 12/12").
     */
    public record Combinacao(Map<String, String> aplicar, List<String> aplicados, List<CampoEmConflito> conflitos) {

        public boolean temConflito() {
            return !conflitos.isEmpty();
        }
    }

    /** Resposta dos casos de uso que aceitam campos com valor-base. */
    public record ResultadoPorCampos(List<String> aplicados, List<CampoEmConflito> conflitos, List<String> avisos,
                                     UUID alteradoPor, Instant alteradoEm) {
    }

    private CamposComBase() {
    }

    /**
     * @param atual    valores atuais do servidor, em texto (nulo = vazio)
     * @param numericos campos comparados como número ("10000" = "10000.00")
     */
    public static Combinacao combinar(Map<String, String> atual, Map<String, Campo> pedidos, Set<String> numericos) {
        Map<String, String> aplicar = new LinkedHashMap<>();
        List<String> aplicados = new ArrayList<>();
        List<CampoEmConflito> conflitos = new ArrayList<>();
        for (var e : pedidos.entrySet()) {
            String nome = e.getKey();
            boolean numero = numericos.contains(nome);
            String agora = atual.get(nome);
            Campo c = e.getValue() == null ? new Campo(null, null) : e.getValue();
            if (iguais(agora, c.base(), numero)) {
                if (!iguais(agora, c.novo(), numero)) {
                    aplicar.put(nome, vazioComoNulo(c.novo()));
                    aplicados.add(nome);
                }
            } else if (!iguais(agora, c.novo(), numero)) {
                conflitos.add(new CampoEmConflito(nome, vazioComoNulo(c.base()), agora, vazioComoNulo(c.novo())));
            }
        }
        return new Combinacao(aplicar, aplicados, conflitos);
    }

    /** Texto vazio vale o mesmo que nulo; números comparam pelo valor; o resto, sem espaços nas pontas. */
    public static boolean iguais(String a, String b, boolean numero) {
        String x = vazioComoNulo(a);
        String y = vazioComoNulo(b);
        if (x == null || y == null) {
            return x == null && y == null;
        }
        if (numero) {
            try {
                return new BigDecimal(x).compareTo(new BigDecimal(y)) == 0;
            } catch (NumberFormatException e) {
                return x.equals(y);
            }
        }
        return x.equals(y);
    }

    public static String vazioComoNulo(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
