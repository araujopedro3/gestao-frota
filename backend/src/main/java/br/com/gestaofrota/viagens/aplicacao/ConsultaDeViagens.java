package br.com.gestaofrota.viagens.aplicacao;

import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.frota.aplicacao.CaminhoesParaViagens;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import br.com.gestaofrota.usuarios.aplicacao.UsuariosParaOutrosModulos;
import br.com.gestaofrota.viagens.dominio.RegistroKm;
import br.com.gestaofrota.viagens.dominio.RegistroKmRepositorio;
import br.com.gestaofrota.viagens.dominio.Viagem;
import br.com.gestaofrota.viagens.dominio.ViagemRepositorio;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Leitura de viagens por papel (§6). São dois tipos de resultado diferentes: o do motorista NÃO TEM os campos
 * financeiros. Não é a API que "esconde" o frete; o dado nem sai daqui.
 */
@Service
public class ConsultaDeViagens {

    public record Pessoa(UUID id, String nome) {
    }

    public record CaminhaoResumido(UUID id, String placa, String modelo, Integer ultimaKm) {
    }

    public record AlertaKm(UUID id, int kmInformado, Integer kmEsperado, Integer diferenca) {
    }

    public record ViagemParaGestor(UUID id, long versao, Viagem.Status status, Pessoa motorista,
                                   CaminhaoResumido caminhao, String cliente, String origem, String destino,
                                   String carga, BigDecimal pesoKg, Integer kmInicial, Integer kmFinal,
                                   LocalDate dataSaida, LocalDate dataChegada, BigDecimal valorFrete,
                                   BigDecimal totalDespesas, BigDecimal totalRecebido, String observacoes,
                                   String motivoCancelamento, UUID iniciadoPor, UUID finalizadoPor,
                                   List<AlertaKm> alertas, String observacoesFinalizacao, Viagem.Detalhes detalhes,
                                   Viagem.ValoresDaCarga valores, Instant encerradaEm) {
    }

    /** {@code ultimaKm}: último KM conhecido do painel, só como referência ao digitar o KM de saída. */
    public record CaminhaoDoMotorista(String placa, String modelo, Integer ultimaKm) {
    }

    /** Lista EXATA de API.md §5.2. Acrescentar um campo aqui exige mudar o teste de contrato de propósito. */
    public record ViagemParaMotorista(UUID id, long versao, Viagem.Status status, CaminhaoDoMotorista caminhao,
                                      String cliente, String origem, String destino, String carga, BigDecimal pesoKg,
                                      Integer kmInicial, Integer kmFinal, LocalDate dataSaida, LocalDate dataChegada,
                                      String observacoes, String observacoesFinalizacao, Viagem.Detalhes detalhes,
                                      Instant encerradaEm) {
    }

    public enum SituacaoMotorista { ATUAIS, HISTORICO }

    public record Filtro(Viagem.Status status, UUID motoristaId, UUID caminhaoId, LocalDate de, LocalDate ate) {
    }

    static final int TAMANHO_MAXIMO = 200;

    private final ViagemRepositorio viagens;
    private final RegistroKmRepositorio registrosKm;
    private final CaminhoesParaViagens caminhoes;
    private final UsuariosParaOutrosModulos usuarios;
    private final RegrasFinanceirasDaViagem financeiro;

    ConsultaDeViagens(ViagemRepositorio viagens, RegistroKmRepositorio registrosKm, CaminhoesParaViagens caminhoes,
                      UsuariosParaOutrosModulos usuarios, RegrasFinanceirasDaViagem financeiro) {
        this.viagens = viagens;
        this.registrosKm = registrosKm;
        this.caminhoes = caminhoes;
        this.usuarios = usuarios;
        this.financeiro = financeiro;
    }

    // ------------------------------------------------------------------ gestor

    @Transactional(readOnly = true)
    public List<ViagemParaGestor> listarParaGestor(UsuarioAutenticado ator, Filtro f, int pagina, int tamanho) {
        ator.exigirGestor();
        List<Viagem> lista = viagens.filtrar(f.status(), f.motoristaId(), f.caminhaoId(), f.de(), f.ate(),
            PageRequest.of(Math.max(pagina, 0), limitar(tamanho)));
        return paraGestor(lista, false);
    }

    @Transactional(readOnly = true)
    public ViagemParaGestor detalharParaGestor(UsuarioAutenticado ator, UUID id) {
        ator.exigirGestor();
        return paraGestor(List.of(encontrar(id)), true).getFirst();
    }

    // ------------------------------------------------------------------ pull do gestor (Fase 6)

    /** Uso interno do pull do gestor (quem chama já conferiu o papel). */
    @Transactional(readOnly = true)
    public List<UUID> idsParaSincronizacao() {
        return viagens.findAll(org.springframework.data.domain.Sort.by("id")).stream().map(Viagem::getId).toList();
    }

    @Transactional(readOnly = true)
    public List<ViagemParaGestor> paraGestorPorIds(java.util.Collection<UUID> ids) {
        return ids.isEmpty() ? List.of() : paraGestor(viagens.findAllById(ids), true);
    }

    // ------------------------------------------------------------------ motorista

    @Transactional(readOnly = true)
    public List<ViagemParaMotorista> listarParaMotorista(UsuarioAutenticado ator, SituacaoMotorista situacao,
                                                         int pagina, int tamanho) {
        Set<Viagem.Status> status = situacao == SituacaoMotorista.HISTORICO
            ? EnumSet.of(Viagem.Status.CONCLUIDA, Viagem.Status.CANCELADA)
            : EnumSet.of(Viagem.Status.PLANEJADA, Viagem.Status.EM_ANDAMENTO);
        List<Viagem> lista = viagens.findByMotoristaIdAndStatusInOrderByDataSaidaDescCriadoEmDesc(ator.usuarioId(),
            status, PageRequest.of(Math.max(pagina, 0), limitar(tamanho)));
        Map<UUID, CaminhoesParaViagens.CaminhaoDaViagem> cams =
            caminhoes.buscarVarios(lista.stream().map(Viagem::getCaminhaoId).collect(Collectors.toSet()));
        return lista.stream().map(v -> paraMotorista(v, cams.get(v.getCaminhaoId()))).toList();
    }

    /** Viagem de outro motorista responde 404, igual a uma que não existe (V5; não confirma que o ID existe). */
    @Transactional(readOnly = true)
    public ViagemParaMotorista detalharParaMotorista(UsuarioAutenticado ator, UUID id) {
        Viagem v = encontrar(id);
        if (!v.pertenceA(ator.usuarioId())) {
            throw ErroAplicacao.naoEncontrado("Viagem não encontrada.");
        }
        return paraMotorista(v, caminhoes.buscar(v.getCaminhaoId()));
    }

    /** Usado pelas ações (iniciar, editar...) para devolver a viagem no formato de quem pediu. */
    Object paraQuem(UsuarioAutenticado ator, Viagem v) {
        return ator.ehGestor()
            ? paraGestor(List.of(v), true).getFirst()
            : paraMotorista(v, caminhoes.buscar(v.getCaminhaoId()));
    }

    // ------------------------------------------------------------------ montagem

    private List<ViagemParaGestor> paraGestor(List<Viagem> lista, boolean comAlertas) {
        Set<UUID> ids = lista.stream().map(Viagem::getId).collect(Collectors.toSet());
        Map<UUID, RegrasFinanceirasDaViagem.Totais> totais = financeiro.totais(ids);
        var cams = caminhoes.buscarVarios(lista.stream().map(Viagem::getCaminhaoId).collect(Collectors.toSet()));
        var pessoas = usuarios.buscarVarios(lista.stream().map(Viagem::getMotoristaId).collect(Collectors.toSet()));
        return lista.stream().map(v -> {
            var t = totais.getOrDefault(v.getId(), RegrasFinanceirasDaViagem.Totais.ZERO);
            var c = cams.get(v.getCaminhaoId());
            var p = pessoas.get(v.getMotoristaId());
            List<AlertaKm> alertas = comAlertas
                ? registrosKm.findByViagemIdAndSituacaoAlerta(v.getId(), RegistroKm.SituacaoAlerta.ABERTO).stream()
                    .map(r -> new AlertaKm(r.getId(), r.getKm(), r.getKmEsperado(), r.getDivergencia())).toList()
                : List.of();
            return new ViagemParaGestor(v.getId(), v.getVersao(), v.getStatus(), new Pessoa(p.id(), p.nome()),
                new CaminhaoResumido(c.id(), c.placa(), c.modelo(), c.ultimaKmConhecida()), v.getCliente(), v.getOrigem(), v.getDestino(),
                v.getCarga(), v.getPesoKg(), v.getKmInicial(), v.getKmFinal(), v.getDataSaida(), v.getDataChegada(),
                v.getValorFrete(), t.despesas(), t.recebido(), v.getObservacoes(), v.getMotivoCancelamento(),
                v.getIniciadoPor(), v.getFinalizadoPor(), alertas, v.getObservacoesFinalizacao(), v.getDetalhes(),
                v.getValores(), encerradaEm(v));
        }).toList();
    }

    static ViagemParaMotorista paraMotorista(Viagem v, CaminhoesParaViagens.CaminhaoDaViagem c) {
        return new ViagemParaMotorista(v.getId(), v.getVersao(), v.getStatus(),
            new CaminhaoDoMotorista(c.placa(), c.modelo(), c.ultimaKmConhecida()), v.getCliente(), v.getOrigem(), v.getDestino(),
            v.getCarga(), v.getPesoKg(), v.getKmInicial(), v.getKmFinal(), v.getDataSaida(), v.getDataChegada(),
            v.getObservacoes(), v.getObservacoesFinalizacao(), v.getDetalhes(),
            // Momento em que a viagem terminou (relógio do servidor): ordena as "Anteriores" do motorista.
            encerradaEm(v));
    }

    /** Momento em que a viagem terminou (relógio do servidor), ou null se ainda não terminou: ordena as listas. */
    static Instant encerradaEm(Viagem v) {
        return v.getCanceladoEm() != null ? v.getCanceladoEm() : v.getFinalizadoEm();
    }

    private Viagem encontrar(UUID id) {
        return viagens.findById(id).orElseThrow(() -> ErroAplicacao.naoEncontrado("Viagem não encontrada."));
    }

    private static int limitar(int tamanho) {
        return Math.min(Math.max(tamanho, 1), TAMANHO_MAXIMO);
    }
}
