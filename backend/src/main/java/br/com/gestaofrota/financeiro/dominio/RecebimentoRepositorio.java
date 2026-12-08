package br.com.gestaofrota.financeiro.dominio;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RecebimentoRepositorio extends JpaRepository<Recebimento, UUID> {

    List<Recebimento> findByViagemIdOrderByDataAscCriadoEmAsc(UUID viagemId);
}
