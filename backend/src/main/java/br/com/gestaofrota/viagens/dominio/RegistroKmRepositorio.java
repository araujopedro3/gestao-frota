package br.com.gestaofrota.viagens.dominio;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RegistroKmRepositorio extends JpaRepository<RegistroKm, UUID> {

    List<RegistroKm> findBySituacaoAlertaOrderByRegistradoEmDesc(RegistroKm.SituacaoAlerta situacao);

    List<RegistroKm> findByCaminhaoIdOrderByRegistradoEmDesc(UUID caminhaoId);

    List<RegistroKm> findByViagemIdAndSituacaoAlerta(UUID viagemId, RegistroKm.SituacaoAlerta situacao);
}
