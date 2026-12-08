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

/** Recebimento do frete (§7.5, regras R1–R6). Só o gestor vê e registra. Errou? Estorna; nunca apaga. */
@Entity
@Table(name = "recebimentos")
public class Recebimento extends EntidadeComIdAtribuido {

    public enum Forma {
        PIX, DINHEIRO, TRANSFERENCIA, BOLETO, CHEQUE, CARTAO, OUTRO
    }

    @Column(name = "viagem_id", nullable = false)
    private UUID viagemId;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal valor;

    @Column(nullable = false)
    private LocalDate data;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 13)
    private Forma forma;

    @Column(length = 500)
    private String descricao;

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

    @Column(name = "motivo_estorno", length = 500)
    private String motivoEstorno;

    @Version
    private long versao;

    protected Recebimento() {
    }

    public Recebimento(UUID id, UUID viagemId, BigDecimal valor, LocalDate data, Forma forma, String descricao,
                       UUID gestorId, Instant agora) {
        super(id);
        if (valor == null || valor.signum() <= 0) {                                             // R1
            throw ErroAplicacao.dadosInvalidos("VALOR_INVALIDO", "O valor recebido precisa ser maior que zero.");
        }
        if (forma == null) {
            throw ErroAplicacao.dadosInvalidos("FORMA_OBRIGATORIA", "Escolha a forma de recebimento.");
        }
        if (data == null) {
            throw ErroAplicacao.dadosInvalidos("DATA_OBRIGATORIA", "Informe a data do recebimento.");
        }
        String desc = descricao == null || descricao.isBlank() ? null : descricao.strip();
        if (desc != null && desc.length() > 500) {
            throw ErroAplicacao.dadosInvalidos("TEXTO_LONGO", "Encurte a descrição (até 500 caracteres).");
        }
        this.viagemId = viagemId;
        this.valor = valor;
        this.data = data;
        this.forma = forma;
        this.descricao = desc;
        this.criadoEm = agora;
        this.criadoPor = gestorId;
        this.atualizadoEm = agora;
        this.atualizadoPor = gestorId;
    }

    /** R4: estorno com motivo; o registro continua lá, marcado. */
    public void estornar(String motivo, UUID gestorId, Instant agora) {
        if (canceladoEm != null) {
            throw ErroAplicacao.regra("RECEBIMENTO_JA_ESTORNADO", "Este recebimento já foi estornado.");
        }
        if (motivo == null || motivo.strip().length() < 5) {
            throw ErroAplicacao.dadosInvalidos("JUSTIFICATIVA_OBRIGATORIA",
                "Informe o motivo do estorno (pelo menos 5 caracteres).");
        }
        this.motivoEstorno = motivo.strip();
        this.canceladoEm = agora;
        this.canceladoPor = gestorId;
        this.atualizadoEm = agora;
        this.atualizadoPor = gestorId;
    }

    public boolean valido() { return canceladoEm == null; }
    public UUID getViagemId() { return viagemId; }
    public BigDecimal getValor() { return valor; }
    public LocalDate getData() { return data; }
    public Forma getForma() { return forma; }
    public String getDescricao() { return descricao; }
    public Instant getCriadoEm() { return criadoEm; }
    public String getMotivoEstorno() { return motivoEstorno; }
    public long getVersao() { return versao; }
}
