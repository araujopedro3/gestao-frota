package br.com.gestaofrota.operacao;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.gestaofrota.usuarios.ClienteApi;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;

/**
 * Monta pessoas, caminhões e viagens pela API real, como o aplicativo faria. Cada chamada cria dados novos e
 * independentes (placas e e-mails aleatórios), então os testes não dependem da ordem de execução.
 */
public class Cenario {

    private static final AtomicReference<ClienteApi.Sessao> GESTOR = new AtomicReference<>();
    private static final AtomicReference<String> EMAIL_GESTOR = new AtomicReference<>();
    private static final Random SORTE = new Random();

    public final ClienteApi api;
    private final JdbcClient jdbc;

    public Cenario(MockMvc mvc, JdbcClient jdbc) {
        this.api = new ClienteApi(mvc);
        this.jdbc = jdbc;
    }

    public static LocalDate hoje() {
        return LocalDate.now(ZoneId.of("America/Sao_Paulo"));
    }

    /** O primeiro cadastro deste banco (contexto próprio dos testes de operação) vira o gestor. */
    public synchronized String gestor() throws Exception {
        if (GESTOR.get() == null) {
            String email = ClienteApi.emailUnico("gestor-operacao");
            api.cadastrar("Gestora Operação", email, ClienteApi.SENHA, ClienteApi.ipUnico())
                .andExpect(status().isCreated());
            GESTOR.set(api.entrar(email, ClienteApi.SENHA));
            EMAIL_GESTOR.set(email);
        }
        return GESTOR.get().tokenAcesso();
    }

    /** O mesmo gestor entrando num aparelho novo (ex.: o celular e o computador do escritório, cada um offline). */
    public synchronized ClienteApi.Sessao gestorNoAparelho() throws Exception {
        gestor();
        return api.entrar(EMAIL_GESTOR.get(), ClienteApi.SENHA, UUID.randomUUID());
    }

    public ClienteApi.Sessao motorista(String nome) throws Exception {
        String gestor = gestor(); // antes do cadastro: num banco vazio, o primeiro cadastro vira gestor (U2)
        String email = ClienteApi.emailUnico("motorista");
        api.cadastrar(nome, email, ClienteApi.SENHA, ClienteApi.ipUnico()).andExpect(status().isCreated());
        UUID id = jdbc.sql("SELECT id FROM usuarios WHERE email = :e").param("e", email).query(UUID.class).single();
        api.postCom(gestor, "/api/gestor/usuarios/" + id + "/aprovar", null)
            .andExpect(status().isOk());
        return api.entrar(email, ClienteApi.SENHA);
    }

    public static String placaAleatoria() {
        String letras = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
        return "" + letras.charAt(SORTE.nextInt(26)) + letras.charAt(SORTE.nextInt(26))
            + letras.charAt(SORTE.nextInt(26)) + SORTE.nextInt(10) + letras.charAt(SORTE.nextInt(26))
            + SORTE.nextInt(10) + SORTE.nextInt(10);
    }

    public JsonNode caminhao(Integer kmAtual) throws Exception {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("placa", placaAleatoria());
        corpo.put("modelo", "Scania R450");
        corpo.put("ano", 2020);
        corpo.put("capacidadeKg", "25000.00");
        corpo.put("kmAtual", kmAtual);
        return api.ler(api.postCom(gestor(), "/api/gestor/caminhoes", corpo).andExpect(status().isCreated()));
    }

    public static Map<String, Object> dadosViagem(UUID motorista, String caminhao, String frete) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("motoristaId", motorista.toString());
        corpo.put("caminhaoId", caminhao);
        corpo.put("cliente", "Cooperativa Agrícola");
        corpo.put("origem", "Rio Verde/GO");
        corpo.put("destino", "Santos/SP");
        corpo.put("carga", "Soja a granel");
        corpo.put("pesoKg", "24000.00");
        corpo.put("valorFrete", frete);
        return corpo;
    }

    /** Viagem PLANEJADA com caminhão novo (KM 100000) e o frete dado. Devolve o corpo da resposta ({viagem, avisos}). */
    public JsonNode viagem(ClienteApi.Sessao motorista, String frete) throws Exception {
        String caminhao = caminhao(100_000).get("id").asString();
        return api.ler(api.postCom(gestor(), "/api/gestor/viagens", dadosViagem(motorista.usuarioId(), caminhao,
            frete)).andExpect(status().isCreated()));
    }

    public void iniciar(ClienteApi.Sessao motorista, String viagemId, int km) throws Exception {
        api.postCom(motorista.tokenAcesso(), "/api/motorista/viagens/" + viagemId + "/iniciar",
            Map.of("kmInicial", km, "dataSaida", hoje().toString())).andExpect(status().isOk());
    }

    public void finalizar(ClienteApi.Sessao motorista, String viagemId, int km) throws Exception {
        api.postCom(motorista.tokenAcesso(), "/api/motorista/viagens/" + viagemId + "/finalizar",
            Map.of("kmFinal", km, "dataChegada", hoje().toString())).andExpect(status().isOk());
    }
}
