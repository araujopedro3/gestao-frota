package br.com.gestaofrota.viagens.aplicacao;

import br.com.gestaofrota.auditoria.aplicacao.Auditoria;
import br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.frota.aplicacao.CaminhoesParaViagens;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import br.com.gestaofrota.usuarios.aplicacao.UsuariosParaOutrosModulos;
import br.com.gestaofrota.viagens.dominio.RegistroKm;
import br.com.gestaofrota.viagens.dominio.RegistroKmRepositorio;
import br.com.gestaofrota.viagens.dominio.Viagem;
import br.com.gestaofrota.viagens.dominio.ViagemRepositorio;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Iniciar e finalizar viagem (§8.1, V7–V9, V13; K1–K3). Mesmo caso de uso para o motorista e para o gestor em nome
 * dele (D-011): muda só a conferência de permissão e a exigência de justificativa.
 */
@Service
public class ExecucaoDeViagens {

    /** Pedido de transição. {@code noAparelho} é a hora do aparelho (informativa); a oficial é a do servidor. */
    public record Transicao(int km, LocalDate data, String justificativa, Instant noAparelho, String observacao) {

        /** Início (e finalização sem observação): a observação só existe ao finalizar. */
        public Transicao(int km, LocalDate data, String justificativa, Instant noAparelho) {
            this(km, data, justificativa, noAparelho, null);
        }
    }

    private final ViagemRepositorio viagens;
    private final RegistroKmRepositorio registrosKm;
    private final CaminhoesParaViagens caminhoes;
    private final UsuariosParaOutrosModulos usuarios;
    private final HistoricoDeViagens historico;
    private final Auditoria auditoria;
    private final RegistroDeAlteracoes alteracoes;
    private final ConsultaDeViagens consulta;
    private final Clock relogio;
    private final org.springframework.context.ApplicationEventPublisher eventos;

    ExecucaoDeViagens(ViagemRepositorio viagens, RegistroKmRepositorio registrosKm, CaminhoesParaViagens caminhoes,
                      UsuariosParaOutrosModulos usuarios, HistoricoDeViagens historico, Auditoria auditoria,
                      RegistroDeAlteracoes alteracoes, ConsultaDeViagens consulta, Clock relogio,
                      org.springframework.context.ApplicationEventPublisher eventos) {
        this.viagens = viagens;
        this.registrosKm = registrosKm;
        this.caminhoes = caminhoes;
        this.usuarios = usuarios;
        this.historico = historico;
        this.auditoria = auditoria;
        this.alteracoes = alteracoes;
        this.consulta = consulta;
        this.relogio = relogio;
        this.eventos = eventos;
    }

    @Transactional
    public Resultado<?> iniciar(UsuarioAutenticado ator, UUID viagemId, Transicao t) {
        Viagem v = bloquearComPermissao(ator, viagemId, t.justificativa());
        if (v.getStatus() != Viagem.Status.PLANEJADA) {
            // Já iniciada (pelo gestor em nome, ou um reenvio): com os MESMOS valores, é o mesmo fato e nada muda.
            if (Objects.equals(v.getKmInicial(), t.km()) && Objects.equals(v.getDataSaida(), t.data())) {
                return new Resultado<>(consulta.paraQuem(ator, v), List.of());
            }
            throw jaFeita(v, "iniciada", v.getKmInicial(), v.getDataSaida());
        }
        Instant agora = relogio.instant();
        List<String> avisos = new ArrayList<>();

        // V7: com o gestor operando em nome, o motorista ainda precisa estar ativo. (O próprio motorista inativo nem
        // chega aqui: o token dele deixa de valer na desativação.)
        usuarios.exigirMotoristaAtivo(v.getMotoristaId());
        // C4/V6 com a linha do caminhão bloqueada: ninguém o desativa enquanto esta viagem começa.
        var caminhao = caminhoes.reservarAtivo(v.getCaminhaoId());
        exigirLivres(v);

        v.iniciar(t.km(), t.data(), ator.usuarioId(), agora, t.noAparelho());
        RegistroKm registro = registrosKm.save(RegistroKm.inicial(v.getCaminhaoId(), v.getId(), t.km(),
            caminhao.ultimaKmConhecida(), ator.usuarioId(), ator.dispositivoId(), agora));
        gravar(v);

        Map<String, Object> detalhes = detalhes("km", t.km(), "data", t.data().toString());
        emNomeDe(ator, t.justificativa(), detalhes);
        historico.registrar(v.getId(), v.getMotoristaId(), HistoricoDeViagens.Evento.INICIADA, detalhes,
            ator.usuarioId(), ator.dispositivoId());
        if (registro.getSituacaoAlerta() == RegistroKm.SituacaoAlerta.ABERTO) {
            // K1: avisa, registra e segue. Não bloqueia.
            avisos.add("KM_DIVERGENTE");
            historico.registrar(v.getId(), v.getMotoristaId(), HistoricoDeViagens.Evento.AVISO,
                detalhes("aviso", "KM_DIVERGENTE", "kmInformado", t.km(), "kmEsperado", registro.getKmEsperado(),
                    "diferenca", registro.getDivergencia()), ator.usuarioId(), ator.dispositivoId());
        }
        auditar(ator, v, "INICIO", detalhes, t.justificativa());
        eventos.publishEvent(new ViagemMudouDeEtapa(v.getId(), ViagemMudouDeEtapa.Etapa.INICIADA, v.getMotoristaId(),
            ator.usuarioId()));
        alteracoes.registrar(RegistroDeAlteracoes.Entidade.VIAGEM, v.getId(), v.getMotoristaId());
        return new Resultado<>(consulta.paraQuem(ator, v), avisos);
    }

    @Transactional
    public Resultado<?> finalizar(UsuarioAutenticado ator, UUID viagemId, Transicao t) {
        Viagem v = bloquearComPermissao(ator, viagemId, t.justificativa());
        if (v.getStatus() == Viagem.Status.CONCLUIDA || v.getStatus() == Viagem.Status.CANCELADA) {
            if (v.getStatus() == Viagem.Status.CONCLUIDA && Objects.equals(v.getKmFinal(), t.km())
                && Objects.equals(v.getDataChegada(), t.data())) {
                return new Resultado<>(consulta.paraQuem(ator, v), List.of());
            }
            throw jaFeita(v, "finalizada", v.getKmFinal(), v.getDataChegada());
        }
        Instant agora = relogio.instant();

        v.finalizar(t.km(), t.data(), t.observacao(), ator.usuarioId(), agora, t.noAparelho());
        registrosKm.save(RegistroKm.final_(v.getCaminhaoId(), v.getId(), t.km(), ator.usuarioId(),
            ator.dispositivoId(), agora));
        caminhoes.registrarKmDeViagemConcluida(v.getCaminhaoId(), t.km());
        gravar(v);

        Map<String, Object> detalhes = detalhes("km", t.km(), "data", t.data().toString(),
            "kmRodados", t.km() - v.getKmInicial(), "observacao", v.getObservacoesFinalizacao());
        emNomeDe(ator, t.justificativa(), detalhes);
        historico.registrar(v.getId(), v.getMotoristaId(), HistoricoDeViagens.Evento.FINALIZADA, detalhes,
            ator.usuarioId(), ator.dispositivoId());
        auditar(ator, v, "FINALIZACAO", detalhes, t.justificativa());
        eventos.publishEvent(new ViagemMudouDeEtapa(v.getId(), ViagemMudouDeEtapa.Etapa.FINALIZADA, v.getMotoristaId(),
            ator.usuarioId()));
        alteracoes.registrar(RegistroDeAlteracoes.Entidade.VIAGEM, v.getId(), v.getMotoristaId());
        // O KM do caminhão mudou: as próximas viagens planejadas com ele mostram outra referência de KM na saída,
        // então também precisam chegar de novo ao aparelho de quem vai dirigi-las.
        for (Viagem proxima : viagens.findByCaminhaoIdAndStatus(v.getCaminhaoId(), Viagem.Status.PLANEJADA)) {
            alteracoes.registrar(RegistroDeAlteracoes.Entidade.VIAGEM, proxima.getId(), proxima.getMotoristaId());
        }
        return new Resultado<>(consulta.paraQuem(ator, v), List.of());
    }

    /**
     * Motorista: só a própria viagem (V5), e a de outro responde 404. Gestor: qualquer uma, mas com justificativa
     * (D-011), porque está registrando algo que, em tese, quem fez foi o motorista.
     */
    private Viagem bloquearComPermissao(UsuarioAutenticado ator, UUID viagemId, String justificativa) {
        Viagem v = viagens.bloquear(viagemId).orElseThrow(() -> ErroAplicacao.naoEncontrado("Viagem não encontrada."));
        if (ator.ehMotorista()) {
            if (!v.pertenceA(ator.usuarioId())) {
                throw ErroAplicacao.naoEncontrado("Viagem não encontrada.");
            }
        } else if (justificativa == null || justificativa.strip().length() < 5) {
            throw ErroAplicacao.dadosInvalidos("JUSTIFICATIVA_OBRIGATORIA",
                "Ao operar em nome do motorista, informe a justificativa (pelo menos 5 caracteres).");
        }
        return v;
    }

    /**
     * O pedido chegou depois de outra pessoa já ter feito a transição com valores diferentes (ex.: o motorista
     * finalizou offline com KM 82.250, mas o gestor já tinha finalizado com 82.300). Fase 5: vira pendência para
     * o motorista, com os valores registrados; na Fase 6 passa a ser conflito para o gestor resolver.
     */
    private static ErroAplicacao jaFeita(Viagem v, String transicao, Integer km, java.time.LocalDate data) {
        if (v.getStatus() == Viagem.Status.CANCELADA) {
            return ErroAplicacao.regra("VIAGEM_CANCELADA", "A viagem foi cancelada pelo gestor.");
        }
        String codigo = transicao.equals("iniciada") ? "VIAGEM_JA_INICIADA" : "VIAGEM_JA_FINALIZADA";
        if (km == null || data == null) {
            return ErroAplicacao.regra(codigo, "A viagem já foi " + transicao + ".");
        }
        return ErroAplicacao.regra(codigo, "A viagem já foi " + transicao + " com KM "
            + String.format(java.util.Locale.forLanguageTag("pt-BR"), "%,d", km) + " em "
            + data.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + ".");
    }

    /** V8/V9 na aplicação, com mensagem clara. O índice único do banco segura o caso de duas gravações simultâneas. */
    private void exigirLivres(Viagem v) {
        if (viagens.existsByCaminhaoIdAndStatus(v.getCaminhaoId(), Viagem.Status.EM_ANDAMENTO)) {
            throw caminhaoEmUso();
        }
        if (viagens.existsByMotoristaIdAndStatus(v.getMotoristaId(), Viagem.Status.EM_ANDAMENTO)) {
            throw motoristaEmViagem();
        }
    }

    /** Grava já (flush) para que a violação dos índices V8/V9 apareça aqui, traduzida, e não no commit. */
    void gravar(Viagem v) {
        try {
            viagens.saveAndFlush(v);
        } catch (DataIntegrityViolationException e) {
            throw traduzir(e);
        }
    }

    static RuntimeException traduzir(DataIntegrityViolationException e) {
        String causa = String.valueOf(e.getMostSpecificCause().getMessage());
        if (causa.contains("viagens_um_andamento_por_caminhao")) {
            return caminhaoEmUso();
        }
        if (causa.contains("viagens_um_andamento_por_motorista")) {
            return motoristaEmViagem();
        }
        return e;
    }

    static ErroAplicacao caminhaoEmUso() {
        return ErroAplicacao.conflito("CAMINHAO_EM_USO", "Este caminhão já está numa viagem em andamento.");
    }

    static ErroAplicacao motoristaEmViagem() {
        return ErroAplicacao.conflito("MOTORISTA_EM_VIAGEM", "Este motorista já está numa viagem em andamento.");
    }

    private static void emNomeDe(UsuarioAutenticado ator, String justificativa, Map<String, Object> detalhes) {
        if (ator.ehGestor()) {
            detalhes.put("emNomeDoMotorista", true);
            detalhes.put("justificativa", justificativa.strip());
        }
    }

    private void auditar(UsuarioAutenticado ator, Viagem v, String operacao, Map<String, Object> depois,
                         String justificativa) {
        var registro = Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "VIAGEM", v.getId(), operacao)
            .comAntesEDepois(null, depois);
        auditoria.registrar(ator.ehGestor() ? registro.comJustificativa(justificativa.strip()) : registro);
    }

    static Map<String, Object> detalhes(Object... pares) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < pares.length; i += 2) {
            if (pares[i + 1] != null) {
                m.put((String) pares[i], pares[i + 1]);
            }
        }
        return m;
    }
}
