package br.com.gestaofrota.usuarios.aplicacao;

import br.com.gestaofrota.auditoria.aplicacao.Auditoria;
import br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.usuarios.dominio.Dispositivo;
import br.com.gestaofrota.usuarios.dominio.DispositivoRepositorio;
import br.com.gestaofrota.usuarios.dominio.Papel;
import br.com.gestaofrota.usuarios.dominio.Sessao;
import br.com.gestaofrota.usuarios.dominio.Usuario;
import br.com.gestaofrota.usuarios.dominio.UsuarioRepositorio;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Ações do gestor sobre usuários e aparelhos (§6.1, §10.5; regras U4–U6; D-007 e D-010). */
@Service
public class GestaoDeUsuarios {

    public record UsuarioResumo(UUID id, String nome, String email, String telefone, Papel papel,
                                Usuario.Situacao situacao, Instant criadoEm, Instant aprovadoEm, Instant desativadoEm) {

        static UsuarioResumo de(Usuario u) {
            return new UsuarioResumo(u.getId(), u.getNome(), u.getEmail(), u.getTelefone(), u.getPapel(), u.situacao(),
                u.getCriadoEm(), u.getAprovadoEm(), u.getDesativadoEm());
        }
    }

    public record DispositivoResumo(UUID id, String nome, Dispositivo.Plataforma plataforma, boolean ativo,
                                    Instant criadoEm, Instant ultimaSincronizacao) {
    }

    public record CodigoGerado(String codigo, Instant expiraEm) {
    }

    private final UsuarioRepositorio usuarios;
    private final DispositivoRepositorio dispositivos;
    private final Sessoes sessoes;
    private final CodigosDeRedefinicao codigos;
    private final PasswordEncoder senhas;
    private final Auditoria auditoria;
    private final RegistroDeAlteracoes alteracoes;
    private final Clock relogio;

    GestaoDeUsuarios(UsuarioRepositorio usuarios, DispositivoRepositorio dispositivos, Sessoes sessoes,
                     CodigosDeRedefinicao codigos, PasswordEncoder senhas, Auditoria auditoria,
                     RegistroDeAlteracoes alteracoes, Clock relogio) {
        this.usuarios = usuarios;
        this.dispositivos = dispositivos;
        this.sessoes = sessoes;
        this.codigos = codigos;
        this.senhas = senhas;
        this.auditoria = auditoria;
        this.alteracoes = alteracoes;
        this.relogio = relogio;
    }

    /** Pull do gestor (Fase 6): a lista de pessoas, para escolher motorista e mostrar nomes sem conexão. */
    @Transactional(readOnly = true)
    public List<UUID> idsParaSincronizacao() {
        return usuarios.findAll(org.springframework.data.domain.Sort.by("id")).stream().map(Usuario::getId).toList();
    }

    @Transactional(readOnly = true)
    public List<UsuarioResumo> porIds(java.util.Collection<UUID> ids) {
        return ids.isEmpty() ? List.of() : usuarios.findAllById(ids).stream().map(UsuarioResumo::de).toList();
    }

    @Transactional(readOnly = true)
    public List<UsuarioResumo> listar(UsuarioAutenticado ator, Usuario.Situacao filtro) {
        ator.exigirGestor();
        return usuarios.findAllByOrderByCriadoEmDesc().stream()
            .filter(u -> filtro == null || u.situacao() == filtro)
            .map(UsuarioResumo::de)
            .toList();
    }

    @Transactional
    public UsuarioResumo aprovar(UsuarioAutenticado ator, UUID usuarioId) {
        ator.exigirGestor();
        Usuario u = buscar(usuarioId);
        Usuario.Situacao antes = u.situacao();
        u.aprovar(ator.usuarioId(), relogio.instant());
        registrar(ator, u, "APROVACAO", Map.of("situacao", antes), Map.of("situacao", u.situacao()));
        alteracoes.registrar(RegistroDeAlteracoes.Entidade.USUARIO, u.getId(), u.getId());
        return UsuarioResumo.de(u);
    }

    /** Regra U4: desativar corta o acesso na hora, porque todas as sessões do usuário são revogadas. */
    @Transactional
    public UsuarioResumo desativar(UsuarioAutenticado ator, UUID usuarioId) {
        ator.exigirGestor();
        Usuario u = buscar(usuarioId);
        u.desativar(ator.usuarioId(), relogio.instant());
        sessoes.revogarTodasDoUsuario(u.getId(), Sessao.MotivoRevogacao.USUARIO_DESATIVADO, null);
        registrar(ator, u, "DESATIVACAO", Map.of("situacao", Usuario.Situacao.ATIVO), Map.of("situacao", u.situacao()));
        alteracoes.registrar(RegistroDeAlteracoes.Entidade.USUARIO, u.getId(), u.getId());
        return UsuarioResumo.de(u);
    }

    /** D-010: exige a senha do gestor, para que um aparelho deixado aberto não sirva para criar gestores. */
    @Transactional
    public UsuarioResumo promover(UsuarioAutenticado ator, UUID usuarioId, String senhaConfirmacao) {
        ator.exigirGestor();
        conferirSenhaDoAtor(ator, senhaConfirmacao);
        Usuario u = buscar(usuarioId);
        Papel antes = u.getPapel();
        u.promoverAGestor(ator.usuarioId(), relogio.instant());
        registrar(ator, u, "PROMOCAO_A_GESTOR", Map.of("papel", antes), Map.of("papel", u.getPapel()));
        alteracoes.registrar(RegistroDeAlteracoes.Entidade.USUARIO, u.getId(), u.getId());
        return UsuarioResumo.de(u);
    }

    /** D-007: o gestor gera o código e o repassa ao usuário por um canal de confiança (ex.: WhatsApp). */
    @Transactional
    public CodigoGerado gerarCodigoDeRedefinicao(UsuarioAutenticado ator, UUID usuarioId) {
        ator.exigirGestor();
        if (ator.usuarioId().equals(usuarioId)) {
            throw ErroAplicacao.regra("USE_SEUS_CODIGOS_DE_EMERGENCIA",
                "Para a sua própria senha, use \"Trocar senha\" ou um dos seus códigos de emergência.");
        }
        Usuario u = buscar(usuarioId);
        Instant agora = relogio.instant();
        String codigo = codigos.gerarRedefinicao(u.getId(), ator.usuarioId(), agora);
        // O código em si nunca vai para a auditoria nem para o log.
        registrar(ator, u, "CODIGO_DE_REDEFINICAO_GERADO", null, null);
        return new CodigoGerado(codigo, agora.plus(CodigosDeRedefinicao.VALIDADE_REDEFINICAO));
    }

    @Transactional
    public List<String> gerarNovosCodigosDeEmergencia(UsuarioAutenticado ator, String senhaConfirmacao) {
        ator.exigirGestor();
        conferirSenhaDoAtor(ator, senhaConfirmacao);
        List<String> lista = codigos.gerarEmergencia(ator.usuarioId(), relogio.instant());
        auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "USUARIO", ator.usuarioId(),
            "CODIGOS_DE_EMERGENCIA_GERADOS"));
        return lista;
    }

    @Transactional(readOnly = true)
    public List<DispositivoResumo> dispositivos(UsuarioAutenticado ator, UUID usuarioId) {
        ator.exigirGestor();
        buscar(usuarioId);
        return dispositivos.findByUsuarioIdOrderByCriadoEmDesc(usuarioId).stream()
            .map(d -> new DispositivoResumo(d.getId(), d.getNome(), d.getPlataforma(), d.isAtivo(), d.getCriadoEm(),
                d.getUltimaSincronizacao()))
            .toList();
    }

    /** Aparelho perdido: revoga o aparelho e todas as sessões abertas nele (docs/SINCRONIZACAO.md §8). */
    @Transactional
    public void revogarDispositivo(UsuarioAutenticado ator, UUID dispositivoId) {
        ator.exigirGestor();
        Dispositivo d = dispositivos.findById(dispositivoId)
            .orElseThrow(() -> ErroAplicacao.naoEncontrado("Aparelho não encontrado."));
        d.revogar(ator.usuarioId(), relogio.instant());
        sessoes.revogarDoDispositivo(d.getId(), Sessao.MotivoRevogacao.DISPOSITIVO_REVOGADO);
        auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "DISPOSITIVO", d.getId(),
            "DISPOSITIVO_REVOGADO").comAntesEDepois(Map.of("ativo", true), Map.of("ativo", false)));
    }

    private void conferirSenhaDoAtor(UsuarioAutenticado ator, String senha) {
        Usuario gestor = buscar(ator.usuarioId());
        if (senha == null || !senhas.matches(senha, gestor.getSenhaHash())) {
            throw new ErroAplicacao(ErroAplicacao.Categoria.PERMISSAO_NEGADA, "SENHA_INCORRETA",
                "A senha de confirmação está incorreta.");
        }
    }

    private Usuario buscar(UUID id) {
        return usuarios.findById(id).orElseThrow(() -> ErroAplicacao.naoEncontrado("Usuário não encontrado."));
    }

    private void registrar(UsuarioAutenticado ator, Usuario alvo, String operacao, Map<String, ?> antes,
                           Map<String, ?> depois) {
        auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "USUARIO", alvo.getId(),
            operacao).comAntesEDepois(antes, depois));
    }
}
