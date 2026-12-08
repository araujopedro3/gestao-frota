package br.com.gestaofrota.usuarios.aplicacao;

import br.com.gestaofrota.auditoria.aplicacao.Auditoria;
import br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.usuarios.dominio.Email;
import br.com.gestaofrota.usuarios.dominio.PoliticaDeSenha;
import br.com.gestaofrota.usuarios.dominio.Usuario;
import br.com.gestaofrota.usuarios.dominio.UsuarioRepositorio;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Cadastro público (§6, regras U1–U3). O primeiro cadastro vira GESTOR ativo; todos os outros, MOTORISTA inativo.
 */
@Service
public class CadastroDeUsuario {

    /** Note que não existe campo de papel: um {@code "papel":"GESTOR"} enviado pelo cliente é simplesmente ignorado. */
    public record NovoCadastro(String nome, String email, String senha, String telefone) {
    }

    /** {@code codigosEmergencia} só vem preenchido para o primeiro gestor, e só nesta resposta (D-007). */
    public record Resultado(UUID usuarioId, Usuario.Situacao situacao, List<String> codigosEmergencia) {
    }

    private final UsuarioRepositorio usuarios;
    private final CodigosDeRedefinicao codigos;
    private final LimiteDeTentativas limite;
    private final PasswordEncoder senhas;
    private final Auditoria auditoria;
    private final RegistroDeAlteracoes alteracoes;
    private final JdbcClient jdbc;
    private final TransactionTemplate transacao;
    private final Clock relogio;

    CadastroDeUsuario(UsuarioRepositorio usuarios, CodigosDeRedefinicao codigos, LimiteDeTentativas limite,
                      PasswordEncoder senhas, Auditoria auditoria, RegistroDeAlteracoes alteracoes, JdbcClient jdbc,
                      TransactionTemplate transacao, Clock relogio) {
        this.usuarios = usuarios;
        this.codigos = codigos;
        this.limite = limite;
        this.senhas = senhas;
        this.auditoria = auditoria;
        this.alteracoes = alteracoes;
        this.jdbc = jdbc;
        this.transacao = transacao;
        this.relogio = relogio;
    }

    public Resultado cadastrar(NovoCadastro dados, String ip) {
        limite.verificar(LimiteDeTentativas.Tipo.CADASTRO, null, ip);
        String email = Email.normalizarEValidar(dados.email());
        PoliticaDeSenha.validar(dados.senha());
        String hash = senhas.encode(dados.senha()); // fora da transação: o BCrypt é lento com 0,1 CPU
        boolean sucesso = false;
        try {
            Resultado r = transacao.execute(tx -> gravar(dados, email, hash));
            sucesso = true;
            return r;
        } catch (DataIntegrityViolationException e) {
            // Dois cadastros simultâneos com o mesmo e-mail: o índice único do banco barra o segundo.
            throw emailJaCadastrado();
        } finally {
            limite.registrar(LimiteDeTentativas.Tipo.CADASTRO, email, ip, sucesso);
        }
    }

    private Resultado gravar(NovoCadastro dados, String email, String hash) {
        if (usuarios.findByEmail(email).isPresent()) {
            throw emailJaCadastrado();
        }
        Instant agora = relogio.instant();
        Usuario usuario = Usuario.cadastrar(UUID.randomUUID(), dados.nome(), email, hash, dados.telefone(), agora);
        usuarios.saveAndFlush(usuario);

        // Regra U2: verificação e gravação numa única instrução atômica. Se dois cadastros chegarem juntos, o banco
        // bloqueia a linha; o segundo espera, relê a condição, encontra o campo preenchido e atualiza 0 linhas.
        int venceu = jdbc.sql("""
                UPDATE sistema SET gestor_inicial_id = :id, inicializado_em = now()
                 WHERE id = 1 AND gestor_inicial_id IS NULL
                """)
            .param("id", usuario.getId())
            .update();

        List<String> codigosEmergencia = List.of();
        if (venceu == 1) {
            usuario.tornarGestorInicial(agora);
            codigosEmergencia = codigos.gerarEmergencia(usuario.getId(), agora);
        }
        auditoria.registrar(Auditoria.Registro.de(usuario.getId(), null, "USUARIO", usuario.getId(), "CADASTRO")
            .comAntesEDepois(null, Map.of("papel", usuario.getPapel().name(), "ativo", usuario.isAtivo())));
        alteracoes.registrar(RegistroDeAlteracoes.Entidade.USUARIO, usuario.getId(), usuario.getId());
        return new Resultado(usuario.getId(), usuario.situacao(), codigosEmergencia);
    }

    private static ErroAplicacao emailJaCadastrado() {
        return ErroAplicacao.conflito("EMAIL_JA_CADASTRADO", "Já existe uma conta com este e-mail.");
    }
}
