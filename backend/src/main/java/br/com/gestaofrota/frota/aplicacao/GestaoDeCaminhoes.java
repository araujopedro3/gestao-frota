package br.com.gestaofrota.frota.aplicacao;

import br.com.gestaofrota.auditoria.aplicacao.Auditoria;
import br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.frota.dominio.Caminhao;
import br.com.gestaofrota.frota.dominio.CaminhaoRepositorio;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cadastro de caminhões pelo gestor (§10.4, regras C1–C5). */
@Service
public class GestaoDeCaminhoes {

    public record DadosCaminhao(String placa, String modelo, int ano, BigDecimal capacidadeKg, Integer kmAtual) {
    }

    public record CaminhaoResumo(UUID id, long versao, String placa, String modelo, int ano, BigDecimal capacidadeKg,
                                 boolean ativo, Integer ultimaKmConhecida) {

        static CaminhaoResumo de(Caminhao c) {
            return new CaminhaoResumo(c.getId(), c.getVersao(), c.getPlaca(), c.getModelo(), c.getAno(),
                c.getCapacidadeKg(), c.isAtivo(), c.getUltimaKmConhecida());
        }
    }

    private final CaminhaoRepositorio caminhoes;
    private final CaminhaoEmUso emUso;
    private final Auditoria auditoria;
    private final RegistroDeAlteracoes alteracoes;
    private final Clock relogio;
    private final ZoneId zona;

    GestaoDeCaminhoes(CaminhaoRepositorio caminhoes, CaminhaoEmUso emUso, Auditoria auditoria,
                      RegistroDeAlteracoes alteracoes, Clock relogio, @Value("${app.zona}") String zona) {
        this.caminhoes = caminhoes;
        this.emUso = emUso;
        this.auditoria = auditoria;
        this.alteracoes = alteracoes;
        this.relogio = relogio;
        this.zona = ZoneId.of(zona);
    }

    @Transactional(readOnly = true)
    public List<CaminhaoResumo> listar(UsuarioAutenticado ator) {
        ator.exigirGestor();
        return caminhoes.findAllByOrderByAtivoDescPlacaAsc().stream().map(CaminhaoResumo::de).toList();
    }

    @Transactional(readOnly = true)
    public CaminhaoResumo buscar(UsuarioAutenticado ator, UUID id) {
        ator.exigirGestor();
        return CaminhaoResumo.de(encontrar(id));
    }

    @Transactional
    public CaminhaoResumo cadastrar(UsuarioAutenticado ator, UUID idInformado, DadosCaminhao d) {
        ator.exigirGestor();
        Instant agora = relogio.instant();
        String placa = Caminhao.normalizarPlaca(d.placa());
        if (caminhoes.findByPlaca(placa).isPresent()) {
            throw placaRepetida();
        }
        Caminhao c = new Caminhao(idInformado != null ? idInformado : UUID.randomUUID(), d.placa(), d.modelo(), d.ano(),
            d.capacidadeKg(), d.kmAtual(), anoAtual(), ator.usuarioId(), agora);
        gravar(c);
        auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "CAMINHAO", c.getId(),
            "CADASTRO").comAntesEDepois(null, retrato(c)));
        alteracoes.registrar(RegistroDeAlteracoes.Entidade.CAMINHAO, c.getId(), null);
        return CaminhaoResumo.de(c);
    }

    @Transactional
    public CaminhaoResumo editar(UsuarioAutenticado ator, UUID id, long versao, DadosCaminhao d) {
        ator.exigirGestor();
        Caminhao c = encontrar(id);
        exigirVersao(c, versao);
        Map<String, Object> antes = retrato(c);
        String placa = Caminhao.normalizarPlaca(d.placa());
        caminhoes.findByPlaca(placa).filter(outro -> !outro.getId().equals(id)).ifPresent(outro -> {
            throw placaRepetida();
        });
        c.editar(d.placa(), d.modelo(), d.ano(), d.capacidadeKg(), anoAtual(), ator.usuarioId(), relogio.instant());
        gravar(c);
        auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "CAMINHAO", c.getId(),
            "EDICAO").comAntesEDepois(antes, retrato(c)));
        alteracoes.registrar(RegistroDeAlteracoes.Entidade.CAMINHAO, c.getId(), null);
        return CaminhaoResumo.de(c);
    }

    /** C5: com viagem em andamento, o caminhão não pode ser desativado. A linha fica bloqueada durante a conferência. */
    @Transactional
    public CaminhaoResumo desativar(UsuarioAutenticado ator, UUID id) {
        ator.exigirGestor();
        Caminhao c = caminhoes.bloquear(id).orElseThrow(() -> ErroAplicacao.naoEncontrado("Caminhão não encontrado."));
        if (emUso.temViagemEmAndamento(id)) {
            throw ErroAplicacao.regra("CAMINHAO_EM_VIAGEM",
                "O caminhão " + c.getPlaca() + " está numa viagem em andamento. Finalize ou cancele a viagem antes.");
        }
        c.desativar(ator.usuarioId(), relogio.instant());
        return mudancaDeSituacao(ator, c, "DESATIVACAO");
    }

    @Transactional
    public CaminhaoResumo reativar(UsuarioAutenticado ator, UUID id) {
        ator.exigirGestor();
        Caminhao c = encontrar(id);
        c.reativar(ator.usuarioId(), relogio.instant());
        return mudancaDeSituacao(ator, c, "REATIVACAO");
    }

    private CaminhaoResumo mudancaDeSituacao(UsuarioAutenticado ator, Caminhao c, String operacao) {
        auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "CAMINHAO", c.getId(),
            operacao).comAntesEDepois(Map.of("ativo", !c.isAtivo()), Map.of("ativo", c.isAtivo())));
        alteracoes.registrar(RegistroDeAlteracoes.Entidade.CAMINHAO, c.getId(), null);
        return CaminhaoResumo.de(c);
    }

    private void gravar(Caminhao c) {
        try {
            caminhoes.saveAndFlush(c);
        } catch (DataIntegrityViolationException e) {
            // Dois cadastros simultâneos com a mesma placa: o índice único barra o segundo.
            throw placaRepetida();
        }
    }

    private Caminhao encontrar(UUID id) {
        return caminhoes.findById(id).orElseThrow(() -> ErroAplicacao.naoEncontrado("Caminhão não encontrado."));
    }

    static void exigirVersao(Caminhao c, long versao) {
        if (c.getVersao() != versao) {
            throw ErroAplicacao.conflito("VERSAO_DESATUALIZADA",
                "Outra pessoa alterou este caminhão. Recarregue para ver a versão atual.");
        }
    }

    private int anoAtual() {
        return LocalDate.ofInstant(relogio.instant(), zona).getYear();
    }

    private static Map<String, Object> retrato(Caminhao c) {
        Map<String, Object> m = new HashMap<>();
        m.put("placa", c.getPlaca());
        m.put("modelo", c.getModelo());
        m.put("ano", c.getAno());
        m.put("capacidadeKg", c.getCapacidadeKg().toPlainString());
        m.put("ultimaKmConhecida", c.getUltimaKmConhecida());
        m.put("ativo", c.isAtivo());
        return m;
    }

    private static ErroAplicacao placaRepetida() {
        return ErroAplicacao.conflito("PLACA_JA_CADASTRADA", "Já existe um caminhão com esta placa.");
    }
}
