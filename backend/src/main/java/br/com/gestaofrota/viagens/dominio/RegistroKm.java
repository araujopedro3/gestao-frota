package br.com.gestaofrota.viagens.dominio;

import br.com.gestaofrota.compartilhado.dominio.EntidadeComIdAtribuido;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Uma leitura do hodômetro (§8.2). Guarda o KM informado e o KM que o sistema esperava naquele momento; a diferença
 * vira um alerta que NÃO bloqueia nada (K1): o motorista na estrada não pode ficar travado por um número.
 */
@Entity
@Table(name = "registros_km")
public class RegistroKm extends EntidadeComIdAtribuido {

    public enum Tipo { INICIAL, FINAL, CORRECAO }

    public enum SituacaoAlerta { SEM_ALERTA, ABERTO, ACEITO, CORRIGIDO }

    @Column(name = "caminhao_id", nullable = false)
    private UUID caminhaoId;

    @Column(name = "viagem_id")
    private UUID viagemId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Tipo tipo;

    @Column(nullable = false)
    private int km;

    @Column(name = "km_esperado")
    private Integer kmEsperado;

    private Integer divergencia;

    @Enumerated(EnumType.STRING)
    @Column(name = "situacao_alerta", nullable = false, length = 10)
    private SituacaoAlerta situacaoAlerta;

    @Column(length = 500)
    private String justificativa;

    @Column(name = "registrado_por", nullable = false)
    private UUID registradoPor;

    @Column(name = "dispositivo_id")
    private UUID dispositivoId;

    @Column(name = "registrado_em", nullable = false)
    private Instant registradoEm;

    @Column(name = "resolvido_por")
    private UUID resolvidoPor;

    @Column(name = "resolvido_em")
    private Instant resolvidoEm;

    protected RegistroKm() {
    }

    private RegistroKm(UUID caminhaoId, UUID viagemId, Tipo tipo, int km, Integer kmEsperado, String justificativa,
                       UUID quem, UUID dispositivoId, Instant agora) {
        super(UUID.randomUUID());
        this.caminhaoId = caminhaoId;
        this.viagemId = viagemId;
        this.tipo = tipo;
        this.km = km;
        this.kmEsperado = kmEsperado;
        this.divergencia = kmEsperado == null ? null : km - kmEsperado;
        this.justificativa = justificativa;
        this.registradoPor = quem;
        this.dispositivoId = dispositivoId;
        this.registradoEm = agora;
        // K1: diferença em relação ao último KM conhecido abre alerta. Sem KM conhecido (caminhão novo), não há o que comparar.
        this.situacaoAlerta = tipo == Tipo.INICIAL && divergencia != null && divergencia != 0
            ? SituacaoAlerta.ABERTO : SituacaoAlerta.SEM_ALERTA;
    }

    public static RegistroKm inicial(UUID caminhaoId, UUID viagemId, int km, Integer esperado, UUID quem,
                                     UUID dispositivoId, Instant agora) {
        return new RegistroKm(caminhaoId, viagemId, Tipo.INICIAL, km, esperado, null, quem, dispositivoId, agora);
    }

    public static RegistroKm final_(UUID caminhaoId, UUID viagemId, int km, UUID quem, UUID dispositivoId,
                                    Instant agora) {
        return new RegistroKm(caminhaoId, viagemId, Tipo.FINAL, km, null, null, quem, dispositivoId, agora);
    }

    public static RegistroKm correcao(UUID caminhaoId, UUID viagemId, int km, String justificativa, UUID gestorId,
                                      UUID dispositivoId, Instant agora) {
        return new RegistroKm(caminhaoId, viagemId, Tipo.CORRECAO, km, null, justificativa, gestorId, dispositivoId,
            agora);
    }

    /** K4: o gestor aceita a divergência (ex.: troca de painel), sem mexer no KM. */
    public void aceitar(String justificativa, UUID gestorId, Instant agora) {
        exigirAberto();
        Viagem.exigirJustificativa(justificativa, "a justificativa");
        this.situacaoAlerta = SituacaoAlerta.ACEITO;
        this.justificativa = justificativa.strip();
        this.resolvidoPor = gestorId;
        this.resolvidoEm = agora;
    }

    /** K4: o alerta foi resolvido por uma correção do KM. */
    public void marcarCorrigido(UUID gestorId, Instant agora) {
        if (situacaoAlerta == SituacaoAlerta.ABERTO) {
            this.situacaoAlerta = SituacaoAlerta.CORRIGIDO;
            this.resolvidoPor = gestorId;
            this.resolvidoEm = agora;
        }
    }

    private void exigirAberto() {
        if (situacaoAlerta != SituacaoAlerta.ABERTO) {
            throw ErroAplicacao.regra("ALERTA_NAO_ABERTO", "Este alerta já foi resolvido.");
        }
    }

    public UUID getCaminhaoId() { return caminhaoId; }
    public UUID getViagemId() { return viagemId; }
    public Tipo getTipo() { return tipo; }
    public int getKm() { return km; }
    public Integer getKmEsperado() { return kmEsperado; }
    public Integer getDivergencia() { return divergencia; }
    public SituacaoAlerta getSituacaoAlerta() { return situacaoAlerta; }
    public String getJustificativa() { return justificativa; }
    public UUID getRegistradoPor() { return registradoPor; }
    public Instant getRegistradoEm() { return registradoEm; }
}
