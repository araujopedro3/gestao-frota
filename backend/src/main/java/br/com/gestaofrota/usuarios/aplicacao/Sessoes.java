package br.com.gestaofrota.usuarios.aplicacao;

import br.com.gestaofrota.usuarios.dominio.Sessao;
import br.com.gestaofrota.usuarios.dominio.SessaoRepositorio;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Abertura e revogação de sessões, usadas por login, desativação, troca de senha e revogação de aparelho. */
@Component
class Sessoes {

    private final SessaoRepositorio repositorio;
    private final ConfiguracaoDeSessao config;
    private final Clock relogio;

    Sessoes(SessaoRepositorio repositorio, ConfiguracaoDeSessao config, Clock relogio) {
        this.repositorio = repositorio;
        this.config = config;
        this.relogio = relogio;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    ParDeTokens abrir(UUID usuarioId, UUID dispositivoId) {
        Instant agora = relogio.instant();
        String acesso = Tokens.gerar();
        String renovacao = Tokens.gerar();
        Instant acessoExpira = agora.plus(config.acesso());
        Instant renovacaoExpira = agora.plus(config.renovacao());
        repositorio.save(new Sessao(usuarioId, dispositivoId, Tokens.hash(acesso), acessoExpira,
            Tokens.hash(renovacao), renovacaoExpira, agora));
        return new ParDeTokens(acesso, acessoExpira, renovacao, renovacaoExpira);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    ParDeTokens rotacionar(Sessao sessao) {
        Instant agora = relogio.instant();
        String acesso = Tokens.gerar();
        String renovacao = Tokens.gerar();
        Instant acessoExpira = agora.plus(config.acesso());
        Instant renovacaoExpira = agora.plus(config.renovacao());
        sessao.rotacionar(Tokens.hash(acesso), acessoExpira, Tokens.hash(renovacao), renovacaoExpira, agora);
        return new ParDeTokens(acesso, acessoExpira, renovacao, renovacaoExpira);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void revogarTodasDoUsuario(UUID usuarioId, Sessao.MotivoRevogacao motivo, UUID excetoSessaoId) {
        Instant agora = relogio.instant();
        repositorio.findByUsuarioIdAndRevogadaEmIsNullOrderByUltimoUsoEmDesc(usuarioId).stream()
            .filter(s -> !s.getId().equals(excetoSessaoId))
            .forEach(s -> s.revogar(motivo, agora));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void revogarDoDispositivo(UUID dispositivoId, Sessao.MotivoRevogacao motivo) {
        Instant agora = relogio.instant();
        repositorio.findByDispositivoIdAndRevogadaEmIsNull(dispositivoId).forEach(s -> s.revogar(motivo, agora));
    }
}
