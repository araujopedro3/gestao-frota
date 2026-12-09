package br.com.gestaofrota.viagens.aplicacao;

import br.com.gestaofrota.auditoria.aplicacao.Auditoria;
import br.com.gestaofrota.compartilhado.aplicacao.CamposComBase;
import br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes;
import br.com.gestaofrota.compartilhado.dominio.Dinheiro;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.frota.aplicacao.CaminhoesParaViagens;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import br.com.gestaofrota.usuarios.aplicacao.UsuariosParaOutrosModulos;
import br.com.gestaofrota.viagens.dominio.RegistroKm;
import br.com.gestaofrota.viagens.dominio.RegistroKmRepositorio;
import br.com.gestaofrota.viagens.dominio.Viagem;
import br.com.gestaofrota.viagens.dominio.ViagemRepositorio;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Criação, edição, cancelamento e correções de viagem pelo gestor (§4.3, §8). */
@Service
public class GestaoDeViagens {

    public record NovaViagem(UUID id, UUID motoristaId, UUID caminhaoId, Viagem.DadosOperacionais dados,
                             BigDecimal valorFrete) {
    }

    /**
     * Edição parcial (PATCH). Grupo nulo = não mexe. {@code versao} é a que a tela leu: se outra pessoa gravou
     * antes, a resposta é 409 e a tela recarrega (API.md §1.2).
     */
    public record Edicao(long versao, Viagem.DadosOperacionais dados, BigDecimal valorFrete, UUID motoristaId,
                         UUID caminhaoId, LocalDate dataSaida, LocalDate dataChegada, String justificativa) {
    }

    private final ViagemRepositorio viagens;
    private final RegistroKmRepositorio registrosKm;
    private final CaminhoesParaViagens caminhoes;
    private final UsuariosParaOutrosModulos usuarios;
    private final RegrasFinanceirasDaViagem financeiro;
    private final HistoricoDeViagens historico;
    private final Auditoria auditoria;
    private final RegistroDeAlteracoes alteracoes;
    private final ConsultaDeViagens consulta;
    private final ExecucaoDeViagens execucao;
    private final org.springframework.context.ApplicationEventPublisher eventos;
    private final Clock relogio;

    GestaoDeViagens(ViagemRepositorio viagens, RegistroKmRepositorio registrosKm, CaminhoesParaViagens caminhoes,
                    UsuariosParaOutrosModulos usuarios, RegrasFinanceirasDaViagem financeiro,
                    HistoricoDeViagens historico, Auditoria auditoria, RegistroDeAlteracoes alteracoes,
                    ConsultaDeViagens consulta, ExecucaoDeViagens execucao,
                    org.springframework.context.ApplicationEventPublisher eventos, Clock relogio) {
        this.viagens = viagens;
        this.registrosKm = registrosKm;
        this.caminhoes = caminhoes;
        this.usuarios = usuarios;
        this.financeiro = financeiro;
        this.historico = historico;
        this.auditoria = auditoria;
        this.alteracoes = alteracoes;
        this.consulta = consulta;
        this.execucao = execucao;
        this.eventos = eventos;
        this.relogio = relogio;
    }

    @Transactional
    public Resultado<ConsultaDeViagens.ViagemParaGestor> criar(UsuarioAutenticado ator, NovaViagem n) {
        ator.exigirGestor();
        UUID id = n.id() != null ? n.id() : UUID.randomUUID();
        if (viagens.existsById(id)) {
            throw ErroAplicacao.conflito("ID_JA_USADO", "Já existe uma viagem com este identificador.");
        }
        usuarios.exigirMotoristaAtivo(n.motoristaId());                     // V7
        var caminhao = caminhoes.reservarAtivo(n.caminhaoId());             // V6 / C4
        Instant agora = relogio.instant();
        Viagem v = Viagem.planejar(id, n.motoristaId(), n.caminhaoId(), n.dados(), n.valorFrete(), ator.usuarioId(),
            agora);
        execucao.gravar(v);

        List<String> avisos = new ArrayList<>();
        historico.registrar(v.getId(), v.getMotoristaId(), HistoricoDeViagens.Evento.CRIADA,
            ExecucaoDeViagens.detalhes("origem", v.getOrigem(), "destino", v.getDestino()), ator.usuarioId(),
            ator.dispositivoId());
        avisarPeso(ator, v, caminhao.capacidadeKg(), avisos);
        auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "VIAGEM", v.getId(),
            "CRIACAO").comAntesEDepois(null, retrato(v)));
        alteracoes.registrar(RegistroDeAlteracoes.Entidade.VIAGEM, v.getId(), v.getMotoristaId());
        eventos.publishEvent(new ViagemMudouDeEtapa(v.getId(), ViagemMudouDeEtapa.Etapa.CRIADA, v.getMotoristaId(),
            ator.usuarioId()));
        return new Resultado<>(gestor(ator, v), avisos);
    }

    /**
     * Criação vinda da sincronização (gestor offline): campos em texto, no formato da API. O ID é o que o aparelho
     * gerou, para as próximas operações offline (despesas, recebimentos) já apontarem para esta viagem.
     */
    @Transactional
    public Resultado<ConsultaDeViagens.ViagemParaGestor> criarDeTexto(UsuarioAutenticado ator, UUID id,
                                                                     Map<String, String> c) {
        Viagem.DadosOperacionais dados = dadosDeTexto(c);
        String motorista = c.get("motoristaId");
        String caminhao = c.get("caminhaoId");
        if (motorista == null || caminhao == null) {
            throw ErroAplicacao.dadosInvalidos("DADOS_INCOMPLETOS", "Informe o motorista e o caminhão.");
        }
        return criar(ator, new NovaViagem(id, uuidDoCampo(motorista, "motoristaId"), uuidDoCampo(caminhao, "caminhaoId"),
            dados, Dinheiro.ler(c.get("valorFrete"), "frete")));
    }

    @Transactional
    public Resultado<ConsultaDeViagens.ViagemParaGestor> editar(UsuarioAutenticado ator, UUID id, Edicao e) {
        ator.exigirGestor();
        Viagem v = bloquear(id);
        if (v.getVersao() != e.versao()) {
            throw ErroAplicacao.conflito("VERSAO_DESATUALIZADA",
                "Outra pessoa alterou esta viagem. Recarregue para ver a versão atual.");
        }
        Instant agora = relogio.instant();
        UUID gestor = ator.usuarioId();
        Map<String, Object> antes = retrato(v);
        List<String> avisos = new ArrayList<>();
        UUID motoristaAnterior = null;

        if (e.dados() != null && !e.dados().equals(v.dados())) {
            v.editarDados(e.dados(), gestor, agora);
            evento(ator, v, HistoricoDeViagens.Evento.DADOS_ALTERADOS, Map.of());
            avisarPeso(ator, v, caminhoes.buscar(v.getCaminhaoId()).capacidadeKg(), avisos);
        }
        if (e.valorFrete() != null && e.valorFrete().compareTo(v.getValorFrete()) != 0) {
            // R5: com a linha da viagem bloqueada, soma os recebimentos e recusa frete menor que o recebido.
            financeiro.exigirFreteNaoMenorQueRecebido(v.getId(), e.valorFrete());
            BigDecimal anterior = v.getValorFrete();
            v.alterarFrete(e.valorFrete(), gestor, agora);
            evento(ator, v, HistoricoDeViagens.Evento.FRETE_ALTERADO,
                Map.of("de", anterior.toPlainString(), "para", e.valorFrete().toPlainString()));
        }
        if (e.motoristaId() != null && !e.motoristaId().equals(v.getMotoristaId())) {
            usuarios.exigirMotoristaAtivo(e.motoristaId());
            if (v.getStatus() == Viagem.Status.EM_ANDAMENTO
                && viagens.existsByMotoristaIdAndStatus(e.motoristaId(), Viagem.Status.EM_ANDAMENTO)) {
                throw ExecucaoDeViagens.motoristaEmViagem();
            }
            motoristaAnterior = v.getMotoristaId();
            v.trocarMotorista(e.motoristaId(), e.justificativa(), gestor, agora);
            evento(ator, v, HistoricoDeViagens.Evento.MOTORISTA_ALTERADO, comJustificativa(e.justificativa()));
        }
        if (e.caminhaoId() != null && !e.caminhaoId().equals(v.getCaminhaoId())) {
            var novo = caminhoes.reservarAtivo(e.caminhaoId());             // C4
            if (v.getStatus() == Viagem.Status.EM_ANDAMENTO
                && viagens.existsByCaminhaoIdAndStatus(e.caminhaoId(), Viagem.Status.EM_ANDAMENTO)) {
                throw ExecucaoDeViagens.caminhaoEmUso();
            }
            v.trocarCaminhao(e.caminhaoId(), e.justificativa(), gestor, agora);
            evento(ator, v, HistoricoDeViagens.Evento.CAMINHAO_ALTERADO, comJustificativa(e.justificativa()));
            avisarPeso(ator, v, novo.capacidadeKg(), avisos);
        }
        boolean mudaSaida = e.dataSaida() != null && !e.dataSaida().equals(v.getDataSaida());
        boolean mudaChegada = e.dataChegada() != null && !e.dataChegada().equals(v.getDataChegada());
        if (mudaSaida || mudaChegada) {
            v.corrigirDatas(mudaSaida ? e.dataSaida() : null, mudaChegada ? e.dataChegada() : null, e.justificativa(),
                gestor, agora);
            Map<String, Object> d = comJustificativa(e.justificativa());
            d.put("dataSaida", String.valueOf(v.getDataSaida()));
            d.put("dataChegada", String.valueOf(v.getDataChegada()));
            evento(ator, v, HistoricoDeViagens.Evento.DADOS_ALTERADOS, d);
        }

        execucao.gravar(v);
        Map<String, Object> depois = retrato(v);
        if (!depois.equals(antes)) {
            var registro = Auditoria.Registro.de(gestor, ator.dispositivoId(), "VIAGEM", v.getId(), "EDICAO")
                .comAntesEDepois(antes, depois);
            auditoria.registrar(e.justificativa() == null ? registro : registro.comJustificativa(e.justificativa()));
            alteracoes.registrar(RegistroDeAlteracoes.Entidade.VIAGEM, v.getId(), v.getMotoristaId(),
                motoristaAnterior);
        }
        if (motoristaAnterior != null) {
            eventos.publishEvent(new MotoristaDaViagemTrocado(v.getId(), v.getMotoristaId(), motoristaAnterior));
        }
        return new Resultado<>(gestor(ator, v), avisos);
    }

    /** V12 e D-023. Despesas e recebimentos já lançados ficam como estão (§8.6). */
    @Transactional
    public Resultado<ConsultaDeViagens.ViagemParaGestor> cancelar(UsuarioAutenticado ator, UUID id, String motivo) {
        ator.exigirGestor();
        Viagem v = bloquear(id);
        Viagem.Status antes = v.getStatus();
        v.cancelar(motivo, ator.usuarioId(), relogio.instant());
        execucao.gravar(v);
        historico.registrar(v.getId(), v.getMotoristaId(), HistoricoDeViagens.Evento.CANCELADA,
            Map.of("motivo", v.getMotivoCancelamento()), ator.usuarioId(), ator.dispositivoId());
        auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "VIAGEM", v.getId(),
                "CANCELAMENTO").comAntesEDepois(Map.of("status", antes), Map.of("status", v.getStatus()))
            .comJustificativa(v.getMotivoCancelamento()));
        alteracoes.registrar(RegistroDeAlteracoes.Entidade.VIAGEM, v.getId(), v.getMotoristaId());
        return new Resultado<>(gestor(ator, v), List.of());
    }

    /**
     * K4: corrige o KM da viagem com justificativa, grava um registro CORRECAO e fecha os alertas abertos da viagem.
     * Se o KM final corrigido era a origem do "último KM conhecido" do caminhão, ele acompanha a correção (K5).
     */
    @Transactional
    public Resultado<ConsultaDeViagens.ViagemParaGestor> corrigirKm(UsuarioAutenticado ator, UUID id,
                                                                    Integer kmInicial, Integer kmFinal,
                                                                    String justificativa) {
        ator.exigirGestor();
        if (kmInicial == null && kmFinal == null) {
            throw ErroAplicacao.dadosInvalidos("NADA_A_CORRIGIR", "Informe o KM inicial, o final ou os dois.");
        }
        Viagem v = bloquear(id);
        Instant agora = relogio.instant();
        Integer finalAntes = v.getKmFinal();
        Map<String, Object> antes = ExecucaoDeViagens.detalhes("kmInicial", v.getKmInicial(), "kmFinal", finalAntes);
        v.corrigirKm(kmInicial, kmFinal, justificativa, ator.usuarioId(), agora);
        if (kmInicial != null) {
            registrosKm.save(RegistroKm.correcao(v.getCaminhaoId(), v.getId(), kmInicial, justificativa.strip(),
                ator.usuarioId(), ator.dispositivoId(), agora));
        }
        if (kmFinal != null) {
            registrosKm.save(RegistroKm.correcao(v.getCaminhaoId(), v.getId(), kmFinal, justificativa.strip(),
                ator.usuarioId(), ator.dispositivoId(), agora));
            Integer conhecida = caminhoes.buscar(v.getCaminhaoId()).ultimaKmConhecida();
            if (Objects.equals(conhecida, finalAntes)) {
                caminhoes.corrigirKm(v.getCaminhaoId(), kmFinal, ator.usuarioId());
            }
        }
        registrosKm.findByViagemIdAndSituacaoAlerta(v.getId(), RegistroKm.SituacaoAlerta.ABERTO)
            .forEach(r -> r.marcarCorrigido(ator.usuarioId(), agora));
        execucao.gravar(v);

        Map<String, Object> depois = ExecucaoDeViagens.detalhes("kmInicial", v.getKmInicial(), "kmFinal", v.getKmFinal());
        Map<String, Object> det = new LinkedHashMap<>(depois);
        det.put("justificativa", justificativa.strip());
        historico.registrar(v.getId(), v.getMotoristaId(), HistoricoDeViagens.Evento.KM_CORRIGIDO, det,
            ator.usuarioId(), ator.dispositivoId());
        auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "VIAGEM", v.getId(),
            "CORRECAO_KM").comAntesEDepois(antes, depois).comJustificativa(justificativa.strip()));
        alteracoes.registrar(RegistroDeAlteracoes.Entidade.VIAGEM, v.getId(), v.getMotoristaId());
        return new Resultado<>(gestor(ator, v), List.of());
    }

    // ------------------------------------------------------------------ edição por campos (Fase 6, §6.1)

    /** Campos que o gestor pode mudar com valor-base (ALTERAR_VIAGEM e resolução de conflitos). */
    /** Os campos de {@link Viagem.DadosOperacionais}, no formato de texto da API (Fase 10: detalhes e valores). */
    private static final Set<String> CAMPOS_DOS_DADOS = Set.of("cliente", "origem", "destino", "carga", "pesoKg",
        "observacoes", "coletaLocal", "coletaEndereco", "coletaInfo", "entregaLocal", "entregaEndereco", "entregaInfo",
        "dataPrevistaEntrega", "valorCarga", "outrosValores", "outrosValoresDescricao");
    public static final Set<String> CAMPOS = java.util.stream.Stream.concat(CAMPOS_DOS_DADOS.stream(),
            Stream.of("valorFrete", "motoristaId", "caminhaoId", "dataSaida", "dataChegada", "kmInicial", "kmFinal"))
        .collect(java.util.stream.Collectors.toUnmodifiableSet());
    private static final Set<String> NUMERICOS = Set.of("pesoKg", "valorFrete", "kmInicial", "kmFinal", "valorCarga",
        "outrosValores");

    /** Texto (API e fila) → dados da viagem. Campo ausente = vazio. */
    public static Viagem.DadosOperacionais dadosDeTexto(Map<String, String> c) {
        String prevista = c.get("dataPrevistaEntrega");
        return new Viagem.DadosOperacionais(c.get("cliente"), c.get("origem"), c.get("destino"), c.get("carga"),
            Dinheiro.lerOpcional(c.get("pesoKg"), "peso"), c.get("observacoes"),
            new Viagem.Detalhes(c.get("coletaLocal"), c.get("coletaEndereco"), c.get("coletaInfo"), c.get("entregaLocal"),
                c.get("entregaEndereco"), c.get("entregaInfo"),
                prevista == null || prevista.isBlank() ? null : dataDoCampo(prevista.strip())),
            new Viagem.ValoresDaCarga(Dinheiro.lerOpcional(c.get("valorCarga"), "valor da carga"),
                Dinheiro.lerOpcional(c.get("outrosValores"), "outros valores"), c.get("outrosValoresDescricao")));
    }

    /**
     * "Origem → destino", ou vazio se a viagem não existe. Não lança erro de propósito: quem chama dentro de outra
     * transação não pode "engolir" uma exceção deste método, porque o Spring já teria marcado a transação inteira
     * para ser desfeita (UnexpectedRollbackException).
     */
    @Transactional(readOnly = true)
    public java.util.Optional<String> trajeto(UUID id) {
        return viagens.findById(id).map(v -> v.getOrigem() + " → " + v.getDestino());
    }

    /** Valores atuais dos campos, em texto no formato da API (o mesmo do valor-base que o aparelho manda). */
    @Transactional(readOnly = true)
    public Map<String, String> valoresDosCampos(UUID id) {
        return comoTexto(viagens.findById(id).orElseThrow(() -> ErroAplicacao.naoEncontrado("Viagem não encontrada.")));
    }

    /**
     * Aplica os campos cujo valor-base confere e devolve os demais como conflito, sem gravar nada neles. Os campos
     * aplicados passam pelas MESMAS regras da edição pela tela ({@link #editar} e {@link #corrigirKm}): o frete
     * continua sem poder ficar abaixo do recebido (R5), e isso é recusa, não conflito.
     */
    @Transactional
    public CamposComBase.ResultadoPorCampos editarPorCampos(UsuarioAutenticado ator, UUID id,
                                                           Map<String, CamposComBase.Campo> campos,
                                                           String justificativa) {
        ator.exigirGestor();
        if (campos == null || campos.isEmpty()) {
            throw ErroAplicacao.dadosInvalidos("NADA_A_CORRIGIR", "Nenhum campo para alterar.");
        }
        for (String nome : campos.keySet()) {
            if (!CAMPOS.contains(nome)) {
                throw ErroAplicacao.dadosInvalidos("CAMPO_DESCONHECIDO", "Campo desconhecido: " + nome + ".");
            }
        }
        Viagem v = bloquear(id);
        UUID alteradoPor = v.getAtualizadoPor();
        Instant alteradoEm = v.getAtualizadoEm();
        var combinacao = CamposComBase.combinar(comoTexto(v), campos, NUMERICOS);
        Map<String, String> a = combinacao.aplicar();
        List<String> avisos = new ArrayList<>();

        boolean mudaDados = a.keySet().stream().anyMatch(CAMPOS_DOS_DADOS::contains);
        Map<String, String> combinados = new LinkedHashMap<>(comoTexto(v));
        combinados.putAll(a);
        Viagem.DadosOperacionais dados = !mudaDados ? null : dadosDeTexto(combinados);
        BigDecimal frete = a.containsKey("valorFrete") ? Dinheiro.ler(a.get("valorFrete"), "frete") : null;
        UUID motorista = a.containsKey("motoristaId") ? uuidDoCampo(a.get("motoristaId"), "motoristaId") : null;
        UUID caminhao = a.containsKey("caminhaoId") ? uuidDoCampo(a.get("caminhaoId"), "caminhaoId") : null;
        LocalDate saida = a.containsKey("dataSaida") ? dataDoCampo(a.get("dataSaida")) : null;
        LocalDate chegada = a.containsKey("dataChegada") ? dataDoCampo(a.get("dataChegada")) : null;
        if (dados != null || frete != null || motorista != null || caminhao != null || saida != null
            || chegada != null) {
            avisos.addAll(editar(ator, id, new Edicao(v.getVersao(), dados, frete, motorista, caminhao, saida, chegada,
                justificativa)).avisos());
        }
        Integer kmInicial = a.containsKey("kmInicial") ? kmDoCampo(a.get("kmInicial")) : null;
        Integer kmFinal = a.containsKey("kmFinal") ? kmDoCampo(a.get("kmFinal")) : null;
        if (kmInicial != null || kmFinal != null) {
            if (justificativa == null || justificativa.strip().length() < 5) {
                throw ErroAplicacao.dadosInvalidos("JUSTIFICATIVA_OBRIGATORIA",
                    "Para corrigir o KM, informe a justificativa (pelo menos 5 caracteres).");
            }
            corrigirKm(ator, id, kmInicial, kmFinal, justificativa);
        }
        return new CamposComBase.ResultadoPorCampos(combinacao.aplicados(), combinacao.conflitos(), avisos,
            alteradoPor, alteradoEm);
    }

    private static Map<String, String> comoTexto(Viagem v) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("cliente", v.getCliente());
        m.put("origem", v.getOrigem());
        m.put("destino", v.getDestino());
        m.put("carga", v.getCarga());
        m.put("pesoKg", Dinheiro.texto(v.getPesoKg()));
        m.put("observacoes", v.getObservacoes());
        detalhesComoTexto(v, m);
        m.put("valorFrete", Dinheiro.texto(v.getValorFrete()));
        m.put("motoristaId", v.getMotoristaId().toString());
        m.put("caminhaoId", v.getCaminhaoId().toString());
        m.put("dataSaida", v.getDataSaida() == null ? null : v.getDataSaida().toString());
        m.put("dataChegada", v.getDataChegada() == null ? null : v.getDataChegada().toString());
        m.put("kmInicial", v.getKmInicial() == null ? null : v.getKmInicial().toString());
        m.put("kmFinal", v.getKmFinal() == null ? null : v.getKmFinal().toString());
        return m;
    }

    private static UUID uuidDoCampo(String t, String campo) {
        try {
            return UUID.fromString(t);
        } catch (RuntimeException e) {
            throw ErroAplicacao.dadosInvalidos("OPERACAO_INVALIDA", "Identificador inválido em " + campo + ".");
        }
    }

    private static LocalDate dataDoCampo(String t) {
        try {
            return LocalDate.parse(t);
        } catch (RuntimeException e) {
            throw ErroAplicacao.dadosInvalidos("DATA_INVALIDA", "Data inválida: " + t + ".");
        }
    }

    private static Integer kmDoCampo(String t) {
        try {
            return Integer.valueOf(t);
        } catch (RuntimeException e) {
            throw ErroAplicacao.dadosInvalidos("KM_INVALIDO", "KM inválido: " + t + ".");
        }
    }

    // ------------------------------------------------------------------ apoio

    /** V3: peso acima da capacidade é só aviso, registrado no histórico. */
    private void avisarPeso(UsuarioAutenticado ator, Viagem v, BigDecimal capacidade, List<String> avisos) {
        if (v.getPesoKg() != null && v.getPesoKg().compareTo(capacidade) > 0) {
            avisos.add("PESO_ACIMA_DA_CAPACIDADE");
            evento(ator, v, HistoricoDeViagens.Evento.AVISO, Map.of("aviso", "PESO_ACIMA_DA_CAPACIDADE",
                "pesoKg", v.getPesoKg().toPlainString(), "capacidadeKg", capacidade.toPlainString()));
        }
    }

    private void evento(UsuarioAutenticado ator, Viagem v, HistoricoDeViagens.Evento evento, Map<String, ?> detalhes) {
        historico.registrar(v.getId(), v.getMotoristaId(), evento, detalhes, ator.usuarioId(), ator.dispositivoId());
    }

    private static Map<String, Object> comJustificativa(String justificativa) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (justificativa != null && !justificativa.isBlank()) {
            m.put("justificativa", justificativa.strip());
        }
        return m;
    }

    private Viagem bloquear(UUID id) {
        return viagens.bloquear(id).orElseThrow(() -> ErroAplicacao.naoEncontrado("Viagem não encontrada."));
    }

    private ConsultaDeViagens.ViagemParaGestor gestor(UsuarioAutenticado ator, Viagem v) {
        return (ConsultaDeViagens.ViagemParaGestor) consulta.paraQuem(ator, v);
    }

    private static Map<String, Object> retrato(Viagem v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", v.getStatus().name());
        m.put("motoristaId", v.getMotoristaId().toString());
        m.put("caminhaoId", v.getCaminhaoId().toString());
        m.put("cliente", v.getCliente());
        m.put("origem", v.getOrigem());
        m.put("destino", v.getDestino());
        m.put("carga", v.getCarga());
        m.put("pesoKg", v.getPesoKg() == null ? null : v.getPesoKg().toPlainString());
        m.put("valorFrete", v.getValorFrete().toPlainString());
        m.put("dataSaida", v.getDataSaida() == null ? null : v.getDataSaida().toString());
        m.put("dataChegada", v.getDataChegada() == null ? null : v.getDataChegada().toString());
        m.put("observacoes", v.getObservacoes());
        detalhesComoTexto(v, m);
        return m;
    }

    private static void detalhesComoTexto(Viagem v, Map<String, ? super String> m) {
        Viagem.Detalhes d = v.getDetalhes();
        m.put("coletaLocal", d.coletaLocal());
        m.put("coletaEndereco", d.coletaEndereco());
        m.put("coletaInfo", d.coletaInfo());
        m.put("entregaLocal", d.entregaLocal());
        m.put("entregaEndereco", d.entregaEndereco());
        m.put("entregaInfo", d.entregaInfo());
        m.put("dataPrevistaEntrega", d.dataPrevistaEntrega() == null ? null : d.dataPrevistaEntrega().toString());
        Viagem.ValoresDaCarga x = v.getValores();
        m.put("valorCarga", Dinheiro.texto(x.valorCarga()));
        m.put("outrosValores", Dinheiro.texto(x.outrosValores()));
        m.put("outrosValoresDescricao", x.outrosValoresDescricao());
    }
}
