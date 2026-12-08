package br.com.gestaofrota.compartilhado.dominio;

import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Transient;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

/**
 * Base das entidades cujo UUID é gerado pela aplicação ou pelo aparelho (docs/MODELO-DADOS.md §1), e não pelo banco.
 *
 * <p>Sem isto, o Spring Data não sabe se um objeto com ID preenchido é novo e faz um SELECT antes de cada INSERT
 * (via {@code merge}). Aqui a própria entidade informa: é nova até ser gravada ou carregada do banco.
 */
@MappedSuperclass
public abstract class EntidadeComIdAtribuido implements Persistable<UUID> {

    @Id
    private UUID id;

    @Transient
    private boolean nova = true;

    protected EntidadeComIdAtribuido() {
    }

    protected EntidadeComIdAtribuido(UUID id) {
        this.id = id;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return nova;
    }

    @PostPersist
    @PostLoad
    void marcarComoExistente() {
        this.nova = false;
    }

    @Override
    public boolean equals(Object outro) {
        return this == outro
            || (outro instanceof EntidadeComIdAtribuido e && getClass() == e.getClass() && id != null && id.equals(e.id));
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
