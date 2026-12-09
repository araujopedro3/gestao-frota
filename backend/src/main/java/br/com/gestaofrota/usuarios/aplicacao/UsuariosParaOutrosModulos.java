package br.com.gestaofrota.usuarios.aplicacao;

import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.usuarios.dominio.Papel;
import br.com.gestaofrota.usuarios.dominio.Usuario;
import br.com.gestaofrota.usuarios.dominio.UsuarioRepositorio;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** O que os outros módulos podem saber sobre usuários (só por aqui, nunca pela entidade). */
@Service
public class UsuariosParaOutrosModulos {

    public record Pessoa(UUID id, String nome, Papel papel, boolean ativo) {

        /** Para outros módulos perguntarem o papel sem depender do domínio de usuários. */
        public boolean ehMotorista() {
            return papel == Papel.MOTORISTA;
        }
    }

    private final UsuarioRepositorio usuarios;
    private final br.com.gestaofrota.usuarios.dominio.DispositivoRepositorio dispositivos;

    UsuariosParaOutrosModulos(UsuarioRepositorio usuarios,
                              br.com.gestaofrota.usuarios.dominio.DispositivoRepositorio dispositivos) {
        this.usuarios = usuarios;
        this.dispositivos = dispositivos;
    }

    /**
     * O identificador que o APLICATIVO gerou para o aparelho da sessão (o mesmo de {@code frota.aparelho}). É ele
     * que vai nas operações offline, porque o aplicativo não conhece o ID interno da tabela {@code dispositivos}.
     */
    @Transactional(readOnly = true)
    public UUID identificadorDoAparelho(UUID dispositivoId) {
        return dispositivos.findById(dispositivoId)
            .map(br.com.gestaofrota.usuarios.dominio.Dispositivo::getIdentificadorDispositivo)
            .orElseThrow(() -> ErroAplicacao.naoEncontrado("Aparelho não encontrado."));
    }

    /** V7: viagem nova (ou troca de motorista) só com motorista ativo. */
    @Transactional(readOnly = true)
    public Pessoa exigirMotoristaAtivo(UUID id) {
        Usuario u = usuarios.findById(id).orElseThrow(() -> ErroAplicacao.naoEncontrado("Motorista não encontrado."));
        if (u.getPapel() != Papel.MOTORISTA) {
            throw ErroAplicacao.regra("NAO_EH_MOTORISTA", u.getNome() + " não é motorista.");
        }
        if (!u.isAtivo()) {
            throw ErroAplicacao.regra("MOTORISTA_INATIVO", "O motorista " + u.getNome() + " está inativo.");
        }
        return pessoa(u);
    }

    @Transactional(readOnly = true)
    public Pessoa buscar(UUID id) {
        return usuarios.findById(id).map(UsuariosParaOutrosModulos::pessoa)
            .orElseThrow(() -> ErroAplicacao.naoEncontrado("Usuário não encontrado."));
    }

    @Transactional(readOnly = true)
    public Map<UUID, Pessoa> buscarVarios(Collection<UUID> ids) {
        return usuarios.findAllById(ids).stream().map(UsuariosParaOutrosModulos::pessoa)
            .collect(Collectors.toMap(Pessoa::id, p -> p));
    }

    private static Pessoa pessoa(Usuario u) {
        return new Pessoa(u.getId(), u.getNome(), u.getPapel(), u.isAtivo());
    }
}
