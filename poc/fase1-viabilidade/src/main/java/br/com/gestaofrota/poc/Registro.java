package br.com.gestaofrota.poc;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Entidade mínima, só para inicializar o Hibernate como no sistema real (UUID, NUMERIC(15,2), versão otimista). */
@Entity
@Table(name = "poc_registro")
class Registro {
    @Id
    private UUID id;
    @Column(precision = 15, scale = 2, nullable = false)
    private BigDecimal valor;
    @Column(name = "criado_em", nullable = false)
    private Instant criadoEm;
    @Version
    private long versao;

    protected Registro() {}

    Registro(UUID id, BigDecimal valor) {
        this.id = id;
        this.valor = valor;
        this.criadoEm = Instant.now();
    }
}
