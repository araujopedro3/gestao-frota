package br.com.gestaofrota.relatorios.api;

import br.com.gestaofrota.relatorios.aplicacao.FichaDaViagem;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Uma viagem em Excel, só para o gestor (etapa 10.6): dados e resultado numa aba, despesas e recebimentos em
 * outras. Despesas canceladas e recebimentos estornados aparecem, marcados, e ficam fora dos totais. Dinheiro
 * vai como número com formato de moeda, a partir do BigDecimal (como a planilha do painel).
 */
final class PlanilhaDaViagem {

    static final Map<String, String> NOME_STATUS = Map.of("PLANEJADA", "Planejada", "EM_ANDAMENTO", "Em andamento",
        "CONCLUIDA", "Concluída", "CANCELADA", "Cancelada");
    static final Map<String, String> NOME_FORMA = Map.of("PIX", "Pix", "DINHEIRO", "Dinheiro", "TRANSFERENCIA",
        "Transferência", "BOLETO", "Boleto", "CHEQUE", "Cheque", "CARTAO", "Cartão", "OUTRO", "Outro");

    private PlanilhaDaViagem() {
    }

    static void escrever(FichaDaViagem.Ficha f, OutputStream saida) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            var e = new PlanilhaDoPainel.Estilos(wb);
            viagem(wb.createSheet("Viagem"), f, e);
            despesas(wb.createSheet("Despesas"), f, e);
            recebimentos(wb.createSheet("Recebimentos"), f, e);
            wb.write(saida);
        }
    }

    private static void viagem(Sheet s, FichaDaViagem.Ficha f, PlanilhaDoPainel.Estilos e) {
        var v = f.viagem();
        var ind = f.indicadores();
        PlanilhaDoPainel.titulo(s, 0, "Viagem " + v.origem() + " → " + v.destino(), e);
        var l = new Linhas(s, 2);
        l.texto("Situação", NOME_STATUS.getOrDefault(v.status(), v.status()));
        l.texto("Cliente", v.cliente());
        l.texto("Origem", v.origem());
        l.texto("Destino", v.destino());
        l.texto("Coleta", juntar(v.coletaLocal(), v.coletaEndereco(), v.coletaInfo()));
        l.texto("Entrega", juntar(v.entregaLocal(), v.entregaEndereco(), v.entregaInfo()));
        l.texto("Placa", v.placa());
        l.texto("Modelo", v.modelo());
        l.texto("Motorista", v.motorista());
        l.texto("Carga", v.carga());
        l.numero("Peso (kg)", v.pesoKg(), e.decimal());
        l.data("Data de saída", v.dataSaida(), e.data());
        l.data("Data de chegada", v.dataChegada(), e.data());
        l.data("Entrega prevista", v.dataPrevistaEntrega(), e.data());
        l.numero("KM inicial", inteiro(v.kmInicial()), e.inteiro());
        l.numero("KM final", inteiro(v.kmFinal()), e.inteiro());
        l.numero("KM rodados", inteiro(ind.km()), e.inteiro());
        l.pular();
        l.numero("Frete", v.frete(), e.moeda());
        l.numero("Despesas", ind.despesas(), e.moeda());
        l.numero("Lucro", ind.lucro(), e.moeda());
        l.numero("Margem (%)", ind.margemPercentual(), e.decimal());
        l.numero("Recebido", ind.recebido(), e.moeda());
        l.numero("A receber", ind.aReceber(), e.moeda());
        l.numero("Frete por km", ind.fretePorKm(), e.moeda());
        l.numero("Custo por km", ind.custoPorKm(), e.moeda());
        l.numero("Consumo (km/L)", ind.consumoKmPorLitro(), e.decimal());
        l.numero("Valor da carga", v.valorCarga(), e.moeda());
        l.numero("Outros valores", v.outrosValores(), e.moeda());
        l.texto("Descrição de outros valores", v.outrosValoresDescricao());
        l.pular();
        l.texto("Observações", v.observacoes());
        l.texto("Observação na chegada", v.observacoesFinalizacao());
        if (v.motivoCancelamento() != null) {
            l.texto("Motivo do cancelamento", v.motivoCancelamento());
        }
        PlanilhaDoPainel.larguras(s, 28, 48);
    }

    private static void despesas(Sheet s, FichaDaViagem.Ficha f, PlanilhaDoPainel.Estilos e) {
        PlanilhaDoPainel.cabecalho(s, e, "Data", "Categoria", "Valor", "Litros", "Descrição", "Lançada por",
            "Situação", "Responsável (multa)");
        int i = 1;
        for (var d : f.despesas()) {
            Row r = s.createRow(i++);
            PlanilhaDoPainel.data(r, 0, d.data(), e.data());
            r.createCell(1).setCellValue(PlanilhaDoPainel.NOME_CATEGORIA.getOrDefault(d.categoria(), d.categoria()));
            PlanilhaDoPainel.numero(r, 2, d.valor(), e.moeda());
            if (d.litros() != null) {
                PlanilhaDoPainel.numero(r, 3, d.litros(), e.decimal());
            }
            r.createCell(4).setCellValue(vazio(d.descricao()));
            r.createCell(5).setCellValue(vazio(d.lancadaPor()));
            r.createCell(6).setCellValue(d.cancelada() ? "Cancelada: " + d.motivoCancelamento() : "Válida");
            r.createCell(7).setCellValue(vazio(d.responsavel()));
        }
        PlanilhaDoPainel.larguras(s, 12, 24, 14, 10, 36, 22, 36, 22);
        s.createFreezePane(0, 1);
    }

    private static void recebimentos(Sheet s, FichaDaViagem.Ficha f, PlanilhaDoPainel.Estilos e) {
        PlanilhaDoPainel.cabecalho(s, e, "Data", "Forma", "Valor", "Descrição", "Situação");
        int i = 1;
        for (var rec : f.recebimentos()) {
            Row r = s.createRow(i++);
            PlanilhaDoPainel.data(r, 0, rec.data(), e.data());
            r.createCell(1).setCellValue(NOME_FORMA.getOrDefault(rec.forma(), rec.forma()));
            PlanilhaDoPainel.numero(r, 2, rec.valor(), e.moeda());
            r.createCell(3).setCellValue(vazio(rec.descricao()));
            r.createCell(4).setCellValue(rec.estornado() ? "Estornado: " + rec.motivoEstorno() : "Válido");
        }
        PlanilhaDoPainel.larguras(s, 12, 16, 14, 36, 36);
        s.createFreezePane(0, 1);
    }

    // ------------------------------------------------------------------ apoio

    /** Linhas "rótulo | valor" da aba Viagem. */
    private static final class Linhas {
        private final Sheet s;
        private int i;

        Linhas(Sheet s, int inicio) {
            this.s = s;
            this.i = inicio;
        }

        void texto(String rotulo, String valor) {
            Row r = s.createRow(i++);
            r.createCell(0).setCellValue(rotulo);
            r.createCell(1).setCellValue(vazio(valor));
        }

        void numero(String rotulo, BigDecimal valor, CellStyle estilo) {
            Row r = s.createRow(i++);
            r.createCell(0).setCellValue(rotulo);
            PlanilhaDoPainel.numero(r, 1, valor, estilo);
        }

        void data(String rotulo, LocalDate valor, CellStyle estilo) {
            Row r = s.createRow(i++);
            r.createCell(0).setCellValue(rotulo);
            if (valor == null) {
                r.createCell(1).setCellValue("—");
            } else {
                PlanilhaDoPainel.data(r, 1, valor, estilo);
            }
        }

        void pular() {
            i++;
        }
    }

    private static BigDecimal inteiro(Integer n) {
        return n == null ? null : BigDecimal.valueOf(n);
    }

    private static String vazio(String texto) {
        return texto == null || texto.isBlank() ? "—" : texto;
    }

    private static String juntar(String... partes) {
        String r = String.join(", ", java.util.Arrays.stream(partes).filter(p -> p != null && !p.isBlank()).toList());
        return r.isEmpty() ? null : r;
    }
}
