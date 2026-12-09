package br.com.gestaofrota.compartilhado.api;

import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Todas as respostas de erro da API no formato Problem Details (RFC 9457), com o campo extra {@code codigo}
 * (docs/API.md §1.1). Erros inesperados nunca expõem detalhes internos ao cliente.
 */
@RestControllerAdvice
public class TratadorDeErros {

    private static final Logger log = LoggerFactory.getLogger(TratadorDeErros.class);

    @ExceptionHandler(ErroAplicacao.class)
    ResponseEntity<ProblemDetail> erroAplicacao(ErroAplicacao e) {
        HttpStatus status = status(e.categoria());
        var resposta = ResponseEntity.status(status);
        if (e.tentarNovamenteEmSegundos() != null) {
            resposta.header(HttpHeaders.RETRY_AFTER, e.tentarNovamenteEmSegundos().toString());
        }
        return resposta.body(problema(status, e.codigo(), e.getMessage()));
    }

    /** Tradução das categorias do domínio para HTTP (docs/API.md §1.1). */
    static HttpStatus status(ErroAplicacao.Categoria categoria) {
        return switch (categoria) {
            case DADOS_INVALIDOS -> HttpStatus.BAD_REQUEST;
            case NAO_AUTENTICADO -> HttpStatus.UNAUTHORIZED;
            case PERMISSAO_NEGADA -> HttpStatus.FORBIDDEN;
            case NAO_ENCONTRADO -> HttpStatus.NOT_FOUND;
            case CONFLITO -> HttpStatus.CONFLICT;
            case REGRA_VIOLADA -> HttpStatus.UNPROCESSABLE_CONTENT;
            case MUITAS_TENTATIVAS -> HttpStatus.TOO_MANY_REQUESTS;
            case EXPIRADO -> HttpStatus.GONE;
            case INDISPONIVEL -> HttpStatus.SERVICE_UNAVAILABLE;
        };
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> dadosInvalidos(MethodArgumentNotValidException e) {
        Map<String, String> campos = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors().forEach(f -> campos.putIfAbsent(f.getField(), f.getDefaultMessage()));
        ProblemDetail p = problema(HttpStatus.BAD_REQUEST, "DADOS_INVALIDOS", "Há campos inválidos.");
        p.setProperty("campos", campos);
        return ResponseEntity.badRequest().body(p);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ProblemDetail> corpoInvalido(Exception e) {
        return ResponseEntity.badRequest()
            .body(problema(HttpStatus.BAD_REQUEST, "DADOS_INVALIDOS", "A requisição está malformada."));
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    ResponseEntity<ProblemDetail> versao(ObjectOptimisticLockingFailureException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problema(HttpStatus.CONFLICT, "VERSAO_DESATUALIZADA",
            "Outra pessoa alterou este registro. Recarregue para ver a versão atual."));
    }

    /** Arquivo maior que o limite de envio (anexos, etapa 10.8). */
    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    ResponseEntity<ProblemDetail> arquivoGrande(org.springframework.web.multipart.MaxUploadSizeExceededException e) {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(problema(HttpStatus.CONTENT_TOO_LARGE,
            "ARQUIVO_GRANDE", "O arquivo passa de 5 MB."));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ProblemDetail> metodo(HttpRequestMethodNotSupportedException e) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
            .body(problema(HttpStatus.METHOD_NOT_ALLOWED, "METODO_NAO_PERMITIDO", "Método não permitido."));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ProblemDetail> naoEncontrado(NoResourceFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(problema(HttpStatus.NOT_FOUND, "NAO_ENCONTRADO", "Recurso não encontrado."));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> inesperado(Exception e) {
        log.error("Erro inesperado", e);
        return ResponseEntity.internalServerError().body(problema(HttpStatus.INTERNAL_SERVER_ERROR, "ERRO_INTERNO",
            "Ocorreu um erro inesperado. Tente novamente."));
    }

    public static ProblemDetail problema(HttpStatus status, String codigo, String mensagem) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(status, mensagem);
        p.setTitle(status.getReasonPhrase());
        p.setProperty("codigo", codigo);
        return p;
    }
}
