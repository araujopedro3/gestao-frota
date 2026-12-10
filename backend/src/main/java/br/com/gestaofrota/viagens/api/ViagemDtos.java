package br.com.gestaofrota.viagens.api;

import br.com.gestaofrota.compartilhado.dominio.Dinheiro;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.viagens.aplicacao.ConsultaDeViagens;
import br.com.gestaofrota.viagens.aplicacao.HistoricoDeViagens;
import br.com.gestaofrota.viagens.aplicacao.Resultado;
import br.com.gestaofrota.viagens.dominio.Viagem;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** DTOs por papel (docs/API.md §5). Dinheiro e peso saem como texto decimal ("10000.00"). */
final class ViagemDtos {

    private ViagemDtos() {
    }

    record PessoaDto(UUID id, String nome) {
    }

    record CaminhaoGestorDto(UUID id, String placa, String modelo, Integer ultimaKm) {
    }

    record AlertaKmDto(UUID id, int kmInformado, Integer kmEsperado, Integer diferenca) {
    }

    /** API.md §5.1. */
    record ViagemGestorDto(UUID id, long versao, Viagem.Status status, PessoaDto motorista, CaminhaoGestorDto caminhao,
                           String cliente, String origem, String destino, String carga, String pesoKg,
                           Integer kmInicial, Integer kmFinal, LocalDate dataSaida, LocalDate dataChegada,
                           String valorFrete, String totalDespesas, String totalRecebido, String observacoes,
                           String motivoCancelamento, UUID iniciadoPor, UUID finalizadoPor,
                           List<AlertaKmDto> alertas, String observacoesFinalizacao, String coletaLocal, String coletaEndereco, String coletaInfo,
                           String entregaLocal, String entregaEndereco, String entregaInfo, LocalDate dataPrevistaEntrega,
                           String valorCarga, String outrosValores, String outrosValoresDescricao,
                           Instant encerradaEm) {

        static ViagemGestorDto de(ConsultaDeViagens.ViagemParaGestor v) {
            var d = v.detalhes();
            return new ViagemGestorDto(v.id(), v.versao(), v.status(), new PessoaDto(v.motorista().id(),
                v.motorista().nome()), new CaminhaoGestorDto(v.caminhao().id(), v.caminhao().placa(),
                v.caminhao().modelo(), v.caminhao().ultimaKm()), v.cliente(), v.origem(), v.destino(), v.carga(), Dinheiro.texto(v.pesoKg()),
                v.kmInicial(), v.kmFinal(), v.dataSaida(), v.dataChegada(), Dinheiro.texto(v.valorFrete()),
                Dinheiro.texto(v.totalDespesas()), Dinheiro.texto(v.totalRecebido()), v.observacoes(),
                v.motivoCancelamento(), v.iniciadoPor(), v.finalizadoPor(),
                v.alertas().stream().map(a -> new AlertaKmDto(a.id(), a.kmInformado(), a.kmEsperado(), a.diferenca()))
                    .toList(), v.observacoesFinalizacao(), d.coletaLocal(), d.coletaEndereco(), d.coletaInfo(), d.entregaLocal(), d.entregaEndereco(), d.entregaInfo(),
                d.dataPrevistaEntrega(), Dinheiro.texto(v.valores().valorCarga()),
                Dinheiro.texto(v.valores().outrosValores()), v.valores().outrosValoresDescricao(), v.encerradaEm());
        }
    }

    record CaminhaoMotoristaDto(String placa, String modelo, Integer ultimaKm) {
    }

    /** API.md §5.2: lista EXATA de chaves. O teste de contrato falha se aparecer qualquer outra. */
    record ViagemMotoristaDto(UUID id, long versao, Viagem.Status status, CaminhaoMotoristaDto caminhao, String cliente,
                              String origem, String destino, String carga, String pesoKg, Integer kmInicial,
                              Integer kmFinal, LocalDate dataSaida, LocalDate dataChegada, String observacoes,
                              String observacoesFinalizacao, String coletaLocal, String coletaEndereco, String coletaInfo,
                           String entregaLocal, String entregaEndereco, String entregaInfo, LocalDate dataPrevistaEntrega,
                              Instant encerradaEm) {

        static ViagemMotoristaDto de(ConsultaDeViagens.ViagemParaMotorista v) {
            var d = v.detalhes();
            return new ViagemMotoristaDto(v.id(), v.versao(), v.status(),
                new CaminhaoMotoristaDto(v.caminhao().placa(), v.caminhao().modelo(),
                    v.caminhao().ultimaKm()), v.cliente(), v.origem(),
                v.destino(), v.carga(), Dinheiro.texto(v.pesoKg()), v.kmInicial(), v.kmFinal(), v.dataSaida(),
                v.dataChegada(), v.observacoes(), v.observacoesFinalizacao(), d.coletaLocal(), d.coletaEndereco(), d.coletaInfo(), d.entregaLocal(), d.entregaEndereco(), d.entregaInfo(),
                d.dataPrevistaEntrega(), v.encerradaEm());
        }
    }

    /** Resposta das ações: a viagem e os avisos que não bloquearam (ex.: KM_DIVERGENTE). */
    record AcaoDto<T>(T viagem, List<String> avisos) {

        static AcaoDto<ViagemGestorDto> gestor(Resultado<?> r) {
            return new AcaoDto<>(ViagemGestorDto.de((ConsultaDeViagens.ViagemParaGestor) r.viagem()), r.avisos());
        }

        static AcaoDto<ViagemMotoristaDto> motorista(Resultado<?> r) {
            return new AcaoDto<>(ViagemMotoristaDto.de((ConsultaDeViagens.ViagemParaMotorista) r.viagem()), r.avisos());
        }
    }

    record HistoricoGestorDto(UUID id, String evento, Map<String, Object> detalhes, PessoaDto usuario,
                              Instant ocorridoEm) {

        static HistoricoGestorDto de(HistoricoDeViagens.ItemHistorico h) {
            return new HistoricoGestorDto(h.id(), h.evento(), h.detalhes(), new PessoaDto(h.usuarioId(), h.usuarioNome()),
                h.ocorridoEm());
        }
    }

    /** O motorista vê só o tipo do evento e quando aconteceu; os detalhes podem ter dados administrativos. */
    record HistoricoMotoristaDto(UUID id, String evento, Instant ocorridoEm) {

        static HistoricoMotoristaDto de(HistoricoDeViagens.ItemHistorico h) {
            return new HistoricoMotoristaDto(h.id(), h.evento(), h.ocorridoEm());
        }
    }

    static int km(Integer km, String campo) {
        if (km == null) {
            throw ErroAplicacao.dadosInvalidos("KM_OBRIGATORIO", "Informe o " + campo + ".");
        }
        return km;
    }
}
