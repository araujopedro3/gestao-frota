package br.com.gestaofrota.frota.dominio;

import br.com.gestaofrota.compartilhado.dominio.EntidadeComIdAtribuido;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Caminhão da frota (§7.2, regras C1–C5 de docs/REGRAS-NEGOCIO.md §3). */
@Entity
@Table(name = "caminhoes")
public class Caminhao extends EntidadeComIdAtribuido {

    /** C1: padrão antigo (ABC1234) ou Mercosul (ABC1D23), já sem hífen e em maiúsculas. */
    private static final Pattern PLACA = Pattern.compile("^[A-Z]{3}[0-9][A-Z0-9][0-9]{2}$");
    private static final int ANO_MINIMO = 1950;

    @Column(nullable = false, length = 7)
    private String placa;

    @Column(nullable = false, length = 60)
    private String modelo;

    @Column(nullable = false)
    private short ano;

    @Column(name = "capacidade_kg", nullable = false, precision = 12, scale = 2)
    private BigDecimal capacidadeKg;

    @Column(nullable = false)
    private boolean ativo;

    @Column(name = "ultima_km_conhecida")
    private Integer ultimaKmConhecida;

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

    protected Caminhao() {
    }

    public Caminhao(UUID id, String placa, String modelo, int ano, BigDecimal capacidadeKg, Integer kmAtual,
                    int anoAtual, UUID gestorId, Instant agora) {
        super(id);
        this.ativo = true;
        this.criadoEm = agora;
        this.criadoPor = gestorId;
        definir(placa, modelo, ano, capacidadeKg, anoAtual);
        if (kmAtual != null && kmAtual < 0) {
            throw ErroAplicacao.dadosInvalidos("KM_INVALIDO", "O KM não pode ser negativo.");
        }
        this.ultimaKmConhecida = kmAtual;
        tocar(gestorId, agora);
    }

    public void editar(String placa, String modelo, int ano, BigDecimal capacidadeKg, int anoAtual, UUID gestorId,
                       Instant agora) {
        definir(placa, modelo, ano, capacidadeKg, anoAtual);
        tocar(gestorId, agora);
    }

    public void desativar(UUID gestorId, Instant agora) {
        if (!ativo) {
            throw ErroAplicacao.regra("CAMINHAO_JA_INATIVO", "Este caminhão já está inativo.");
        }
        ativo = false;
        tocar(gestorId, agora);
    }

    public void reativar(UUID gestorId, Instant agora) {
        if (ativo) {
            throw ErroAplicacao.regra("CAMINHAO_JA_ATIVO", "Este caminhão já está ativo.");
        }
        ativo = true;
        tocar(gestorId, agora);
    }

    /** C4: caminhão inativo não entra em viagem nova nem substitui o caminhão de uma viagem. */
    public void exigirAtivo() {
        if (!ativo) {
            throw ErroAplicacao.regra("CAMINHAO_INATIVO", "O caminhão " + placa + " está inativo.");
        }
    }

    /**
     * K3: ao concluir uma viagem, o hodômetro conhecido só avança. Uma viagem antiga sincronizada com atraso
     * (de um aparelho que ficou offline) não pode fazer o KM "voltar".
     */
    public void registrarKmDeViagemConcluida(int kmFinal, Instant agora) {
        if (ultimaKmConhecida == null || kmFinal > ultimaKmConhecida) {
            ultimaKmConhecida = kmFinal;
            atualizadoEm = agora;
        }
    }

    /** K5: só uma correção do gestor pode baixar o KM conhecido. */
    public void corrigirKm(int km, UUID gestorId, Instant agora) {
        if (km < 0) {
            throw ErroAplicacao.dadosInvalidos("KM_INVALIDO", "O KM não pode ser negativo.");
        }
        ultimaKmConhecida = km;
        tocar(gestorId, agora);
    }

    private void definir(String placa, String modelo, int ano, BigDecimal capacidadeKg, int anoAtual) {
        String p = normalizarPlaca(placa);
        if (!PLACA.matcher(p).matches()) {
            throw ErroAplicacao.dadosInvalidos("PLACA_INVALIDA", "Placa inválida. Use o formato ABC1234 ou ABC1D23.");
        }
        if (modelo == null || modelo.isBlank() || modelo.strip().length() > 60) {
            throw ErroAplicacao.dadosInvalidos("MODELO_INVALIDO", "Informe o modelo (até 60 caracteres).");
        }
        if (ano < ANO_MINIMO || ano > anoAtual + 1) {
            throw ErroAplicacao.dadosInvalidos("ANO_INVALIDO",
                "O ano precisa estar entre " + ANO_MINIMO + " e " + (anoAtual + 1) + ".");
        }
        if (capacidadeKg == null || capacidadeKg.signum() <= 0) {
            throw ErroAplicacao.dadosInvalidos("CAPACIDADE_INVALIDA", "A capacidade precisa ser maior que zero.");
        }
        this.placa = p;
        this.modelo = modelo.strip();
        this.ano = (short) ano;
        this.capacidadeKg = capacidadeKg;
    }

    /** "abc-1d23" e " ABC 1D23 " viram "ABC1D23": assim a placa única (C1) não é burlada pela digitação. */
    public static String normalizarPlaca(String placa) {
        return placa == null ? "" : placa.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    private void tocar(UUID quem, Instant agora) {
        this.atualizadoPor = quem;
        this.atualizadoEm = agora;
    }

    public String getPlaca() {
        return placa;
    }

    public String getModelo() {
        return modelo;
    }

    public int getAno() {
        return ano;
    }

    public BigDecimal getCapacidadeKg() {
        return capacidadeKg;
    }

    public boolean isAtivo() {
        return ativo;
    }

    public Integer getUltimaKmConhecida() {
        return ultimaKmConhecida;
    }

    public long getVersao() {
        return versao;
    }
}
