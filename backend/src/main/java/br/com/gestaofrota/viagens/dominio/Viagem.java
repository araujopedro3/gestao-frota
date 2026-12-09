package br.com.gestaofrota.viagens.dominio;

import br.com.gestaofrota.compartilhado.dominio.EntidadeComIdAtribuido;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Viagem (§7.3) e a sua máquina de estados (docs/REGRAS-NEGOCIO.md §4):
 *
 * <pre>
 * PLANEJADA ──iniciar──► EM_ANDAMENTO ──finalizar──► CONCLUIDA
 *     └──────cancelar──────────┴──────► CANCELADA        (CONCLUIDA e CANCELADA são finais; D-023)
 * </pre>
 *
 * Toda regra de transição mora aqui. O caso de uso (online agora, offline na Fase 5) só chama estes métodos.
 */
@Entity
@Table(name = "viagens")
public class Viagem extends EntidadeComIdAtribuido {

    public enum Status {
        PLANEJADA, EM_ANDAMENTO, CONCLUIDA, CANCELADA
    }

    /** Campos operacionais que o gestor edita (§4.3) e que o motorista também enxerga. */
    public record DadosOperacionais(String cliente, String origem, String destino, String carga, BigDecimal pesoKg,
                                    String observacoes) {
    }

    private static final int MINIMO_JUSTIFICATIVA = 5;

    @Column(name = "motorista_id", nullable = false)
    private UUID motoristaId;

    @Column(name = "caminhao_id", nullable = false)
    private UUID caminhaoId;

    @Column(nullable = false, length = 120)
    private String cliente;

    @Column(nullable = false, length = 120)
    private String origem;

    @Column(nullable = false, length = 120)
    private String destino;

    @Column(length = 120)
    private String carga;

    @Column(name = "peso_kg", precision = 12, scale = 2)
    private BigDecimal pesoKg;

    @Column(name = "valor_frete", nullable = false, precision = 15, scale = 2)
    private BigDecimal valorFrete;

    @Column(name = "km_inicial")
    private Integer kmInicial;

    @Column(name = "km_final")
    private Integer kmFinal;

    @Column(name = "data_saida")
    private LocalDate dataSaida;

    @Column(name = "data_chegada")
    private LocalDate dataChegada;

    @Column(name = "iniciado_em")
    private Instant iniciadoEm;

    @Column(name = "finalizado_em")
    private Instant finalizadoEm;

    @Column(name = "iniciado_em_dispositivo")
    private Instant iniciadoEmDispositivo;

    @Column(name = "finalizado_em_dispositivo")
    private Instant finalizadoEmDispositivo;

    @Column(name = "iniciado_por")
    private UUID iniciadoPor;

    @Column(name = "finalizado_por")
    private UUID finalizadoPor;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Status status;

    @Column(length = 1000)
    private String observacoes;

    /** Fase 10 (V6): o que quem finalizou escreveu ao finalizar. Separada de {@code observacoes}, que é do gestor. */
    @Column(name = "observacoes_finalizacao", length = 1000)
    private String observacoesFinalizacao;

    @Column(name = "motivo_cancelamento", length = 500)
    private String motivoCancelamento;

    @Column(name = "cancelado_por")
    private UUID canceladoPor;

    @Column(name = "cancelado_em")
    private Instant canceladoEm;

    @Version
    private long versao;

    @Column(name = "criado_em", nullable = false)
    private Instant criadoEm;

    @Column(name = "atualizado_em", nullable = false)
    private Instant atualizadoEm;

    @Column(name = "criado_por")
    private UUID criadoPor;

    @Column(name = "atualizado_por")
    private UUID atualizadoPor;

    protected Viagem() {
    }

    private Viagem(UUID id) {
        super(id);
    }

    public static Viagem planejar(UUID id, UUID motoristaId, UUID caminhaoId, DadosOperacionais dados,
                                  BigDecimal frete, UUID gestorId, Instant agora) {
        Viagem v = new Viagem(id);
        v.motoristaId = motoristaId;
        v.caminhaoId = caminhaoId;
        v.status = Status.PLANEJADA;
        v.aplicar(dados);
        v.definirFrete(frete);
        v.criadoEm = agora;
        v.criadoPor = gestorId;
        v.tocar(gestorId, agora);
        return v;
    }

    // ------------------------------------------------------------------ edição pelo gestor (§4.3)

    public void editarDados(DadosOperacionais dados, UUID gestorId, Instant agora) {
        exigirNaoCancelada();
        aplicar(dados);
        tocar(gestorId, agora);
    }

    /** O limite "frete ≥ recebido" (V14/R5) é conferido fora daqui, pelo módulo financeiro, com a linha bloqueada. */
    public void alterarFrete(BigDecimal frete, UUID gestorId, Instant agora) {
        exigirNaoCancelada();
        definirFrete(frete);
        tocar(gestorId, agora);
    }

    public void trocarMotorista(UUID novo, String justificativa, UUID gestorId, Instant agora) {
        exigirTrocaPermitida("o motorista", justificativa);
        motoristaId = novo;
        tocar(gestorId, agora);
    }

    public void trocarCaminhao(UUID novo, String justificativa, UUID gestorId, Instant agora) {
        exigirTrocaPermitida("o caminhão", justificativa);
        caminhaoId = novo;
        tocar(gestorId, agora);
    }

    // ------------------------------------------------------------------ transições de estado

    /** V13: iniciar exige KM inicial e data de saída. {@code quem} é o motorista ou o gestor em nome dele (D-011). */
    public void iniciar(int km, LocalDate data, UUID quem, Instant agora, Instant noAparelho) {
        if (status != Status.PLANEJADA) {
            throw ErroAplicacao.regra("TRANSICAO_INVALIDA", "Só uma viagem planejada pode ser iniciada.");
        }
        exigirKm(km);
        exigirData(data, "a data de saída");
        kmInicial = km;
        dataSaida = data;
        iniciadoEm = agora;
        iniciadoEmDispositivo = noAparelho;
        iniciadoPor = quem;
        status = Status.EM_ANDAMENTO;
        tocar(quem, agora);
    }

    /** V1, V2 e V13: KM final ≥ inicial e chegada ≥ saída. */
    public void finalizar(int km, LocalDate data, String observacao, UUID quem, Instant agora, Instant noAparelho) {
        if (status != Status.EM_ANDAMENTO) {
            throw ErroAplicacao.regra("TRANSICAO_INVALIDA", "Só uma viagem em andamento pode ser finalizada.");
        }
        exigirKm(km);
        exigirData(data, "a data de chegada");
        exigirKmFinalValido(kmInicial, km);
        exigirDatasValidas(dataSaida, data);
        String obs = opcional(observacao, "a observação da finalização", 1000);
        kmFinal = km;
        observacoesFinalizacao = obs;
        dataChegada = data;
        finalizadoEm = agora;
        finalizadoEmDispositivo = noAparelho;
        finalizadoPor = quem;
        status = Status.CONCLUIDA;
        tocar(quem, agora);
    }

    /** V12 e D-023: só o gestor cancela, com motivo, e apenas viagem planejada ou em andamento. */
    public void cancelar(String motivo, UUID gestorId, Instant agora) {
        if (status != Status.PLANEJADA && status != Status.EM_ANDAMENTO) {
            throw ErroAplicacao.regra("TRANSICAO_INVALIDA", status == Status.CONCLUIDA
                ? "Uma viagem concluída não pode ser cancelada. Corrija os dados com justificativa."
                : "Esta viagem já está cancelada.");
        }
        exigirJustificativa(motivo, "o motivo do cancelamento");
        motivoCancelamento = motivo.strip();
        canceladoPor = gestorId;
        canceladoEm = agora;
        status = Status.CANCELADA;
        tocar(gestorId, agora);
    }

    // ------------------------------------------------------------------ correções (§4.3, K4)

    public void corrigirKm(Integer novoInicial, Integer novoFinal, String justificativa, UUID gestorId, Instant agora) {
        exigirCorrecaoPermitida(justificativa);
        if (novoFinal != null && status != Status.CONCLUIDA) {
            throw ErroAplicacao.regra("TRANSICAO_INVALIDA", "O KM final só existe em viagem concluída.");
        }
        int ini = novoInicial != null ? novoInicial : kmInicial;
        Integer fim = novoFinal != null ? novoFinal : kmFinal;
        exigirKm(ini);
        if (fim != null) {
            exigirKm(fim);
            exigirKmFinalValido(ini, fim);
        }
        kmInicial = ini;
        kmFinal = fim;
        tocar(gestorId, agora);
    }

    public void corrigirDatas(LocalDate novaSaida, LocalDate novaChegada, String justificativa, UUID gestorId,
                              Instant agora) {
        exigirCorrecaoPermitida(justificativa);
        if (novaChegada != null && status != Status.CONCLUIDA) {
            throw ErroAplicacao.regra("TRANSICAO_INVALIDA", "A data de chegada só existe em viagem concluída.");
        }
        LocalDate saida = novaSaida != null ? novaSaida : dataSaida;
        LocalDate chegada = novaChegada != null ? novaChegada : dataChegada;
        exigirDatasValidas(saida, chegada);
        dataSaida = saida;
        dataChegada = chegada;
        tocar(gestorId, agora);
    }

    // ------------------------------------------------------------------ consultas

    public boolean pertenceA(UUID motorista) {
        return motoristaId.equals(motorista);
    }

    /** DS7: a data da despesa está fora do período da viagem? (só gera aviso) */
    public boolean foraDoPeriodo(LocalDate data) {
        return (dataSaida != null && data.isBefore(dataSaida)) || (dataChegada != null && data.isAfter(dataChegada));
    }

    // ------------------------------------------------------------------ apoio

    private void aplicar(DadosOperacionais d) {
        cliente = obrigatorio(d.cliente(), "o cliente", 120);
        origem = obrigatorio(d.origem(), "a origem", 120);
        destino = obrigatorio(d.destino(), "o destino", 120);
        carga = opcional(d.carga(), "a carga", 120);
        observacoes = opcional(d.observacoes(), "as observações", 1000);
        if (d.pesoKg() != null && d.pesoKg().signum() <= 0) {
            throw ErroAplicacao.dadosInvalidos("PESO_INVALIDO", "O peso precisa ser maior que zero.");
        }
        pesoKg = d.pesoKg();
    }

    private void definirFrete(BigDecimal frete) {
        if (frete == null || frete.signum() < 0) {
            throw ErroAplicacao.dadosInvalidos("FRETE_INVALIDO", "O frete não pode ser negativo.");
        }
        valorFrete = frete;
    }

    private void exigirNaoCancelada() {
        if (status == Status.CANCELADA) {
            throw ErroAplicacao.regra("VIAGEM_CANCELADA", "Uma viagem cancelada não pode ser editada.");
        }
    }

    private void exigirTrocaPermitida(String oQue, String justificativa) {
        if (status == Status.EM_ANDAMENTO) {
            exigirJustificativa(justificativa, "a justificativa da troca");
        } else if (status != Status.PLANEJADA) {
            throw ErroAplicacao.regra("TRANSICAO_INVALIDA",
                "Não é possível trocar " + oQue + " de uma viagem concluída ou cancelada.");
        }
    }

    private void exigirCorrecaoPermitida(String justificativa) {
        if (status != Status.EM_ANDAMENTO && status != Status.CONCLUIDA) {
            throw ErroAplicacao.regra("TRANSICAO_INVALIDA",
                "KM e datas só podem ser corrigidos em viagem em andamento ou concluída.");
        }
        exigirJustificativa(justificativa, "a justificativa da correção");
    }

    static void exigirJustificativa(String texto, String oQue) {
        if (texto == null || texto.strip().length() < MINIMO_JUSTIFICATIVA) {
            throw ErroAplicacao.dadosInvalidos("JUSTIFICATIVA_OBRIGATORIA",
                "Informe " + oQue + " (pelo menos " + MINIMO_JUSTIFICATIVA + " caracteres).");
        }
    }

    private static void exigirKm(int km) {
        if (km < 0) {
            throw ErroAplicacao.dadosInvalidos("KM_INVALIDO", "O KM não pode ser negativo.");
        }
    }

    private static void exigirData(LocalDate data, String oQue) {
        if (data == null) {
            throw ErroAplicacao.dadosInvalidos("DATA_OBRIGATORIA", "Informe " + oQue + ".");
        }
    }

    private static void exigirKmFinalValido(int inicial, int fim) {
        if (fim < inicial) {
            throw ErroAplicacao.regra("KM_FINAL_MENOR_QUE_INICIAL",
                "O KM final (" + fim + ") não pode ser menor que o KM inicial (" + inicial + ").");
        }
    }

    private static void exigirDatasValidas(LocalDate saida, LocalDate chegada) {
        if (saida != null && chegada != null && chegada.isBefore(saida)) {
            throw ErroAplicacao.regra("CHEGADA_ANTES_DA_SAIDA", "A data de chegada não pode ser anterior à de saída.");
        }
    }

    private static String obrigatorio(String texto, String oQue, int maximo) {
        if (texto == null || texto.isBlank()) {
            throw ErroAplicacao.dadosInvalidos("CAMPO_OBRIGATORIO", "Informe " + oQue + ".");
        }
        return opcional(texto, oQue, maximo);
    }

    private static String opcional(String texto, String oQue, int maximo) {
        if (texto == null || texto.isBlank()) {
            return null;
        }
        String t = texto.strip();
        if (t.length() > maximo) {
            throw ErroAplicacao.dadosInvalidos("TEXTO_LONGO", "Encurte " + oQue + " (até " + maximo + " caracteres).");
        }
        return t;
    }

    private void tocar(UUID quem, Instant agora) {
        atualizadoPor = quem;
        atualizadoEm = agora;
    }

    // ------------------------------------------------------------------ leitura

    public UUID getMotoristaId() { return motoristaId; }
    public UUID getCaminhaoId() { return caminhaoId; }
    public String getCliente() { return cliente; }
    public String getOrigem() { return origem; }
    public String getDestino() { return destino; }
    public String getCarga() { return carga; }
    public BigDecimal getPesoKg() { return pesoKg; }
    public BigDecimal getValorFrete() { return valorFrete; }
    public Integer getKmInicial() { return kmInicial; }
    public Integer getKmFinal() { return kmFinal; }
    public LocalDate getDataSaida() { return dataSaida; }
    public LocalDate getDataChegada() { return dataChegada; }
    public UUID getIniciadoPor() { return iniciadoPor; }
    public UUID getFinalizadoPor() { return finalizadoPor; }
    public Status getStatus() { return status; }
    public String getObservacoes() { return observacoes; }
    public String getObservacoesFinalizacao() { return observacoesFinalizacao; }
    public String getMotivoCancelamento() { return motivoCancelamento; }
    public Instant getCanceladoEm() { return canceladoEm; }
    public long getVersao() { return versao; }
    public UUID getAtualizadoPor() { return atualizadoPor; }
    public Instant getAtualizadoEm() { return atualizadoEm; }
    public Instant getCriadoEm() { return criadoEm; }

    public DadosOperacionais dados() {
        return new DadosOperacionais(cliente, origem, destino, carga, pesoKg, observacoes);
    }
}
