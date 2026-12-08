package br.com.gestaofrota.frota.aplicacao;

import br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.frota.dominio.Caminhao;
import br.com.gestaofrota.frota.dominio.CaminhaoRepositorio;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * O que o módulo {@code viagens} pode pedir ao módulo {@code frota}. Os outros módulos só falam com {@code frota}
 * por aqui, nunca pela entidade ou pelo repositório (regra verificada pelo ArquiteturaTest).
 */
@Service
public class CaminhoesParaViagens {

    public record CaminhaoDaViagem(UUID id, String placa, String modelo, BigDecimal capacidadeKg, boolean ativo,
                                   Integer ultimaKmConhecida) {

        static CaminhaoDaViagem de(Caminhao c) {
            return new CaminhaoDaViagem(c.getId(), c.getPlaca(), c.getModelo(), c.getCapacidadeKg(), c.isAtivo(),
                c.getUltimaKmConhecida());
        }
    }

    private final CaminhaoRepositorio caminhoes;
    private final RegistroDeAlteracoes alteracoes;
    private final Clock relogio;

    CaminhoesParaViagens(CaminhaoRepositorio caminhoes, RegistroDeAlteracoes alteracoes, Clock relogio) {
        this.caminhoes = caminhoes;
        this.alteracoes = alteracoes;
        this.relogio = relogio;
    }

    /** Bloqueia a linha e exige caminhão ativo (C4, V6): usado ao criar viagem, iniciar ou trocar de caminhão. */
    @Transactional(propagation = Propagation.MANDATORY)
    public CaminhaoDaViagem reservarAtivo(UUID id) {
        Caminhao c = caminhoes.bloquear(id).orElseThrow(() -> ErroAplicacao.naoEncontrado("Caminhão não encontrado."));
        c.exigirAtivo();
        return CaminhaoDaViagem.de(c);
    }

    @Transactional(readOnly = true)
    public CaminhaoDaViagem buscar(UUID id) {
        return caminhoes.findById(id).map(CaminhaoDaViagem::de)
            .orElseThrow(() -> ErroAplicacao.naoEncontrado("Caminhão não encontrado."));
    }

    @Transactional(readOnly = true)
    public Map<UUID, CaminhaoDaViagem> buscarVarios(Collection<UUID> ids) {
        return caminhoes.findAllById(ids).stream().map(CaminhaoDaViagem::de)
            .collect(Collectors.toMap(CaminhaoDaViagem::id, Function.identity()));
    }

    /** K3: o KM conhecido só avança ao concluir uma viagem. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void registrarKmDeViagemConcluida(UUID id, int kmFinal) {
        Caminhao c = caminhoes.bloquear(id).orElseThrow(() -> ErroAplicacao.naoEncontrado("Caminhão não encontrado."));
        Integer antes = c.getUltimaKmConhecida();
        c.registrarKmDeViagemConcluida(kmFinal, relogio.instant());
        if (!java.util.Objects.equals(antes, c.getUltimaKmConhecida())) {
            alteracoes.registrar(RegistroDeAlteracoes.Entidade.CAMINHAO, c.getId(), null);
        }
    }

    /** K4/K5: correção do gestor, que pode inclusive baixar o KM conhecido. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void corrigirKm(UUID id, int km, UUID gestorId) {
        Caminhao c = caminhoes.bloquear(id).orElseThrow(() -> ErroAplicacao.naoEncontrado("Caminhão não encontrado."));
        c.corrigirKm(km, gestorId, relogio.instant());
        alteracoes.registrar(RegistroDeAlteracoes.Entidade.CAMINHAO, c.getId(), null);
    }
}
