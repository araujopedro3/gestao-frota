package br.com.gestaofrota.usuarios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.usuarios.aplicacao.CodigosLegiveis;
import br.com.gestaofrota.usuarios.dominio.Email;
import br.com.gestaofrota.usuarios.dominio.PoliticaDeSenha;
import br.com.gestaofrota.usuarios.dominio.Usuario;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Regras que não dependem de banco nem de Spring: rodam em milissegundos. */
class RegrasPurasTest {

    @Test
    void emailEhNormalizado() {
        assertThat(Email.normalizar("  Joao.Silva@Exemplo.COM ")).isEqualTo("joao.silva@exemplo.com");
    }

    @Test
    void emailComEspacosEMaiusculasEhAceitoEEmailMalformadoNao() {
        assertThat(Email.normalizarEValidar("  Ana@X.COM ")).isEqualTo("ana@x.com");
        assertThatThrownBy(() -> Email.normalizarEValidar("ana@"))
            .hasFieldOrPropertyWithValue("codigo", "EMAIL_INVALIDO");
    }

    @Test
    void codigoLegivelTemOFormatoEsperadoESemLetrasAmbiguas() {
        String c = CodigosLegiveis.gerar(12);
        assertThat(c).matches("[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}");
    }

    @Test
    void codigoDigitadoComConfusoesComunsEhCorrigido() {
        // "O" lido como zero, "I" e "L" como um, minúsculas, espaços e hífens ignorados.
        assertThat(CodigosLegiveis.normalizar(" ab0o-1il ")).isEqualTo("AB00111");
        // Colado do WhatsApp com quebra de linha ou tabulação no meio.
        assertThat(CodigosLegiveis.normalizar("ABCD\nEFGH\tJKMN")).isEqualTo("ABCDEFGHJKMN");
    }

    @Test
    void limitesDaSenhaContamBytes() {
        PoliticaDeSenha.validar("12345678");
        PoliticaDeSenha.validar("a".repeat(72));
        assertThatThrownBy(() -> PoliticaDeSenha.validar("a".repeat(73)))
            .isInstanceOf(ErroAplicacao.class).hasFieldOrPropertyWithValue("codigo", "SENHA_LONGA_DEMAIS");
        assertThatThrownBy(() -> PoliticaDeSenha.validar("ç".repeat(37)))
            .hasFieldOrPropertyWithValue("codigo", "SENHA_LONGA_DEMAIS");
        assertThatThrownBy(() -> PoliticaDeSenha.validar("1234567"))
            .hasFieldOrPropertyWithValue("codigo", "SENHA_FRACA");
    }

    @Test
    void transicoesDeSituacaoDoUsuario() {
        Instant agora = Instant.parse("2026-12-07T12:00:00Z");
        UUID gestor = UUID.randomUUID();
        Usuario u = Usuario.cadastrar(UUID.randomUUID(), " Ana ", "Ana@X.com", "hash", null, agora);
        assertThat(u.situacao()).isEqualTo(Usuario.Situacao.AGUARDANDO);
        assertThat(u.getEmail()).isEqualTo("ana@x.com");

        assertThatThrownBy(() -> u.promoverAGestor(gestor, agora)).hasFieldOrPropertyWithValue("codigo", "USUARIO_INATIVO");
        u.aprovar(gestor, agora);
        assertThat(u.situacao()).isEqualTo(Usuario.Situacao.ATIVO);
        assertThatThrownBy(() -> u.aprovar(gestor, agora)).hasFieldOrPropertyWithValue("codigo", "USUARIO_JA_ATIVO");
        u.desativar(gestor, agora);
        assertThat(u.situacao()).isEqualTo(Usuario.Situacao.INATIVO);
        assertThatThrownBy(() -> u.desativar(gestor, agora)).hasFieldOrPropertyWithValue("codigo", "USUARIO_JA_INATIVO");
        u.aprovar(gestor, agora); // reativar é permitido
        assertThat(u.isAtivo()).isTrue();
        assertThatThrownBy(() -> u.desativar(u.getId(), agora))
            .hasFieldOrPropertyWithValue("codigo", "NAO_PODE_DESATIVAR_A_SI_MESMO");
    }
}
