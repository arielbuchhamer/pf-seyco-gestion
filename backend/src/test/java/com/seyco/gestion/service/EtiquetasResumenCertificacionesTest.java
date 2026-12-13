package com.seyco.gestion.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

import com.seyco.gestion.dto.SeguimientoDtos.ResumenCertificacion;
import com.seyco.gestion.entity.Certificacion;
import com.seyco.gestion.entity.EstadoCertificacion;
import com.seyco.gestion.entity.Proyecto;
import com.seyco.gestion.entity.TipoCertificacion;

// El Excel y el PDF de Certificaciones deben usar los mismos nombres de resumen (los de la pantalla de la obra).
class EtiquetasResumenCertificacionesTest {

	private static final Clock RELOJ = Clock.fixed(Instant.parse("2026-12-13T16:40:00Z"), ZoneOffset.UTC);
	private static final List<String> ETIQUETAS_VIEJAS = List.of("Facturado sin cobrar", "Sin certificar");

	private final ExportacionExcelService excel = new ExportacionExcelService(RELOJ);
	private final ExportacionPdfService pdf = new ExportacionPdfService(RELOJ);

	private static BigDecimal m(String valor) {
		return new BigDecimal(valor);
	}

	private static Proyecto proyecto() {
		Proyecto p = new Proyecto();
		p.setNombre("Obra Uno");
		return p;
	}

	private static Certificacion certificacion(int numero, EstadoCertificacion estado) {
		Certificacion c = new Certificacion();
		c.setNumero(numero);
		c.setTipo(numero == 1 ? TipoCertificacion.ANTICIPO : TipoCertificacion.AVANCE);
		c.setFechaEmision(LocalDate.of(2026, 2, numero));
		c.setPorcentaje(m("25.5"));
		c.setMonto(m("100000"));
		c.setNroFactura("0001-0000000" + numero);
		c.setEstado(estado);
		c.setFechaCobro(estado == EstadoCertificacion.COBRADA ? LocalDate.of(2026, 3, 1) : null);
		return c;
	}

	private static final ResumenCertificacion RESUMEN = new ResumenCertificacion(m("1000000"), m("200000"), m("100000"),
			m("100000"), m("800000"), m("900000"), 20, 10, LocalDate.of(2026, 3, 10), 20L, m("100000"));

	private static final List<Certificacion> LISTA = List.of(certificacion(1, EstadoCertificacion.COBRADA),
			certificacion(2, EstadoCertificacion.PENDIENTE_COBRO));

	private static List<String> textosExcel(byte[] bytes) throws IOException {
		List<String> textos = new ArrayList<>();
		try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
			for (Sheet hoja : wb) {
				for (Row fila : hoja) {
					for (Cell celda : fila) {
						if (celda.getCellType() == CellType.STRING) {
							textos.add(celda.getStringCellValue());
						}
					}
				}
			}
		}
		return textos;
	}

	private static List<String> etiquetasResumenExcel(byte[] bytes) throws IOException {
		List<String> etiquetas = new ArrayList<>();
		try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
			Sheet hoja = wb.getSheet("Certificaciones");
			boolean despuesDelTotal = false;
			for (Row fila : hoja) {
				Cell primera = fila.getCell(0);
				if (primera == null || primera.getCellType() != CellType.STRING) {
					continue;
				}
				if (despuesDelTotal) {
					etiquetas.add(primera.getStringCellValue());
				} else if (primera.getStringCellValue().equals("Total certificado")) {
					despuesDelTotal = true;
				}
			}
		}
		return etiquetas;
	}

	private static String textoPdf(byte[] bytes) throws IOException {
		PdfReader lector = new PdfReader(bytes);
		try {
			PdfTextExtractor extractor = new PdfTextExtractor(lector);
			StringBuilder texto = new StringBuilder();
			for (int i = 1; i <= lector.getNumberOfPages(); i++) {
				texto.append(extractor.getTextFromPage(i)).append('\n');
			}
			return texto.toString();
		} finally {
			lector.close();
		}
	}

	@Test
	void excelYPdfUsanLasMismasEtiquetasDelResumen() throws IOException {
		byte[] xlsx = excel.certificaciones(proyecto(), LISTA, RESUMEN);
		String textoPdf = textoPdf(pdf.certificaciones(proyecto(), LISTA, RESUMEN));

		assertEquals(EtiquetasResumenCertificaciones.RESUMEN, etiquetasResumenExcel(xlsx));
		for (String etiqueta : EtiquetasResumenCertificaciones.RESUMEN) {
			assertTrue(textoPdf.contains(etiqueta), etiqueta + " falta en el PDF: " + textoPdf);
		}
	}

	@Test
	void lasEtiquetasDelResumenSonLasDeLaPantalla() {
		assertEquals(List.of("Monto del contrato", "Cobrado", "Pendiente de cobro", "Saldo por certificar", "Falta cobrar"),
				EtiquetasResumenCertificaciones.RESUMEN);
	}

	@Test
	void lasEtiquetasViejasYaNoApareceneEnCertificaciones() throws IOException {
		List<String> textosExcel = textosExcel(excel.certificaciones(proyecto(), LISTA, RESUMEN));
		String textoPdf = textoPdf(pdf.certificaciones(proyecto(), LISTA, RESUMEN));
		for (String vieja : ETIQUETAS_VIEJAS) {
			assertFalse(textosExcel.contains(vieja), vieja + " sigue en el Excel");
			assertFalse(textoPdf.contains(vieja), vieja + " sigue en el PDF");
		}
	}
}
