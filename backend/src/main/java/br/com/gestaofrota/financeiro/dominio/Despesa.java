package br.com.gestaofrota.financeiro.dominio;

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

/** Despesa de uma viagem (§7.4, regras DS1–DS8). Corrigir altera com auditoria; cancelar marca; apagar, nunca. */
@Entity
@Table(name = "despesas")
public class Despesa extends EntidadeComIdAtribuido {

    public enum Categoria {
        COMBUSTIVEL, PEDAGIO, ALIMENTACAO, HOSPEDAGEM, MANUTENCAO, CHAPA, MULTA, OUTROS,
        /** Fase 10 (V7): "Troca de peças" e "Reparos". Códigos curtos: a coluna tem 12 caracteres. */
        TROCA_PECAS, REPARO
    }

    /** {@code responsavelId}: só em multa (Fase 10, V7); em outra categoria é descartado. */
    public record Dados(Categoria categoria, BigDecimal valor, BigDecimal litros, LocalDate data, String descricao,
                        UUID responsavelId) {

        public Dados(Categoria categoria, BigDecimal valor, BigDecimal litros, LocalDate data, String descricao) {
            this(categoria, valor, litros, data, descricao, null);
        }

        public Dados comResponsavel(UUID responsavel) {
            return new Dados(categoria, valor, litros, data, descricao, responsavel);
        }
    }

    @Column(name = "viagem_id", nullable = false)
    private UUID viagemId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Categoria categoria;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal valor;

    @Column(precision = 10, scale = 3)
    private BigDecimal litros;

    @Column(nullable = false)
    private LocalDate data;

    @Column(length = 500)
    private String descricao;

    /** Fase 10 (V7): quem responde pela multa. Só em MULTA (CHECK no banco). */
    @Column(name = "responsavel_id")
    private UUID responsavelId;

    @Column(name = "ocorrido_em")
    private Instant ocorridoEm;

    @Column(name = "criado_em", nullable = false)
    private Instant criadoEm;

    @Column(name = "criado_por", nullable = false)
    private UUID criadoPor;

    @Column(name = "atualizado_em", nullable = false)
    private Instant atualizadoEm;

    @Column(name = "atualizado_por")
    private UUID atualizadoPor;

    @Column(name = "cancelado_em")
    private Instant canceladoEm;

    @Column(name = "cancelado_por")
    private UUID canceladoPor;

    @Column(name = "motivo_cancelamento", length = 500)
    private String motivoCancelamento;

    @Version
    private long versao;

    protected Despesa() {
    }

    public Despesa(UUID id, UUID viagemId, Dados dados, Instant ocorridoEm, UUID quem, Instant agora) {
        super(id);
        this.viagemId = viagemId;
        aplicar(dados);
        this.ocorridoEm = ocorridoEm;
        this.criadoEm = agora;
        this.criadoPor = quem;
        this.atualizadoEm = agora;
        this.atualizadoPor = quem;
    }

    public void corrigir(Dados dados, UUID quem, Instant agora) {
        exigirValida();
        aplicar(dados);
        this.atualizadoPor = quem;
        this.atualizadoEm = agora;
    }

    public void cancelar(String motivo, UUID quem, Instant agora) {
        exigirValida();
        if (motivo == null || motivo.strip().length() < 5) {
            throw ErroAplicacao.dadosInvalidos("JUSTIFICATIVA_OBRIGATORIA",
                "Informe o motivo do cancelamento (pelo menos 5 caracteres).");
        }
        this.motivoCancelamento = motivo.strip();
        this.canceladoPor = quem;
        this.canceladoEm = agora;
        this.atualizadoPor = quem;
        this.atualizadoEm = agora;
    }

    private void exigirValida() {
        if (canceladoEm != null) {
            throw ErroAplicacao.regra("DESPESA_CANCELADA", "Esta despesa já foi cancelada.");
        }
    }

    private void aplicar(Dados d) {
        if (d.categoria() == null) {
            throw ErroAplicacao.dadosInvalidos("CATEGORIA_OBRIGATORIA", "Escolha a categoria da despesa.");
        }
        if (d.valor() == null || d.valor().signum() <= 0) {                                   // DS1
            throw ErroAplicacao.dadosInvalidos("VALOR_INVALIDO", "O valor da despesa precisa ser maior que zero.");
        }
        if (d.litros() != null && (d.categoria() != Categoria.COMBUSTIVEL || d.litros().signum() <= 0)) {   // DS3
            throw ErroAplicacao.dadosInvalidos("LITROS_INVALIDOS",
                "Litros só valem para combustível e precisam ser maiores que zero.");
        }
        if (d.data() == null) {
            throw ErroAplicacao.dadosInvalidos("DATA_OBRIGATORIA", "Informe a data da despesa.");
        }
        String desc = d.descricao() == null || d.descricao().isBlank() ? null : d.descricao().strip();
        if (desc != null && desc.length() > 500) {
            throw ErroAplicacao.dadosInvalidos("TEXTO_LONGO", "Encurte a descrição (até 500 caracteres).");
        }
        this.categoria = d.categoria();
        this.valor = d.valor();
        this.litros = d.litros();
        this.data = d.data();
        this.descricao = desc;
        // Responsável só existe em multa: ao mudar a categoria, ele sai junto (a auditoria registra o antes).
        this.responsavelId = d.categoria() == Categoria.MULTA ? d.responsavelId() : null;
    }

    /** Fase 10: a despesa aparece para este motorista? Lançada por ele, ou multa em que ele é o responsável. */
    public boolean visivelPara(UUID motoristaId) {
        return criadoPor.equals(motoristaId) || (categoria == Categoria.MULTA && motoristaId.equals(responsavelId));
    }

    public boolean valida() { return canceladoEm == null; }
    public UUID getViagemId() { return viagemId; }
    public Categoria getCategoria() { return categoria; }
    public BigDecimal getValor() { return valor; }
    public BigDecimal getLitros() { return litros; }
    public LocalDate getData() { return data; }
    public String getDescricao() { return descricao; }
    public UUID getResponsavelId() { return responsavelId; }
    public Instant getOcorridoEm() { return ocorridoEm; }
    public UUID getCriadoPor() { return criadoPor; }
    public Instant getCriadoEm() { return criadoEm; }
    public String getMotivoCancelamento() { return motivoCancelamento; }
    public long getVersao() { return versao; }
    public UUID getAtualizadoPor() { return atualizadoPor; }
    public Instant getAtualizadoEm() { return atualizadoEm; }

    public Dados dados() {
        return new Dados(categoria, valor, litros, data, descricao, responsavelId);
    }
}
