package br.com.gestaofrota.relatorios.api;

import br.com.gestaofrota.relatorios.aplicacao.PainelDoGestor;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormat;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * O painel em Excel: uma aba por quadro do painel, com os MESMOS números da tela (vêm do mesmo PainelDoGestor).
 * Dinheiro vai como NÚMERO com formato de moeda (dá para somar e filtrar no Excel), criado a partir do BigDecimal,
 * nunca de um double calculado: o valor gravado é o do banco.
 */
final class PlanilhaDoPainel {

    static final Map<String, String> NOME_CATEGORIA = Map.of("COMBUSTIVEL", "Combustível", "PEDAGIO", "Pedágio",
        "ALIMENTACAO", "Alimentação", "HOSPEDAGEM", "Hospedagem", "MANUTENCAO", "Manutenção",
        "CHAPA", "Chapa (carga e descarga)", "MULTA", "Multa", "OUTROS", "Outros", "TROCA_PECAS", "Troca de peças",
        "REPARO", "Reparos");
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private PlanilhaDoPainel() {
    }

    static void escrever(PainelDoGestor.Painel p, OutputStream saida) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Estilos e = new Estilos(wb);
            resumo(wb.createSheet("Resumo"), p, e);
            mensal(wb.createSheet("Mensal"), p, e);
            categorias(wb.createSheet("Despesas por categoria"), p, e);
            grupos(wb.createSheet("Por caminhão"), "Caminhão", p.porCaminhao(), e, true);
            grupos(wb.createSheet("Por motorista"), "Motorista", p.porMotorista(), e, false);
            viagens(wb.createSheet("Viagens"), p, e);
            wb.write(saida);
        }
    }

    private static void resumo(Sheet s, PainelDoGestor.Painel p, Estilos e) {
        var r = p.resultado();
        int i = 0;
        titulo(s, i++, "Painel da frota, de " + DATA.format(p.filtro().de()) + " a " + DATA.format(p.filtro().ate()), e);
        i++;
        i = linha(s, i, "Viagens concluídas no período", r.viagens(), e.inteiro);
        i = linha(s, i, "Frete total", r.frete(), e.moeda);
        i = linha(s, i, "Despesas totais", r.despesas(), e.moeda);
        i = linha(s, i, "Lucro operacional", r.lucro(), e.moeda);
        i = linha(s, i, "Margem (%)", r.margemPercentual(), e.decimal);
        i = linha(s, i, "KM rodados", r.km(), e.inteiro);
        i = linha(s, i, "Frete por km", r.fretePorKm(), e.moeda);
        i = linha(s, i, "Custo por km", r.custoPorKm(), e.moeda);
        i = linha(s, i, "Consumo (km/L)", r.consumoKmPorLitro(), e.decimal);
        i++;
        i = linha(s, i, "Recebimentos no período", p.caixa().recebimentos(), e.moeda);
        i = linha(s, i, "Despesas pagas no período", p.caixa().despesasPagas(), e.moeda);
        i = linha(s, i, "Saldo de caixa", p.caixa().saldo(), e.moeda);
        i = linha(s, i, "A receber (geral, hoje)", p.aReceberGeral(), e.moeda);
        i++;
        i = linha(s, i, "Viagens em andamento", p.emAndamento().viagens(), e.inteiro);
        i = linha(s, i, "Frete das viagens em andamento", p.emAndamento().frete(), e.moeda);
        i = linha(s, i, "Viagens planejadas", p.planejadas().viagens(), e.inteiro);
        linha(s, i, "Frete das viagens planejadas", p.planejadas().frete(), e.moeda);
        s.setColumnWidth(0, 36 * 256);
        s.setColumnWidth(1, 18 * 256);
    }

    private static void mensal(Sheet s, PainelDoGestor.Painel p, Estilos e) {
        cabecalho(s, e, "Mês", "Frete", "Despesas", "Lucro");
        int i = 1;
        for (var m : p.mensal()) {
            Row r = s.createRow(i++);
            r.createCell(0).setCellValue(String.format("%02d/%d", m.mes().getMonthValue(), m.mes().getYear()));
            numero(r, 1, m.frete(), e.moeda);
            numero(r, 2, m.despesas(), e.moeda);
            numero(r, 3, m.lucro(), e.moeda);
        }
        larguras(s, 12, 16, 16, 16);
    }

    private static void categorias(Sheet s, PainelDoGestor.Painel p, Estilos e) {
        cabecalho(s, e, "Categoria", "Total");
        int i = 1;
        for (var c : p.porCategoria()) {
            Row r = s.createRow(i++);
            r.createCell(0).setCellValue(NOME_CATEGORIA.getOrDefault(c.categoria(), c.categoria()));
            numero(r, 1, c.total(), e.moeda);
        }
        larguras(s, 28, 16);
    }

    private static void grupos(Sheet s, String rotulo, List<PainelDoGestor.Grupo> grupos, Estilos e, boolean consumo) {
        if (consumo) {
            cabecalho(s, e, rotulo, "Modelo", "Viagens", "KM", "Frete", "Despesas", "Lucro", "Margem (%)", "Frete/km",
                "Custo/km", "Consumo (km/L)");
        } else {
            cabecalho(s, e, rotulo, "Viagens", "KM", "Frete", "Despesas", "Lucro", "Margem (%)", "Frete/km", "Custo/km");
        }
        int i = 1;
        for (var g : grupos) {
            var res = g.resultado();
            Row r = s.createRow(i++);
            int c = 0;
            r.createCell(c++).setCellValue(g.nome());
            if (consumo) {
                r.createCell(c++).setCellValue(g.detalhe());
            }
            numero(r, c++, BigDecimal.valueOf(res.viagens()), e.inteiro);
            numero(r, c++, BigDecimal.valueOf(res.km()), e.inteiro);
            numero(r, c++, res.frete(), e.moeda);
            numero(r, c++, res.despesas(), e.moeda);
            numero(r, c++, res.lucro(), e.moeda);
            numero(r, c++, res.margemPercentual(), e.decimal);
            numero(r, c++, res.fretePorKm(), e.moeda);
            numero(r, c++, res.custoPorKm(), e.moeda);
            if (consumo) {
                numero(r, c, res.consumoKmPorLitro(), e.decimal);
            }
        }
        larguras(s, 24, 18, 10, 10, 16, 16, 16, 12, 12, 12, 14);
    }

    private static void viagens(Sheet s, PainelDoGestor.Painel p, Estilos e) {
        cabecalho(s, e, "Chegada", "Origem", "Destino", "Placa", "Motorista", "KM", "Frete", "Despesas", "Lucro",
            "Recebido");
        int i = 1;
        for (var v : p.viagens()) {
            Row r = s.createRow(i++);
            data(r, 0, v.dataChegada(), e.data);
            r.createCell(1).setCellValue(v.origem());
            r.createCell(2).setCellValue(v.destino());
            r.createCell(3).setCellValue(v.placa());
            r.createCell(4).setCellValue(v.motorista());
            numero(r, 5, v.km() == null ? null : BigDecimal.valueOf(v.km()), e.inteiro);
            numero(r, 6, v.frete(), e.moeda);
            numero(r, 7, v.despesas(), e.moeda);
            numero(r, 8, v.lucro(), e.moeda);
            numero(r, 9, v.recebido(), e.moeda);
        }
        larguras(s, 12, 22, 22, 10, 22, 10, 16, 16, 16, 16);
        s.createFreezePane(0, 1);
    }

    // ------------------------------------------------------------------ apoio

    private record Estilos(CellStyle moeda, CellStyle decimal, CellStyle inteiro, CellStyle data, CellStyle cabecalho,
                           CellStyle titulo) {
        Estilos(XSSFWorkbook wb) {
            this(estilo(wb, "\"R$\" #,##0.00;[Red]-\"R$\" #,##0.00"), estilo(wb, "#,##0.00"), estilo(wb, "#,##0"),
                estilo(wb, "dd/mm/yyyy"), negrito(wb, false), negrito(wb, true));
        }

        private static CellStyle estilo(XSSFWorkbook wb, String formato) {
            DataFormat df = wb.createDataFormat();
            CellStyle c = wb.createCellStyle();
            c.setDataFormat(df.getFormat(formato));
            return c;
        }

        private static CellStyle negrito(XSSFWorkbook wb, boolean grande) {
            Font f = wb.createFont();
            f.setBold(true);
            if (grande) {
                f.setFontHeightInPoints((short) 14);
            }
            CellStyle c = wb.createCellStyle();
            c.setFont(f);
            if (!grande) {
                c.setBorderBottom(BorderStyle.THIN);
            }
            return c;
        }
    }

    private static void titulo(Sheet s, int linha, String texto, Estilos e) {
        Cell c = s.createRow(linha).createCell(0);
        c.setCellValue(texto);
        c.setCellStyle(e.titulo());
    }

    private static void cabecalho(Sheet s, Estilos e, String... nomes) {
        Row r = s.createRow(0);
        for (int i = 0; i < nomes.length; i++) {
            Cell c = r.createCell(i);
            c.setCellValue(nomes[i]);
            c.setCellStyle(e.cabecalho());
        }
    }

    private static int linha(Sheet s, int i, String rotulo, Object valor, CellStyle estilo) {
        Row r = s.createRow(i);
        r.createCell(0).setCellValue(rotulo);
        BigDecimal v = valor == null ? null : valor instanceof BigDecimal b ? b : new BigDecimal(valor.toString());
        numero(r, 1, v, estilo);
        return i + 1;
    }

    /** Vazio (célula em branco com "—") quando não há base para o cálculo: nunca um zero inventado. */
    private static void numero(Row r, int coluna, BigDecimal v, CellStyle estilo) {
        Cell c = r.createCell(coluna);
        if (v == null) {
            c.setCellValue("—");
            return;
        }
        // O Excel guarda número em ponto flutuante de 64 bits: com até 15 dígitos (NUMERIC(15,2)) o valor
        // exibido é exato. A conversão parte do texto do BigDecimal, não de uma conta em double.
        c.setCellValue(Double.parseDouble(v.toPlainString()));
        c.setCellStyle(estilo);
    }

    private static void data(Row r, int coluna, LocalDate d, CellStyle estilo) {
        Cell c = r.createCell(coluna);
        c.setCellValue(d);
        c.setCellStyle(estilo);
    }

    private static void larguras(Sheet s, int... caracteres) {
        for (int i = 0; i < caracteres.length; i++) {
            s.setColumnWidth(i, caracteres[i] * 256);
        }
    }
}
