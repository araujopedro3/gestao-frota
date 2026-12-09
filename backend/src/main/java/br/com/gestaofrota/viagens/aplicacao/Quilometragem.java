package br.com.gestaofrota.viagens.aplicacao;

import br.com.gestaofrota.auditoria.aplicacao.Auditoria;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.frota.aplicacao.CaminhoesParaViagens;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import br.com.gestaofrota.usuarios.aplicacao.UsuariosParaOutrosModulos;
import br.com.gestaofrota.viagens.dominio.RegistroKm;
import br.com.gestaofrota.viagens.dominio.RegistroKmRepositorio;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Leituras de hodômetro e alertas de divergência (§8.2, K1–K5). */
@Service
public class Quilometragem {

    public record Leitura(UUID id, UUID caminhaoId, String placa, UUID viagemId, RegistroKm.Tipo tipo, int km,
                          Integer kmEsperado, Integer diferenca, RegistroKm.SituacaoAlerta situacao,
                          String justificativa, String registradoPor, Instant registradoEm) {
    }

    private final RegistroKmRepositorio registros;
    private final CaminhoesParaViagens caminhoes;
    private final UsuariosParaOutrosModulos usuarios;
    private final Auditoria auditoria;
    private final br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes alteracoes;
    private final Clock relogio;

    Quilometragem(RegistroKmRepositorio registros, CaminhoesParaViagens caminhoes, UsuariosParaOutrosModulos usuarios,
                  Auditoria auditoria, br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes alteracoes,
                  Clock relogio) {
        this.alteracoes = alteracoes;
        this.registros = registros;
        this.caminhoes = caminhoes;
        this.usuarios = usuarios;
        this.auditoria = auditoria;
        this.relogio = relogio;
    }

    @Transactional(readOnly = true)
    public List<Leitura> alertasAbertos(UsuarioAutenticado ator) {
        ator.exigirGestor();
        return montar(registros.findBySituacaoAlertaOrderByRegistradoEmDesc(RegistroKm.SituacaoAlerta.ABERTO));
    }

    @Transactional(readOnly = true)
    public List<Leitura> doCaminhao(UsuarioAutenticado ator, UUID caminhaoId) {
        ator.exigirGestor();
        caminhoes.buscar(caminhaoId);
        return montar(registros.findByCaminhaoIdOrderByRegistradoEmDesc(caminhaoId));
    }

    /** K4: o gestor aceita a divergência sem mexer no KM (ex.: o painel do caminhão foi trocado). */
    @Transactional
    public Leitura aceitar(UsuarioAutenticado ator, UUID registroId, String justificativa) {
        ator.exigirGestor();
        RegistroKm r = registros.findById(registroId)
            .orElseThrow(() -> ErroAplicacao.naoEncontrado("Registro de KM não encontrado."));
        r.aceitar(justificativa, ator.usuarioId(), relogio.instant());
        auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "REGISTRO_KM", r.getId(),
                "ALERTA_ACEITO").comAntesEDepois(Map.of("situacao", "ABERTO"), Map.of("situacao", "ACEITO"))
            .comJustificativa(r.getJustificativa()));
        if (r.getViagemId() != null) {
            // Os alertas abertos fazem parte da viagem do gestor: o aparelho dele precisa receber a viagem de novo.
            // O motorista não vê alertas, então não precisa.
            alteracoes.registrar(br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes.Entidade.VIAGEM,
                r.getViagemId(), null);
        }
        return montar(List.of(r)).getFirst();
    }

    private List<Leitura> montar(List<RegistroKm> lista) {
        var placas = caminhoes.buscarVarios(lista.stream().map(RegistroKm::getCaminhaoId).collect(Collectors.toSet()));
        var pessoas = usuarios.buscarVarios(lista.stream().map(RegistroKm::getRegistradoPor).collect(Collectors.toSet()));
        return lista.stream().map(r -> new Leitura(r.getId(), r.getCaminhaoId(), placas.get(r.getCaminhaoId()).placa(),
            r.getViagemId(), r.getTipo(), r.getKm(), r.getKmEsperado(), r.getDivergencia(), r.getSituacaoAlerta(),
            r.getJustificativa(), pessoas.get(r.getRegistradoPor()).nome(), r.getRegistradoEm())).toList();
    }
}
