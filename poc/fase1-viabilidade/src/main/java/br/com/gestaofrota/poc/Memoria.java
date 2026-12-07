package br.com.gestaofrota.poc;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Memória da JVM (heap e fora do heap) e memória real do processo (RSS).
 * O RSS é o que conta para o limite de 512 MB do Render: inclui heap, metaspace, código compilado, pilhas de threads etc.
 */
final class Memoria {

    private static final long MB = 1024 * 1024;

    private Memoria() {}

    static Map<String, Object> resumo() {
        var mem = ManagementFactory.getMemoryMXBean();
        MemoryUsage heap = mem.getHeapMemoryUsage();
        MemoryUsage fora = mem.getNonHeapMemoryUsage();
        var m = new LinkedHashMap<String, Object>();
        m.put("heapUsadoMb", heap.getUsed() / MB);
        m.put("heapReservadoMb", heap.getCommitted() / MB);
        m.put("heapMaximoMb", heap.getMax() / MB);
        m.put("foraDoHeapUsadoMb", fora.getUsed() / MB);
        m.put("foraDoHeapReservadoMb", fora.getCommitted() / MB);
        m.put("threads", ManagementFactory.getThreadMXBean().getThreadCount());
        m.put("rssMb", rssMb());
        m.put("limiteContainerMb", limiteContainerMb());
        m.put("processadores", Runtime.getRuntime().availableProcessors());
        return m;
    }

    /** VmRSS de /proc/self/status (Linux). Fora do Linux, -1. */
    static long rssMb() {
        try {
            for (String linha : Files.readAllLines(Path.of("/proc/self/status"))) {
                if (linha.startsWith("VmRSS:")) return Long.parseLong(linha.replaceAll("\\D", "")) / 1024;
            }
        } catch (IOException | RuntimeException e) {
            // não é Linux
        }
        return -1;
    }

    /** Limite de memória do container (cgroup v2 ou v1). Sem limite ou fora do Linux, -1. */
    static long limiteContainerMb() {
        for (String arquivo : new String[] {"/sys/fs/cgroup/memory.max", "/sys/fs/cgroup/memory/memory.limit_in_bytes"}) {
            try {
                String v = Files.readString(Path.of(arquivo)).strip();
                if (!v.equals("max")) {
                    long bytes = Long.parseLong(v);
                    if (bytes < Long.MAX_VALUE / 2) return bytes / MB;
                }
            } catch (IOException | RuntimeException e) {
                // tenta o próximo
            }
        }
        return -1;
    }
}
