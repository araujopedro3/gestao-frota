package br.com.gestaofrota.usuarios.aplicacao;

import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.usuarios.dominio.Papel;
import java.util.UUID;

/**
 * Quem está fazendo a requisição, já validado pelo filtro de autenticação. Os outros módulos recebem este objeto,
 * e não o corpo da requisição, para saber o usuário (docs/SINCRONIZACAO.md §3.6: "a identidade vem do token").
 *
 * @param dispositivoId id do registro em {@code dispositivos} (não o identificador gerado pelo aplicativo)
 */
public record UsuarioAutenticado(UUID usuarioId, Papel papel, UUID sessaoId, UUID dispositivoId) {

    public boolean ehGestor() {
        return papel == Papel.GESTOR;
    }

    public boolean ehMotorista() {
        return papel == Papel.MOTORISTA;
    }

    /** Defesa em profundidade: as rotas do gestor já exigem o papel, e o caso de uso confere de novo. */
    public void exigirGestor() {
        if (papel != Papel.GESTOR) {
            throw new ErroAplicacao(ErroAplicacao.Categoria.PERMISSAO_NEGADA, "PERMISSAO_NEGADA",
                "Esta ação é exclusiva do gestor.");
        }
    }
}
