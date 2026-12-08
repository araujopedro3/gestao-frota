package br.com.gestaofrota.sincronizacao.aplicacao;

import br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes;
import br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes.Entidade;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.financeiro.aplicacao.DespesasParaSincronizacao;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import br.com.gestaofrota.usuarios.aplicacao.UsuariosParaOutrosModulos;
import br.com.gestaofrota.viagens.aplicacao.ViagensParaSincronizacao;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code GET /api/sync/pull} (SINCRONIZACAO.md §4). Devolve o que mudou desde o cursor, já no formato do papel.
 *
 * <p>O cursor é opaco para o aparelho. Por dentro ele guarda a versão do formato, a ÉPOCA do banco e a posição:
 * <ul>
 *   <li>{@code S:<seq>}: incremental, tudo o que tem {@code seq} maior;</li>
 *   <li>{@code I:<seqAnotado>:<posicao>}: primeira carga, página a página sobre o conjunto visível. No fim, vira
 *       incremental a partir do {@code seq} anotado NO INÍCIO, então o que mudou durante a carga vem depois.</li>
 * </ul>
 */
@Service
public class ConsultaDeAlteracoes {

    public static final int TAMANHO_DA_PAGINA = 200;
    private static final String VERSAO_CURSOR = "v1";

    public enum Tipo { ATUALIZADA, REMOVIDA }

    /** {@code dados} é o estado ATUAL completo, no formato do motorista; nulo quando {@code REMOVIDA}. */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public record Item(Entidade entidade, UUID id, Tipo tipo, Object dados) {
    }

    public record Pagina(String cursor, boolean temMais, List<Item> alteracoes) {
    }

    public record Perfil(UUID id, String nome) {
    }

    private record Posicao(UUID epoca, boolean inicial, long seq, int deslocamento) {
    }

    private final RegistroDeAlteracoes alteracoes;
    private final ViagensParaSincronizacao viagens;
    private final DespesasParaSincronizacao despesas;
    private final UsuariosParaOutrosModulos usuarios;

    ConsultaDeAlteracoes(RegistroDeAlteracoes alteracoes, ViagensParaSincronizacao viagens,
                         DespesasParaSincronizacao despesas, UsuariosParaOutrosModulos usuarios) {
        this.alteracoes = alteracoes;
        this.viagens = viagens;
        this.despesas = despesas;
        this.usuarios = usuarios;
    }

    @Transactional(readOnly = true)
    public Pagina buscar(UsuarioAutenticado ator, String cursor) {
        if (!ator.ehMotorista()) {
            // O pull do gestor (dados administrativos completos) chega com o offline do gestor, na Fase 6.
            throw new ErroAplicacao(ErroAplicacao.Categoria.PERMISSAO_NEGADA, "SINCRONIZACAO_SO_MOTORISTA",
                "A sincronização offline do gestor ainda não está disponível.");
        }
        UUID epoca = alteracoes.epoca();
        if (cursor == null || cursor.isBlank()) {
            return primeiraCarga(ator.usuarioId(), new Posicao(epoca, true, alteracoes.seqAtual(), 0));
        }
        Posicao p = ler(cursor);
        if (!p.epoca().equals(epoca)) {
            // O banco foi restaurado de um backup: os seq voltaram para trás. O aparelho reenvia as operações dos
            // últimos 7 dias e recarrega tudo (§4.4).
            throw new ErroAplicacao(ErroAplicacao.Categoria.EXPIRADO, "EPOCA_ALTERADA",
                "Os dados do servidor foram restaurados. O aplicativo vai baixar tudo de novo.");
        }
        if (p.seq() > alteracoes.seqAtual()) {
            throw cursorInvalido();
        }
        return p.inicial() ? primeiraCarga(ator.usuarioId(), p) : incremental(ator.usuarioId(), p);
    }

    // ------------------------------------------------------------------ primeira carga

    private Pagina primeiraCarga(UUID motorista, Posicao p) {
        List<Map.Entry<Entidade, UUID>> visiveis = new ArrayList<>();
        visiveis.add(Map.entry(Entidade.USUARIO, motorista));
        viagens.idsDoMotorista(motorista).forEach(id -> visiveis.add(Map.entry(Entidade.VIAGEM, id)));
        despesas.idsDoMotorista(motorista).forEach(id -> visiveis.add(Map.entry(Entidade.DESPESA, id)));
        viagens.idsDoHistoricoDoMotorista(motorista).forEach(id -> visiveis.add(Map.entry(Entidade.HISTORICO_VIAGEM, id)));

        int fim = Math.min(p.deslocamento() + TAMANHO_DA_PAGINA, visiveis.size());
        List<Map.Entry<Entidade, UUID>> pagina = p.deslocamento() >= visiveis.size()
            ? List.of() : visiveis.subList(p.deslocamento(), fim);
        List<Item> itens = montar(motorista, pagina);
        boolean temMais = fim < visiveis.size();
        Posicao proxima = temMais ? new Posicao(p.epoca(), true, p.seq(), fim) : new Posicao(p.epoca(), false, p.seq(), 0);
        return new Pagina(escrever(proxima), temMais, itens);
    }

    // ------------------------------------------------------------------ incremental

    private Pagina incremental(UUID motorista, Posicao p) {
        List<RegistroDeAlteracoes.Alteracao> linhas = alteracoes.doMotorista(p.seq(), motorista, TAMANHO_DA_PAGINA + 1);
        boolean temMais = linhas.size() > TAMANHO_DA_PAGINA;
        if (temMais) {
            linhas = linhas.subList(0, TAMANHO_DA_PAGINA);
        }
        // A mesma entidade pode ter mudado várias vezes: só o estado final interessa (§4.1).
        Map<String, Map.Entry<Entidade, UUID>> unicas = new LinkedHashMap<>();
        for (var a : linhas) {
            String chave = a.entidade() + ":" + a.id();
            unicas.remove(chave);
            unicas.put(chave, Map.entry(a.entidade(), a.id()));
        }
        long ultimo = linhas.isEmpty() ? p.seq() : linhas.getLast().seq();
        return new Pagina(escrever(new Posicao(p.epoca(), false, ultimo, 0)), temMais,
            montar(motorista, List.copyOf(unicas.values())));
    }

    /**
     * Busca o estado ATUAL de cada entidade, filtrado pelo motorista. Viagem ou despesa que não aparece mais na
     * visão dele vira {@code REMOVIDA} ("saiu da sua visão", não "foi apagada": ex. viagem passada a outro).
     */
    private List<Item> montar(UUID motorista, List<Map.Entry<Entidade, UUID>> chaves) {
        Map<Entidade, Set<UUID>> porTipo = chaves.stream().collect(Collectors.groupingBy(Map.Entry::getKey,
            Collectors.mapping(Map.Entry::getValue, Collectors.toSet())));
        var vs = viagens.doMotorista(porTipo.getOrDefault(Entidade.VIAGEM, Set.of()), motorista);
        var ds = despesas.doMotorista(porTipo.getOrDefault(Entidade.DESPESA, Set.of()), motorista);
        var hs = viagens.historicoDoMotorista(porTipo.getOrDefault(Entidade.HISTORICO_VIAGEM, Set.of()), motorista);

        List<Item> itens = new ArrayList<>();
        for (var c : chaves) {
            UUID id = c.getValue();
            switch (c.getKey()) {
                case VIAGEM -> itens.add(vs.containsKey(id) ? new Item(Entidade.VIAGEM, id, Tipo.ATUALIZADA, vs.get(id))
                    : new Item(Entidade.VIAGEM, id, Tipo.REMOVIDA, null));
                case DESPESA -> itens.add(ds.containsKey(id) ? new Item(Entidade.DESPESA, id, Tipo.ATUALIZADA, ds.get(id))
                    : new Item(Entidade.DESPESA, id, Tipo.REMOVIDA, null));
                case HISTORICO_VIAGEM -> {
                    if (hs.containsKey(id)) {
                        itens.add(new Item(Entidade.HISTORICO_VIAGEM, id, Tipo.ATUALIZADA, hs.get(id)));
                    }
                }
                case USUARIO -> {
                    if (id.equals(motorista)) {
                        var eu = usuarios.buscar(id);
                        itens.add(new Item(Entidade.USUARIO, id, Tipo.ATUALIZADA, new Perfil(eu.id(), eu.nome())));
                    }
                }
                default -> { /* caminhões e recebimentos nunca vão para o motorista (§4.3) */ }
            }
        }
        return itens;
    }

    // ------------------------------------------------------------------ cursor

    private static String escrever(Posicao p) {
        String t = VERSAO_CURSOR + "|" + p.epoca() + "|" + (p.inicial() ? "I|" + p.seq() + "|" + p.deslocamento()
            : "S|" + p.seq());
        return Base64.getUrlEncoder().withoutPadding().encodeToString(t.getBytes(StandardCharsets.UTF_8));
    }

    private static Posicao ler(String cursor) {
        try {
            String[] p = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8).split("\\|");
            if (!VERSAO_CURSOR.equals(p[0])) {
                throw cursorInvalido();
            }
            UUID epoca = UUID.fromString(p[1]);
            if ("I".equals(p[2]) && p.length == 5) {
                return new Posicao(epoca, true, Long.parseLong(p[3]), Integer.parseInt(p[4]));
            }
            if ("S".equals(p[2]) && p.length == 4) {
                return new Posicao(epoca, false, Long.parseLong(p[3]), 0);
            }
        } catch (ErroAplicacao e) {
            throw e;
        } catch (RuntimeException e) {
            // malformado: cai no erro abaixo
        }
        throw cursorInvalido();
    }

    private static ErroAplicacao cursorInvalido() {
        return new ErroAplicacao(ErroAplicacao.Categoria.EXPIRADO, "CURSOR_INVALIDO",
            "A posição de sincronização deste aparelho não vale mais. O aplicativo vai baixar tudo de novo.");
    }
}
