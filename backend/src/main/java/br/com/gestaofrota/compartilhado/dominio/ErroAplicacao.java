package br.com.gestaofrota.compartilhado.dominio;

/**
 * Erro previsto pelas regras do sistema (docs/API.md §1.1): uma {@link Categoria}, um código estável que o aplicativo
 * entende (ex.: {@code USUARIO_INATIVO}) e uma mensagem em português para o usuário.
 *
 * <p>O domínio não conhece HTTP: quem traduz a categoria para o status (422, 409...) é o tratador de erros da API.
 */
public class ErroAplicacao extends RuntimeException {

    public enum Categoria {
        DADOS_INVALIDOS,
        NAO_AUTENTICADO,
        PERMISSAO_NEGADA,
        NAO_ENCONTRADO,
        CONFLITO,
        REGRA_VIOLADA,
        MUITAS_TENTATIVAS,
        /** O recurso pedido deixou de existir de vez (ex.: cursor de sincronização antigo demais). HTTP 410. */
        EXPIRADO,
        /** Um serviço externo de que a operação depende está fora do ar (ex.: Google Drive dos anexos). HTTP 503. */
        INDISPONIVEL
    }

    private final Categoria categoria;
    private final String codigo;
    private final Long tentarNovamenteEmSegundos;

    public ErroAplicacao(Categoria categoria, String codigo, String mensagem) {
        this(categoria, codigo, mensagem, null);
    }

    public ErroAplicacao(Categoria categoria, String codigo, String mensagem, Long tentarNovamenteEmSegundos) {
        super(mensagem);
        this.categoria = categoria;
        this.codigo = codigo;
        this.tentarNovamenteEmSegundos = tentarNovamenteEmSegundos;
    }

    public static ErroAplicacao dadosInvalidos(String codigo, String mensagem) {
        return new ErroAplicacao(Categoria.DADOS_INVALIDOS, codigo, mensagem);
    }

    public static ErroAplicacao naoEncontrado(String mensagem) {
        return new ErroAplicacao(Categoria.NAO_ENCONTRADO, "NAO_ENCONTRADO", mensagem);
    }

    public static ErroAplicacao regra(String codigo, String mensagem) {
        return new ErroAplicacao(Categoria.REGRA_VIOLADA, codigo, mensagem);
    }

    public static ErroAplicacao conflito(String codigo, String mensagem) {
        return new ErroAplicacao(Categoria.CONFLITO, codigo, mensagem);
    }

    public static ErroAplicacao indisponivel(String codigo, String mensagem) {
        return new ErroAplicacao(Categoria.INDISPONIVEL, codigo, mensagem);
    }

    public Categoria categoria() {
        return categoria;
    }

    public String codigo() {
        return codigo;
    }

    public Long tentarNovamenteEmSegundos() {
        return tentarNovamenteEmSegundos;
    }
}
