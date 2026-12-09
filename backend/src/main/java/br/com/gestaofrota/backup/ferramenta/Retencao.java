package br.com.gestaofrota.backup.ferramenta;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/** Regras puras de nomes, promoção (semanal e mensal) e retenção (7 diários, 4 semanais, 6 mensais). */
final class Retencao {

    static final Pattern NOME = Pattern.compile("frota_(\\d{8})_(\\d{6})\\.fbk");
    static final String SUFIXO_PARCIAL = ".parcial";
    private static final DateTimeFormatter DIA = DateTimeFormatter.BASIC_ISO_DATE;

    private Retencao() {
    }

    static List<String> validos(Collection<String> nomes) {
        return nomes.stream().filter(n -> NOME.matcher(n).matches()).sorted().toList();
    }

    /** O que excede o limite, do mais antigo para o mais novo. A cópia mais recente nunca é incluída. */
    static List<String> excedentes(Collection<String> nomes, int manter) {
        List<String> v = validos(nomes);
        int remover = v.size() - Math.max(1, manter);
        return remover <= 0 ? List.of() : v.subList(0, remover);
    }

    static List<String> incompletos(Collection<String> nomes) {
        return nomes.stream().filter(n -> n.endsWith(SUFIXO_PARCIAL)).sorted().toList();
    }

    static Optional<LocalDate> maisRecente(Collection<String> nomes) {
        return validos(nomes).stream().max(Comparator.naturalOrder()).map(Retencao::dia);
    }

    static LocalDate dia(String nome) {
        var m = NOME.matcher(nome);
        if (!m.matches()) {
            throw new IllegalArgumentException(nome);
        }
        return LocalDate.parse(m.group(1), DIA);
    }

    /** No domingo (se ainda não houver o de hoje) ou quando o último semanal tem 7 dias ou mais. */
    static boolean precisaSemanal(LocalDate hoje, Collection<String> semanais) {
        var ultimo = maisRecente(semanais);
        if (ultimo.isEmpty()) {
            return true;
        }
        if (hoje.getDayOfWeek() == DayOfWeek.SUNDAY) {
            return !ultimo.get().equals(hoje);
        }
        return ChronoUnit.DAYS.between(ultimo.get(), hoje) >= 7;
    }

    /** No primeiro backup de cada mês (dia 1, ou o primeiro dia seguinte em que o backup funcionar). */
    static boolean precisaMensal(LocalDate hoje, Collection<String> mensais) {
        var ultimo = maisRecente(mensais);
        return ultimo.isEmpty() || !ultimo.get().withDayOfMonth(1).equals(hoje.withDayOfMonth(1));
    }
}
