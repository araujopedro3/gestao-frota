package br.com.gestaofrota.viagens.aplicacao;

import br.com.gestaofrota.frota.aplicacao.CaminhoesParaViagens;
import br.com.gestaofrota.viagens.dominio.Viagem;
import br.com.gestaofrota.viagens.dominio.ViagemRepositorio;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * O que o módulo {@code sincronizacao} precisa para montar o pull do motorista. Tudo já no formato do motorista
 * (sem frete) e já filtrado por ele: quem chama não tem como receber a viagem de outra pessoa.
 */
@Service
public class ViagensParaSincronizacao {

    /**
     * Viagem no formato EXATO do motorista (API.md §5.2), já com texto onde a API usa texto. São as mesmas chaves
     * do {@code ViagemMotoristaDto}: o teste de contrato confere as duas saídas.
     */
    public record ViagemDoMotorista(UUID id, long versao, String status, CaminhaoDoMotorista caminhao, String cliente,
                                    String origem, String destino, String carga, String pesoKg, Integer kmInicial,
                                    Integer kmFinal, java.time.LocalDate dataSaida, java.time.LocalDate dataChegada,
                                    String observacoes, String observacoesFinalizacao, String coletaLocal,
                                    String coletaEndereco, String coletaInfo, String entregaLocal,
                                    String entregaEndereco, String entregaInfo,
                                    java.time.LocalDate dataPrevistaEntrega, Instant encerradaEm) {

        static ViagemDoMotorista de(ConsultaDeViagens.ViagemParaMotorista v) {
            var d = v.detalhes();
            return new ViagemDoMotorista(v.id(), v.versao(), v.status().name(),
                new CaminhaoDoMotorista(v.caminhao().placa(), v.caminhao().modelo(), v.caminhao().ultimaKm()), v.cliente(), v.origem(),
                v.destino(), v.carga(), br.com.gestaofrota.compartilhado.dominio.Dinheiro.texto(v.pesoKg()),
                v.kmInicial(), v.kmFinal(), v.dataSaida(), v.dataChegada(), v.observacoes(),
                v.observacoesFinalizacao(), d.coletaLocal(), d.coletaEndereco(), d.coletaInfo(), d.entregaLocal(), d.entregaEndereco(), d.entregaInfo(),
                d.dataPrevistaEntrega(), v.encerradaEm());
        }
    }

    public record CaminhaoDoMotorista(String placa, String modelo, Integer ultimaKm) {
    }

    /** Evento do histórico como o motorista vê: tipo e hora, sem detalhes nem autor. */
    public record HistoricoParaMotorista(UUID id, UUID viagemId, String evento, Instant ocorridoEm) {
    }

    /** Como a transição ficou registrada: para montar o conflito quando o aparelho pede outros valores. */
    public record TransicaoRegistrada(Integer km, java.time.LocalDate data, UUID por, Instant em) {
    }

    private final ViagemRepositorio viagens;
    private final CaminhoesParaViagens caminhoes;
    private final JdbcClient jdbc;

    ViagensParaSincronizacao(ViagemRepositorio viagens, CaminhoesParaViagens caminhoes, JdbcClient jdbc) {
        this.viagens = viagens;
        this.caminhoes = caminhoes;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public TransicaoRegistrada transicao(UUID viagemId, boolean inicio) {
        Viagem v = viagens.findById(viagemId).orElseThrow(() -> br.com.gestaofrota.compartilhado.dominio.ErroAplicacao
            .naoEncontrado("Viagem não encontrada."));
        return inicio ? new TransicaoRegistrada(v.getKmInicial(), v.getDataSaida(), v.getIniciadoPor(), v.getAtualizadoEm())
            : new TransicaoRegistrada(v.getKmFinal(), v.getDataChegada(), v.getFinalizadoPor(), v.getAtualizadoEm());
    }

    @Transactional(readOnly = true)
    public List<UUID> idsDoMotorista(UUID motoristaId) {
        return jdbc.sql("SELECT id FROM viagens WHERE motorista_id = :m ORDER BY id").param("m", motoristaId)
            .query(UUID.class).list();
    }

    @Transactional(readOnly = true)
    public List<UUID> idsDoHistoricoDoMotorista(UUID motoristaId) {
        return jdbc.sql("""
                SELECT h.id FROM historico_viagens h JOIN viagens v ON v.id = h.viagem_id
                 WHERE v.motorista_id = :m AND h.visivel_motorista ORDER BY h.id
                """).param("m", motoristaId).query(UUID.class).list();
    }

    /** As viagens pedidas que AINDA são deste motorista. As ausentes no resultado saíram da visão dele. */
    @Transactional(readOnly = true)
    public Map<UUID, ViagemDoMotorista> doMotorista(Collection<UUID> ids, UUID motoristaId) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<Viagem> lista = viagens.findAllById(ids).stream().filter(v -> v.pertenceA(motoristaId)).toList();
        var cams = caminhoes.buscarVarios(lista.stream().map(Viagem::getCaminhaoId).collect(Collectors.toSet()));
        Map<UUID, ViagemDoMotorista> r = new LinkedHashMap<>();
        lista.forEach(v -> r.put(v.getId(),
            ViagemDoMotorista.de(ConsultaDeViagens.paraMotorista(v, cams.get(v.getCaminhaoId())))));
        return r;
    }

    /** Eventos visíveis ao motorista, de viagens que são dele. */
    @Transactional(readOnly = true)
    public Map<UUID, HistoricoParaMotorista> historicoDoMotorista(Collection<UUID> ids, UUID motoristaId) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, HistoricoParaMotorista> r = new LinkedHashMap<>();
        jdbc.sql("""
                SELECT h.id, h.viagem_id, h.evento, h.ocorrido_em
                  FROM historico_viagens h JOIN viagens v ON v.id = h.viagem_id
                 WHERE h.id IN (:ids) AND v.motorista_id = :m AND h.visivel_motorista
                """)
            .param("ids", List.copyOf(ids)).param("m", motoristaId)
            .query((rs, i) -> new HistoricoParaMotorista(rs.getObject("id", UUID.class),
                rs.getObject("viagem_id", UUID.class), rs.getString("evento"),
                rs.getObject("ocorrido_em", OffsetDateTime.class).toInstant()))
            .list().forEach(h -> r.put(h.id(), h));
        return r;
    }
}
