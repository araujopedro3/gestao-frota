package br.com.gestaofrota.usuarios.aplicacao;

import br.com.gestaofrota.auditoria.aplicacao.Auditoria;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.usuarios.dominio.CodigoRedefinicao;
import br.com.gestaofrota.usuarios.dominio.Email;
import br.com.gestaofrota.usuarios.dominio.PoliticaDeSenha;
import br.com.gestaofrota.usuarios.dominio.Sessao;
import br.com.gestaofrota.usuarios.dominio.Usuario;
import br.com.gestaofrota.usuarios.dominio.UsuarioRepositorio;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Redefinição de senha com código, sem e-mail (D-007, docs/SEGURANCA.md §1.6). */
@Service
public class RedefinicaoDeSenha {

    private final UsuarioRepositorio usuarios;
    private final CodigosDeRedefinicao codigos;
    private final Sessoes sessoes;
    private final LimiteDeTentativas limite;
    private final PasswordEncoder senhas;
    private final Auditoria auditoria;
    private final TransactionTemplate transacao;
    private final Clock relogio;

    RedefinicaoDeSenha(UsuarioRepositorio usuarios, CodigosDeRedefinicao codigos, Sessoes sessoes,
                       LimiteDeTentativas limite, PasswordEncoder senhas, Auditoria auditoria,
                       TransactionTemplate transacao, Clock relogio) {
        this.usuarios = usuarios;
        this.codigos = codigos;
        this.sessoes = sessoes;
        this.limite = limite;
        this.senhas = senhas;
        this.auditoria = auditoria;
        this.transacao = transacao;
        this.relogio = relogio;
    }

    public void redefinir(String emailDigitado, String codigo, String novaSenha, String ip) {
        String email = Email.normalizar(emailDigitado);
        limite.verificar(LimiteDeTentativas.Tipo.REDEFINICAO, email, ip);
        PoliticaDeSenha.validar(novaSenha);
        String hash = senhas.encode(novaSenha); // fora da transação (BCrypt lento)

        boolean ok = Boolean.TRUE.equals(transacao.execute(tx -> {
            Optional<Usuario> encontrado = usuarios.findByEmail(email);
            if (encontrado.isEmpty()) {
                return false;
            }
            Usuario u = encontrado.get();
            Instant agora = relogio.instant();
            Optional<CodigoRedefinicao.Tipo> usado = codigos.usar(u.getId(), codigo, agora);
            if (usado.isEmpty()) {
                return false;
            }
            u.trocarSenha(hash, u.getId(), agora);
            sessoes.revogarTodasDoUsuario(u.getId(), Sessao.MotivoRevogacao.SENHA_ALTERADA, null);
            auditoria.registrar(Auditoria.Registro.de(u.getId(), null, "USUARIO", u.getId(), "SENHA_REDEFINIDA")
                .comJustificativa("Código de " + (usado.get() == CodigoRedefinicao.Tipo.EMERGENCIA
                    ? "emergência" : "redefinição gerado pelo gestor")));
            return true;
        }));
        limite.registrar(LimiteDeTentativas.Tipo.REDEFINICAO, email, ip, ok);
        if (!ok) {
            // Mesma mensagem para e-mail inexistente e código errado: não revela quem está cadastrado.
            throw ErroAplicacao.dadosInvalidos("CODIGO_INVALIDO", "E-mail ou código inválido, ou código expirado.");
        }
    }
}
