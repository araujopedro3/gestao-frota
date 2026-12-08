package br.com.gestaofrota.usuarios.aplicacao;

import br.com.gestaofrota.auditoria.aplicacao.Auditoria;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.usuarios.dominio.Dispositivo;
import br.com.gestaofrota.usuarios.dominio.DispositivoRepositorio;
import br.com.gestaofrota.usuarios.dominio.Papel;
import br.com.gestaofrota.usuarios.dominio.PoliticaDeSenha;
import br.com.gestaofrota.usuarios.dominio.Sessao;
import br.com.gestaofrota.usuarios.dominio.SessaoRepositorio;
import br.com.gestaofrota.usuarios.dominio.Usuario;
import br.com.gestaofrota.usuarios.dominio.UsuarioRepositorio;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** O próprio usuário: perfil, troca de senha e sessões abertas (§11, "controle de sessões"). */
@Service
public class Conta {

    public record Perfil(UUID id, String nome, String email, String telefone, Papel papel) {
    }

    public record SessaoResumo(UUID id, String aparelho, Dispositivo.Plataforma plataforma, Instant criadaEm,
                               Instant ultimoUsoEm, boolean atual) {
    }

    private final UsuarioRepositorio usuarios;
    private final SessaoRepositorio sessoesRepositorio;
    private final DispositivoRepositorio dispositivos;
    private final Sessoes sessoes;
    private final PasswordEncoder senhas;
    private final Auditoria auditoria;
    private final Clock relogio;

    Conta(UsuarioRepositorio usuarios, SessaoRepositorio sessoesRepositorio, DispositivoRepositorio dispositivos,
          Sessoes sessoes, PasswordEncoder senhas, Auditoria auditoria, Clock relogio) {
        this.usuarios = usuarios;
        this.sessoesRepositorio = sessoesRepositorio;
        this.dispositivos = dispositivos;
        this.sessoes = sessoes;
        this.senhas = senhas;
        this.auditoria = auditoria;
        this.relogio = relogio;
    }

    @Transactional(readOnly = true)
    public Perfil perfil(UsuarioAutenticado ator) {
        Usuario u = usuario(ator);
        return new Perfil(u.getId(), u.getNome(), u.getEmail(), u.getTelefone(), u.getPapel());
    }

    /** Troca de senha: as OUTRAS sessões do usuário são encerradas; a atual continua. */
    @Transactional
    public void trocarSenha(UsuarioAutenticado ator, String senhaAtual, String novaSenha) {
        Usuario u = usuario(ator);
        if (senhaAtual == null || !senhas.matches(senhaAtual, u.getSenhaHash())) {
            throw new ErroAplicacao(ErroAplicacao.Categoria.PERMISSAO_NEGADA, "SENHA_INCORRETA",
                "A senha atual está incorreta.");
        }
        PoliticaDeSenha.validar(novaSenha);
        u.trocarSenha(senhas.encode(novaSenha), ator.usuarioId(), relogio.instant());
        sessoes.revogarTodasDoUsuario(u.getId(), Sessao.MotivoRevogacao.SENHA_ALTERADA, ator.sessaoId());
        auditoria.registrar(Auditoria.Registro.de(ator.usuarioId(), ator.dispositivoId(), "USUARIO", u.getId(),
            "SENHA_ALTERADA"));
    }

    @Transactional(readOnly = true)
    public List<SessaoResumo> sessoes(UsuarioAutenticado ator) {
        return sessoesRepositorio.findByUsuarioIdAndRevogadaEmIsNullOrderByUltimoUsoEmDesc(ator.usuarioId()).stream()
            .map(s -> {
                Dispositivo d = dispositivos.findById(s.getDispositivoId()).orElseThrow();
                return new SessaoResumo(s.getId(), d.getNome(), d.getPlataforma(), s.getCriadaEm(), s.getUltimoUsoEm(),
                    s.getId().equals(ator.sessaoId()));
            })
            .toList();
    }

    /** Encerra uma sessão do próprio usuário. Sessão de outra pessoa responde "não encontrada" (não 403). */
    @Transactional
    public void encerrarSessao(UsuarioAutenticado ator, UUID sessaoId) {
        Sessao s = sessoesRepositorio.findById(sessaoId)
            .filter(x -> x.getUsuarioId().equals(ator.usuarioId()) && x.ativa())
            .orElseThrow(() -> ErroAplicacao.naoEncontrado("Sessão não encontrada."));
        s.revogar(Sessao.MotivoRevogacao.ENCERRADA_PELO_USUARIO, relogio.instant());
    }

    private Usuario usuario(UsuarioAutenticado ator) {
        return usuarios.findById(ator.usuarioId())
            .orElseThrow(() -> ErroAplicacao.naoEncontrado("Usuário não encontrado."));
    }
}
