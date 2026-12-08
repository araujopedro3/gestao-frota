package br.com.gestaofrota.usuarios.aplicacao;

import br.com.gestaofrota.usuarios.dominio.CodigoRedefinicao;
import br.com.gestaofrota.usuarios.dominio.CodigoRedefinicaoRepositorio;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Geração e uso dos códigos de redefinição de senha (D-007). Só o hash vai para o banco; o texto do código aparece
 * uma única vez, na resposta de quem o gerou.
 */
@Component
class CodigosDeRedefinicao {

    static final int QUANTIDADE_EMERGENCIA = 10;
    static final int TAMANHO_EMERGENCIA = 16;
    static final int TAMANHO_REDEFINICAO = 12;
    static final Duration VALIDADE_REDEFINICAO = Duration.ofHours(24);

    private final CodigoRedefinicaoRepositorio repositorio;

    CodigosDeRedefinicao(CodigoRedefinicaoRepositorio repositorio) {
        this.repositorio = repositorio;
    }

    /** Gera uma lista nova de códigos de emergência; a lista anterior deixa de valer. */
    @Transactional(propagation = Propagation.MANDATORY)
    List<String> gerarEmergencia(UUID gestorId, Instant agora) {
        invalidar(gestorId, CodigoRedefinicao.Tipo.EMERGENCIA, agora);
        List<String> codigos = new ArrayList<>();
        for (int i = 0; i < QUANTIDADE_EMERGENCIA; i++) {
            String codigo = CodigosLegiveis.gerar(TAMANHO_EMERGENCIA);
            repositorio.save(new CodigoRedefinicao(gestorId, hash(codigo), CodigoRedefinicao.Tipo.EMERGENCIA,
                null, gestorId, agora));
            codigos.add(codigo);
        }
        return codigos;
    }

    /** Gera um código de 24 h para outro usuário; um código anterior ainda não usado deixa de valer. */
    @Transactional(propagation = Propagation.MANDATORY)
    String gerarRedefinicao(UUID usuarioId, UUID gestorId, Instant agora) {
        invalidar(usuarioId, CodigoRedefinicao.Tipo.REDEFINICAO, agora);
        String codigo = CodigosLegiveis.gerar(TAMANHO_REDEFINICAO);
        repositorio.save(new CodigoRedefinicao(usuarioId, hash(codigo), CodigoRedefinicao.Tipo.REDEFINICAO,
            agora.plus(VALIDADE_REDEFINICAO), gestorId, agora));
        return codigo;
    }

    /** Procura um código válido do usuário que corresponda ao digitado e o marca como usado. */
    @Transactional(propagation = Propagation.MANDATORY)
    java.util.Optional<CodigoRedefinicao.Tipo> usar(UUID usuarioId, String digitado, Instant agora) {
        byte[] procurado = hash(digitado);
        for (CodigoRedefinicao c : repositorio.findByUsuarioIdAndUsadoEmIsNullAndInvalidadoEmIsNull(usuarioId)) {
            if (c.valido(agora) && Tokens.iguais(c.getCodigoHash(), procurado)) {
                c.usar(agora);
                return java.util.Optional.of(c.getTipo());
            }
        }
        return java.util.Optional.empty();
    }

    private void invalidar(UUID usuarioId, CodigoRedefinicao.Tipo tipo, Instant agora) {
        repositorio.findByUsuarioIdAndTipoAndUsadoEmIsNullAndInvalidadoEmIsNull(usuarioId, tipo)
            .forEach(c -> c.invalidar(agora));
    }

    private static byte[] hash(String codigo) {
        return Tokens.hash(CodigosLegiveis.normalizar(codigo));
    }
}
