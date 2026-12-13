package com.seyco.gestion.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import com.seyco.gestion.dto.SeguimientoDtos.Alerta;
import com.seyco.gestion.dto.SeguimientoDtos.AprendizajeTipoObra;
import com.seyco.gestion.dto.SeguimientoDtos.Cobranzas;
import com.seyco.gestion.dto.SeguimientoDtos.FacturaPendiente;
import com.seyco.gestion.dto.SeguimientoDtos.NivelAlerta;
import com.seyco.gestion.dto.SeguimientoDtos.ObraCobranza;
import com.seyco.gestion.dto.SeguimientoDtos.Portafolio;
import com.seyco.gestion.dto.SeguimientoDtos.ResumenCertificacion;
import com.seyco.gestion.dto.SeguimientoDtos.ResumenProyecto;
import com.seyco.gestion.dto.SeguimientoDtos.TotalesPortafolio;
import com.seyco.gestion.entity.Certificacion;
import com.seyco.gestion.entity.EstadoCertificacion;
import com.seyco.gestion.entity.EstadoProyecto;
import com.seyco.gestion.entity.Proyecto;
import com.seyco.gestion.entity.Rubro;
import com.seyco.gestion.entity.TipoCertificacion;
import com.seyco.gestion.entity.TipoCliente;
import com.seyco.gestion.entity.TipoObra;
import com.seyco.gestion.service.PortafolioService.Filtros;

// Se genera cada planilla con datos inventados y se lee de vuelta con POI: hojas, encabezados,
// tipos de celda, totales y el caso sin datos. No se comprueba la apariencia.
class ExportacionExcelServiceTest {

	private final ExportacionExcelService servicio = new ExportacionExcelService();

	private static final Filtros SIN_FILTROS = new Filtros(null, null, null, null, null, null, null, null);

	private static BigDecimal m(String valor) {
		return new BigDecimal(valor);
	}

	private static ResumenCertificacion resumen(String contrato, String certificado, String cobrado, String pendiente,
			String sinCertificar, String porCobrar) {
		return new ResumenCertificacion(m(contrato), m(certificado), m(cobrado), m(pendiente), m(sinCertificar), m(porCobrar),
				50, 30, LocalDate.of(2026, 3, 10), 20L, m(cobrado));
	}

	private static ResumenProyecto obra(String nombre, EstadoProyecto estado, String presupuesto, String gastado,
			ResumenCertificacion cert, List<Alerta> alertas) {
		return new ResumenProyecto(1L, nombre, "Cliente " + nombre, TipoCliente.EPE, TipoObra.ZANJEO, estado,
				LocalDate.of(2026, 1, 5), LocalDate.of(2026, 6, 30), m(presupuesto), m(gastado), 40.5, 35.25, 0.9, 1.0, -3L,
				cert, alertas);
	}

	private static Portafolio portafolio() {
		var a = obra("Zanjeo Norte", EstadoProyecto.EN_CURSO, "1000000.50", "400000.25",
				resumen("1000000.50", "500000", "300000", "200000", "500000.50", "700000.50"),
				List.of(new Alerta(NivelAlerta.CRITICA, "Plazo vencido", "detalle"),
						new Alerta(NivelAlerta.INFO, "Todo bien", "detalle")));
		var b = obra("Iluminación Sur", EstadoProyecto.FINALIZADO, "2000000", "1500000",
				resumen("2000000", "2000000", "2000000", "0", "0", "0"), List.of());
		var totales = new TotalesPortafolio(2, 1, m("3000000.50"), m("1900000.25"), m("2500000"), m("2300000"),
				m("200000"), m("500000.50"), m("700000.50"), 1, 0.95);
		var aprendizaje = new AprendizajeTipoObra(TipoObra.ZANJEO, 2, 12.5, 2, -3.0, 2, Rubro.MATERIALES, 8.0);
		return new Portafolio(totales, List.of(a, b), List.of(2026), List.of(aprendizaje));
	}

	private static Portafolio portafolioVacio() {
		var totales = new TotalesPortafolio(0, 0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
				BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0, null);
		return new Portafolio(totales, List.of(), List.of(), List.of());
	}

	private static Cobranzas cobranzas() {
		var c1 = resumen("1000000", "600000", "300000", "300000", "400000", "700000");
		var c2 = resumen("500000", "500000", "500000", "0", "0", "0");
		var obras = List.of(
				new ObraCobranza(1L, "Obra Uno", "EPE SA", TipoCliente.EPE, EstadoProyecto.EN_CURSO, 60, false, c1,
						NivelAlerta.CRITICA, "Hace 90 días sin cobrar"),
				new ObraCobranza(2L, "Obra Dos", "Privado SA", TipoCliente.PRIVADO, EstadoProyecto.FINALIZADO, 100, true, c2,
						NivelAlerta.INFO, "Al día"));
		var facturas = List.of(new FacturaPendiente(1L, "Obra Uno", 10L, 2, TipoCertificacion.AVANCE,
				LocalDate.of(2026, 2, 1), "0001-00000123", m("300000"), 90, null, null, null, null));
		return new Cobranzas(m("700000"), m("300000"), m("400000"), BigDecimal.ZERO, 0, obras, facturas, null);
	}

	private static Cobranzas cobranzasVacias() {
		return new Cobranzas(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0, List.of(), List.of(), null);
	}

	private static Portafolio portafolioLargo() {
		var cert = resumen("1000000", "500000", "300000", "200000", "500000", "700000");
		var a = new ResumenProyecto(1L, "Ampliación de la red de media tensión y estación transformadora " + LARGO, "Cooperativa " + LARGO,
				TipoCliente.EPE, TipoObra.ZANJEO, EstadoProyecto.EN_CURSO, LocalDate.of(2026, 1, 5), LocalDate.of(2026, 6, 30),
				m("1000000"), m("400000"), 40.5, 35.25, 0.9, 1.0, -3L, cert,
				List.of(new Alerta(NivelAlerta.CRITICA, LARGO, "detalle")));
		var totales = new TotalesPortafolio(1, 1, m("1000000"), m("400000"), m("500000"), m("300000"), m("200000"), m("500000"),
				m("700000"), 1, 0.95);
		var mayusculas = new ResumenProyecto(2L, OBRA_MAYUSCULAS, "COOPERATIVA DE PROVISION DE SERVICIOS PUBLICOS Y SOCIALES LTDA.",
				TipoCliente.EPE, TipoObra.REDES_ENERGIA, EstadoProyecto.EN_CURSO, LocalDate.of(2026, 1, 5), LocalDate.of(2026, 6, 30),
				m("1000000"), m("400000"), 40.5, 35.25, 0.9, 1.0, -3L, cert, List.of());
		var mayusculas2 = new ResumenProyecto(3L, "AMPLIACION DE LA PLANTA POTABILIZADORA Y REDES DE DISTRIBUCION ETAPA 2", "MUNICIPALIDAD",
				TipoCliente.EPE, TipoObra.OTRA, EstadoProyecto.PLANIFICADO, LocalDate.of(2026, 2, 5), LocalDate.of(2026, 9, 30),
				m("1000000"), m("400000"), 40.5, 35.25, 0.9, 1.0, -3L, cert, List.of());
		return new Portafolio(totales, List.of(a, mayusculas, mayusculas2, obra("Corta", EstadoProyecto.PLANIFICADO, "1", "1", cert, List.of())),
				List.of(2026), List.of(new AprendizajeTipoObra(TipoObra.ZANJEO, 2, 12.5, 2, -3.0, 2, Rubro.MATERIALES, 8.0)));
	}

	private static Cobranzas cobranzasLargas() {
		var c = resumen("1000000", "600000", "300000", "300000", "400000", "700000");
		var obras = List.of(new ObraCobranza(3L, OBRA_MAYUSCULAS, "COOPERATIVA DE PROVISION DE SERVICIOS PUBLICOS Y SOCIALES LTDA.",
				TipoCliente.EPE, EstadoProyecto.EN_CURSO, 60, false, c, NivelAlerta.ADVERTENCIA, LARGO),
				new ObraCobranza(4L, "AMPLIACION DE LA PLANTA POTABILIZADORA Y REDES DE DISTRIBUCION ETAPA 2", "MUNICIPALIDAD",
						TipoCliente.EPE, EstadoProyecto.EN_CURSO, 60, false, c, NivelAlerta.INFO, "Al día"),
				new ObraCobranza(1L, "Obra " + LARGO, "Cliente " + LARGO, TipoCliente.EPE, EstadoProyecto.EN_CURSO, 60,
				false, c, NivelAlerta.CRITICA, LARGO), new ObraCobranza(2L, "Corta", "Corto", TipoCliente.EPE,
						EstadoProyecto.EN_CURSO, 60, false, c, NivelAlerta.INFO, "Al día"));
		var facturas = List.of(new FacturaPendiente(1L, "Obra " + LARGO, 10L, 2, TipoCertificacion.AVANCE, LocalDate.of(2026, 2, 1),
				"0001-00000123", m("300000"), 90, null, null, null, null));
		return new Cobranzas(m("700000"), m("300000"), m("400000"), BigDecimal.ZERO, 0, obras, facturas, null);
	}

	private static Workbook leer(byte[] contenido) throws IOException {
		return new XSSFWorkbook(new ByteArrayInputStream(contenido));
	}

	private static List<String> encabezados(Sheet hoja) {
		Row fila = hoja.getRow(encabezadoRow(hoja));
		List<String> titulos = new java.util.ArrayList<>();
		fila.forEach(c -> titulos.add(c.getStringCellValue()));
		return titulos;
	}

	private static int encabezadoRow(Sheet hoja) {
		return hoja.getPaneInformation().getHorizontalSplitTopRow() - 1;
	}

	private static String relleno(Cell celda) {
		return ((XSSFCellStyle) celda.getCellStyle()).getFillForegroundXSSFColor().getARGBHex();
	}

	private static double total(Workbook wb, Cell celda) {
		assertEquals(CellType.FORMULA, celda.getCellType());
		return wb.getCreationHelper().createFormulaEvaluator().evaluate(celda).getNumberValue();
	}

	@Test
	void portafolioTieneHojasEncabezadosTiposYTotal() throws IOException {
		try (Workbook wb = leer(servicio.portafolio(portafolio(), SIN_FILTROS))) {
			assertEquals(List.of("Obras", "Aprendizaje"), List.of(wb.getSheetName(0), wb.getSheetName(1)));
			Sheet obras = wb.getSheet("Obras");
			assertEquals(List.of("Obra", "Cliente", "Tipo de cliente", "Tipo de obra", "Estado", "Inicio", "Fin", "Presupuesto",
					"Gastado", "Avance plan", "Avance real", "Desvío de plazo (días)", "Certificado", "Cobrado",
					"Facturado sin cobrar", "Sin certificar", "Falta cobrar", "Avisos urgentes"), encabezados(obras));

			int h = encabezadoRow(obras);
			Row primera = obras.getRow(h + 1);
			assertEquals("Zanjeo Norte", primera.getCell(0).getStringCellValue());
			assertEquals("En curso", primera.getCell(4).getStringCellValue());
			assertEquals(CellType.NUMERIC, primera.getCell(7).getCellType());
			assertEquals(1000000.50, primera.getCell(7).getNumericCellValue(), 0.001);
			assertTrue(DateUtil.isCellDateFormatted(primera.getCell(5)));
			assertEquals(LocalDate.of(2026, 1, 5), primera.getCell(5).getLocalDateTimeCellValue().toLocalDate());
			assertEquals(0.405, primera.getCell(9).getNumericCellValue(), 0.0001);
			assertEquals("0.0%", primera.getCell(9).getCellStyle().getDataFormatString());
			assertEquals("Plazo vencido", primera.getCell(17).getStringCellValue());

			Row total = obras.getRow(h + 3);
			assertEquals("Total (2 obras)", total.getCell(0).getStringCellValue());
			assertEquals(3000000.50, total(wb, total.getCell(7)), 0.001);
			assertEquals(1900000.25, total(wb, total.getCell(8)), 0.001);
			assertEquals(2500000, total(wb, total.getCell(12)), 0.001);
			assertEquals(700000.50, total(wb, total.getCell(16)), 0.001);

			assertEquals(8, encabezados(wb.getSheet("Aprendizaje")).size());
		}
	}

	@Test
	void portafolioMuestraLosFiltrosAplicados() throws IOException {
		var filtros = new Filtros(List.of(TipoCliente.EPE, TipoCliente.VIALIDAD), null, 2026, List.of(EstadoProyecto.EN_CURSO),
				m("1000"), null, null, LocalDate.of(2026, 12, 31));
		try (Workbook wb = leer(servicio.portafolio(portafolio(), filtros))) {
			String linea = wb.getSheet("Obras").getRow(2).getCell(0).getStringCellValue();
			assertTrue(linea.contains("Tipo de cliente: EPE, Vialidad"), linea);
			assertTrue(linea.contains("Estado: En curso"), linea);
			assertTrue(linea.contains("Año: 2026"), linea);
			assertTrue(linea.contains("Fecha hasta 31/12/2026"), linea);
		}
		try (Workbook wb = leer(servicio.portafolio(portafolio(), SIN_FILTROS))) {
			assertTrue(wb.getSheet("Obras").getRow(2).getCell(0).getStringCellValue().contains("Filtros: ninguno"));
		}
	}

	@Test
	void portafolioSinDatosNoFalla() throws IOException {
		try (Workbook wb = leer(servicio.portafolio(portafolioVacio(), null))) {
			for (String nombre : List.of("Obras", "Aprendizaje")) {
				Sheet hoja = wb.getSheet(nombre);
				assertNotNull(hoja);
				Row fila = hoja.getRow(encabezadoRow(hoja) + 1);
				assertEquals("Sin datos para mostrar", fila.getCell(0).getStringCellValue());
				assertNull(hoja.getRow(encabezadoRow(hoja) + 2));
			}
		}
	}

	@Test
	void cobranzasTieneLasDosHojasConNivelesYTotales() throws IOException {
		try (Workbook wb = leer(servicio.cobranzas(cobranzas()))) {
			assertEquals("Obras", wb.getSheetName(0));
			assertEquals("Facturas sin cobrar", wb.getSheetName(1));
			Sheet obras = wb.getSheet("Obras");
			assertEquals(List.of("Prioridad", "Motivo", "Obra", "Cliente", "Estado", "Avance", "Contrato", "Certificado",
					"Cobrado", "Facturado sin cobrar", "Sin certificar", "Falta cobrar", "Última certificación"),
					encabezados(obras));
			int h = encabezadoRow(obras);
			Row primera = obras.getRow(h + 1);
			assertEquals("Urgente", primera.getCell(0).getStringCellValue());
			assertEquals("Al día", obras.getRow(h + 2).getCell(0).getStringCellValue());
			assertNotEquals(relleno(primera.getCell(0)), relleno(obras.getRow(h + 2).getCell(0)));
			assertEquals(CellType.NUMERIC, primera.getCell(6).getCellType());
			assertEquals(0.6, primera.getCell(5).getNumericCellValue(), 0.0001);
			assertTrue(DateUtil.isCellDateFormatted(primera.getCell(12)));
			Row total = obras.getRow(h + 3);
			assertEquals(300000, total(wb, total.getCell(9)), 0.001);
			assertEquals(400000, total(wb, total.getCell(10)), 0.001);
			assertEquals(700000, total(wb, total.getCell(11)), 0.001);

			Sheet facturas = wb.getSheet("Facturas sin cobrar");
			assertEquals(List.of("Obra", "N.º", "Tipo", "Emitida", "Factura", "Monto", "Días sin cobrar"), encabezados(facturas));
			int hf = encabezadoRow(facturas);
			Row f = facturas.getRow(hf + 1);
			assertEquals("Avance", f.getCell(2).getStringCellValue());
			assertTrue(DateUtil.isCellDateFormatted(f.getCell(3)));
			assertEquals(90, f.getCell(6).getNumericCellValue(), 0);
			assertEquals(300000, total(wb, facturas.getRow(hf + 2).getCell(5)), 0.001);
		}
	}

	@Test
	void cobranzasSinDatosNoFalla() throws IOException {
		try (Workbook wb = leer(servicio.cobranzas(cobranzasVacias()))) {
			for (Sheet hoja : wb) {
				assertEquals("Sin datos para mostrar", hoja.getRow(encabezadoRow(hoja) + 1).getCell(0).getStringCellValue());
			}
		}
	}

	private static Proyecto proyecto() {
		Proyecto p = new Proyecto();
		p.setNombre("Obra Uno");
		return p;
	}

	private static Certificacion certificacion(int numero, TipoCertificacion tipo, EstadoCertificacion estado, String monto) {
		Certificacion c = new Certificacion();
		c.setNumero(numero);
		c.setTipo(tipo);
		c.setFechaEmision(LocalDate.of(2026, 2, numero));
		c.setPorcentaje(m("25.5"));
		c.setMonto(m(monto));
		c.setNroFactura("0001-0000000" + numero);
		c.setEstado(estado);
		c.setFechaCobro(estado == EstadoCertificacion.COBRADA ? LocalDate.of(2026, 3, 1) : null);
		c.setObservaciones("Observación " + numero);
		return c;
	}

	@Test
	void certificacionesTieneEncabezadosTotalYResumen() throws IOException {
		var lista = List.of(certificacion(1, TipoCertificacion.ANTICIPO, EstadoCertificacion.COBRADA, "100000.10"),
				certificacion(2, TipoCertificacion.AVANCE, EstadoCertificacion.PENDIENTE_COBRO, "250000.20"));
		var resumen = resumen("1000000", "350000.30", "100000.10", "250000.20", "649999.70", "900000");
		try (Workbook wb = leer(servicio.certificaciones(proyecto(), lista, resumen))) {
			Sheet hoja = wb.getSheet("Certificaciones");
			assertEquals(List.of("N.º", "Tipo", "Emitida", "Porcentaje", "Monto", "Factura", "Estado", "Cobrada el",
					"Observaciones"), encabezados(hoja));
			int h = encabezadoRow(hoja);
			Row primera = hoja.getRow(h + 1);
			assertEquals(CellType.NUMERIC, primera.getCell(4).getCellType());
			assertEquals(100000.10, primera.getCell(4).getNumericCellValue(), 0.001);
			assertTrue(DateUtil.isCellDateFormatted(primera.getCell(2)));
			assertEquals("Cobrada", primera.getCell(6).getStringCellValue());
			assertEquals("Pendiente de cobro", hoja.getRow(h + 2).getCell(6).getStringCellValue());

			Row total = hoja.getRow(h + 3);
			assertEquals("Total certificado", total.getCell(0).getStringCellValue());
			assertEquals(350000.30, total(wb, total.getCell(4)), 0.001);

			Row contrato = hoja.getRow(h + 5);
			assertEquals("Monto del contrato", contrato.getCell(0).getStringCellValue());
			assertEquals(1000000, contrato.getCell(4).getNumericCellValue(), 0.001);
			assertEquals("Falta cobrar", hoja.getRow(h + 9).getCell(0).getStringCellValue());
			assertEquals(900000, hoja.getRow(h + 9).getCell(4).getNumericCellValue(), 0.001);
		}
	}

	@Test
	void certificacionesSinDatosNoFalla() throws IOException {
		var resumen = resumen("1000000", "0", "0", "0", "1000000", "1000000");
		try (Workbook wb = leer(servicio.certificaciones(proyecto(), List.of(), resumen))) {
			Sheet hoja = wb.getSheet("Certificaciones");
			int h = encabezadoRow(hoja);
			assertEquals("Sin datos para mostrar", hoja.getRow(h + 1).getCell(0).getStringCellValue());
			assertEquals("Monto del contrato", hoja.getRow(h + 3).getCell(0).getStringCellValue());
		}
	}

	private static final String LARGO = "Texto largo de prueba para comprobar que la celda se ajusta. ".repeat(5).substring(0, 300);

	private static Certificacion conObservaciones(String observaciones) {
		Certificacion c = certificacion(1, TipoCertificacion.AVANCE, EstadoCertificacion.PENDIENTE_COBRO, "1000");
		c.setObservaciones(observaciones);
		return c;
	}

	private static boolean contiene(byte[] xlsx, String texto) throws IOException {
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(xlsx))) {
			for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
				String contenido = new String(zip.readAllBytes(), StandardCharsets.UTF_8).toLowerCase();
				if (contenido.contains(texto.toLowerCase())) {
					return true;
				}
			}
		}
		return false;
	}

	@Test
	void ningunaPlanillaMencionaObralia() throws IOException {
		var resumen = resumen("1000000", "350000.30", "100000.10", "250000.20", "649999.70", "900000");
		List<byte[]> planillas = List.of(servicio.portafolio(portafolio(), SIN_FILTROS), servicio.portafolio(portafolioVacio(), null),
				servicio.cobranzas(cobranzas()), servicio.cobranzas(cobranzasVacias()),
				servicio.certificaciones(proyecto(), List.of(conObservaciones("x")), resumen),
				servicio.certificaciones(proyecto(), List.of(), resumen));
		for (byte[] planilla : planillas) {
			assertFalse(contiene(planilla, "obralia"));
		}
		try (Workbook wb = leer(planillas.get(0))) {
			assertEquals("Portafolio de obras", wb.getSheet("Obras").getRow(0).getCell(0).getStringCellValue());
		}
	}

	@Test
	void textoLargoAgrandaLaFilaSinPasarElMaximo() throws IOException {
		var resumen = resumen("1000000", "1000", "0", "1000", "0", "1000");
		var lista = List.of(conObservaciones("corto"), conObservaciones(LARGO), conObservaciones("a".repeat(20000)));
		try (Workbook wb = leer(servicio.certificaciones(proyecto(), lista, resumen))) {
			Sheet hoja = wb.getSheet("Certificaciones");
			int h = encabezadoRow(hoja);
			assertEquals(ExportacionExcelService.ALTO_FILA, hoja.getRow(h + 1).getHeightInPoints(), 0.01);
			Row larga = hoja.getRow(h + 2);
			assertTrue(larga.getCell(8).getCellStyle().getWrapText());
			assertEquals(org.apache.poi.ss.usermodel.VerticalAlignment.CENTER, larga.getCell(8).getCellStyle().getVerticalAlignment());
			assertTrue(larga.getHeightInPoints() > ExportacionExcelService.ALTO_FILA);
			assertTrue(larga.getHeightInPoints() <= ExportacionExcelService.ALTO_MAX);
			assertEquals(ExportacionExcelService.ALTO_MAX, hoja.getRow(h + 3).getHeightInPoints(), 0.01);
		}
	}

	@Test
	void nombresLargosEnCobranzasAgrandanLaFila() throws IOException {
		var c = resumen("1000000", "600000", "300000", "300000", "400000", "700000");
		var obras = List.of(new ObraCobranza(1L, LARGO, LARGO, TipoCliente.EPE, EstadoProyecto.EN_CURSO, 60, false, c,
				NivelAlerta.CRITICA, LARGO), new ObraCobranza(2L, "Corta", "Corto", TipoCliente.EPE, EstadoProyecto.EN_CURSO, 60,
						false, c, NivelAlerta.CRITICA, "Motivo"));
		var datos = new Cobranzas(m("1"), m("1"), m("1"), BigDecimal.ZERO, 0, obras, List.of(), null);
		try (Workbook wb = leer(servicio.cobranzas(datos))) {
			Sheet hoja = wb.getSheet("Obras");
			int h = encabezadoRow(hoja);
			assertTrue(hoja.getRow(h + 1).getHeightInPoints() > ExportacionExcelService.ALTO_FILA);
			assertEquals(ExportacionExcelService.ALTO_FILA, hoja.getRow(h + 2).getHeightInPoints(), 0.01);
			assertTrue(hoja.getColumnWidth(1) <= 60 * 256);
		}
	}

	@Test
	void subtituloYFiltrosLargosAgrandanLaBanda() throws IOException {
		var todos = new Filtros(List.of(TipoCliente.values()), List.of(TipoObra.values()), 2026, List.of(EstadoProyecto.values()),
				m("1000000"), m("900000000"), LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));
		try (Workbook wb = leer(servicio.portafolio(portafolio(), todos));
				Workbook corto = leer(servicio.portafolio(portafolio(), SIN_FILTROS))) {
			Row meta = wb.getSheet("Aprendizaje").getRow(2);
			assertTrue(meta.getCell(0).getCellStyle().getWrapText());
			assertTrue(meta.getHeightInPoints() > 20);
			assertTrue(meta.getHeightInPoints() <= ExportacionExcelService.ALTO_MAX);
			assertEquals(20, corto.getSheet("Aprendizaje").getRow(2).getHeightInPoints(), 0.01);
			assertEquals(32, corto.getSheet("Obras").getRow(0).getHeightInPoints(), 0.01);
			assertEquals(22, corto.getSheet("Obras").getRow(1).getHeightInPoints(), 0.01);
		}
	}

	@Test
	void subtituloLargoDeCertificacionesAgrandaLaBanda() throws IOException {
		Proyecto p = proyecto();
		p.setNombre(LARGO + LARGO);
		try (Workbook wb = leer(servicio.certificaciones(p, List.of(), resumen("1", "0", "0", "0", "1", "1")))) {
			Row subtitulo = wb.getSheet("Certificaciones").getRow(1);
			assertTrue(subtitulo.getHeightInPoints() > 22);
			assertTrue(subtitulo.getHeightInPoints() <= ExportacionExcelService.ALTO_MAX);
		}
	}

	private static final String OBRA_MAYUSCULAS = "SUBESTACION TRANSFORMADORA NORTE 132/33 kV";

	// Cada caso se prueba con las fuentes de la máquina y con la estimación de respaldo.
	private static List<MedidorTexto> medidores() {
		return List.of(MedidorTexto.PREDETERMINADO, MedidorTexto.estimado());
	}

	private static Cobranzas cobranzasConObra(String nombre) {
		var c = resumen("1000000", "600000", "300000", "300000", "400000", "700000");
		var obras = List.of(new ObraCobranza(1L, nombre, "Cliente", TipoCliente.EPE, EstadoProyecto.EN_CURSO, 60, false, c,
				NivelAlerta.INFO, "Al día"));
		return new Cobranzas(m("1"), m("1"), m("1"), BigDecimal.ZERO, 0, obras, List.of(), null);
	}

	private static double pixelesColumna(Sheet hoja, int columna) {
		return MedidorTexto.pixelesColumna(hoja.getColumnWidth(columna) / 256);
	}

	@Test
	void obraEnMayusculasNuncaQuedaEnUnaLineaSiNoEntra() throws IOException {
		for (MedidorTexto medidor : medidores()) {
			var s = new ExportacionExcelService(Clock.systemUTC(), medidor);
			try (Workbook wb = leer(s.cobranzas(cobranzasConObra(OBRA_MAYUSCULAS)))) {
				Sheet hoja = wb.getSheet("Obras");
				Row fila = hoja.getRow(encabezadoRow(hoja) + 1);
				boolean entra = medidor.lineas(OBRA_MAYUSCULAS, pixelesColumna(hoja, 2), false, 11) == 1;
				assertTrue(entra || fila.getHeightInPoints() > ExportacionExcelService.ALTO_FILA);
				assertTrue(hoja.getColumnWidth(2) <= 60 * 256);
			}
		}
	}

	@Test
	void mayusculasAnchasNecesitanMasAlturaQueMinusculasFinas() throws IOException {
		var resumen = resumen("1000000", "1000", "0", "1000", "0", "1000");
		var lista = List.of(conObservaciones("MWMWNNNNTTTT".repeat(5)), conObservaciones("illlliiilll".repeat(6).substring(0, 60)));
		for (MedidorTexto medidor : medidores()) {
			var s = new ExportacionExcelService(Clock.systemUTC(), medidor);
			try (Workbook wb = leer(s.certificaciones(proyecto(), lista, resumen))) {
				Sheet hoja = wb.getSheet("Certificaciones");
				int h = encabezadoRow(hoja);
				float anchas = hoja.getRow(h + 1).getHeightInPoints();
				float finas = hoja.getRow(h + 2).getHeightInPoints();
				assertTrue(anchas > finas, anchas + " vs " + finas);
				assertEquals(ExportacionExcelService.ALTO_FILA, finas, 0.01);
			}
		}
	}

	@Test
	void textosMuyLargosRespetanElMaximoYLosCortosLaAlturaBase() throws IOException {
		var resumen = resumen("1000000", "1000", "0", "1000", "0", "1000");
		var lista = List.of(conObservaciones("corto"), conObservaciones(LARGO), conObservaciones("a".repeat(20000)));
		for (MedidorTexto medidor : medidores()) {
			var s = new ExportacionExcelService(Clock.systemUTC(), medidor);
			try (Workbook wb = leer(s.certificaciones(proyecto(), lista, resumen))) {
				Sheet hoja = wb.getSheet("Certificaciones");
				int h = encabezadoRow(hoja);
				assertEquals(ExportacionExcelService.ALTO_FILA, hoja.getRow(h + 1).getHeightInPoints(), 0.01);
				float largo = hoja.getRow(h + 2).getHeightInPoints();
				assertTrue(largo > ExportacionExcelService.ALTO_FILA && largo <= ExportacionExcelService.ALTO_MAX);
				assertEquals(ExportacionExcelService.ALTO_MAX, hoja.getRow(h + 3).getHeightInPoints(), 0.01);
			}
		}
	}

	@Test
	void sinFuentesLaEstimacionSobreestimaLasMayusculasAnchas() {
		MedidorTexto medidor = MedidorTexto.estimado();
		assertTrue(medidor.ancho("M".repeat(20), false, 11) > 2 * medidor.ancho("i".repeat(20), false, 11));
		assertTrue(medidor.ancho("ABC", true, 11) > medidor.ancho("ABC", false, 11));
		assertEquals(1, medidor.lineas("hola", 200, false, 11));
		assertEquals(2, medidor.lineas("hola\nchau", 200, false, 11));
		assertTrue(medidor.lineas("palabra".repeat(30), 100, false, 11) > 5);
	}

	@Test
	void laHoraGeneradaEsLaDeArgentina() throws IOException {
		var fijo = new ExportacionExcelService(Clock.fixed(Instant.parse("2026-12-13T16:40:00Z"), ZoneOffset.UTC));
		var resumen = resumen("1", "0", "0", "0", "1", "1");
		List<byte[]> planillas = List.of(fijo.portafolio(portafolio(), SIN_FILTROS), fijo.cobranzas(cobranzas()),
				fijo.certificaciones(proyecto(), List.of(), resumen));
		for (byte[] planilla : planillas) {
			try (Workbook wb = leer(planilla)) {
				for (Sheet hoja : wb) {
					String linea = hoja.getRow(2).getCell(0).getStringCellValue();
					assertTrue(linea.startsWith("Generado el 13/12/2026 13:40"), linea);
				}
			}
		}
	}

	// Escribe las tres planillas con datos de ejemplo para revisarlas a mano (solo si se pide la carpeta).
	@Test
	void generaPlanillasDeEjemploSiSePideLaCarpeta() throws IOException {
		String carpeta = System.getProperty("planillas.salida");
		if (carpeta == null) {
			return;
		}
		Path dir = Path.of(carpeta);
		Files.createDirectories(dir);
		var filtros = new Filtros(List.of(TipoCliente.EPE), null, 2026, List.of(EstadoProyecto.EN_CURSO), null, null, null, null);
		var todos = new Filtros(List.of(TipoCliente.values()), List.of(TipoObra.values()), 2026, List.of(EstadoProyecto.values()),
				m("1000000"), m("900000000"), LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));
		Files.write(dir.resolve("Portafolio.xlsx"), servicio.portafolio(portafolio(), filtros));
		Files.write(dir.resolve("Portafolio con textos largos.xlsx"), servicio.portafolio(portafolioLargo(), todos));
		Files.write(dir.resolve("Portafolio sin datos.xlsx"), servicio.portafolio(portafolioVacio(), null));
		Files.write(dir.resolve("Cobranzas.xlsx"), servicio.cobranzas(cobranzas()));
		Files.write(dir.resolve("Cobranzas con textos largos.xlsx"), servicio.cobranzas(cobranzasLargas()));
		var lista = List.of(certificacion(1, TipoCertificacion.ANTICIPO, EstadoCertificacion.COBRADA, "100000.10"),
				certificacion(2, TipoCertificacion.AVANCE, EstadoCertificacion.PENDIENTE_COBRO, "250000.20"));
		Files.write(dir.resolve("Certificaciones.xlsx"), servicio.certificaciones(proyecto(), lista,
				resumen("1000000", "350000.30", "100000.10", "250000.20", "649999.70", "900000")));
		Proyecto largo = proyecto();
		largo.setNombre("Ampliación de la red de media tensión y estación transformadora del parque industrial, etapa 2 y 3 " + LARGO);
		Files.write(dir.resolve("Certificaciones con textos largos.xlsx"), servicio.certificaciones(largo,
				List.of(conObservaciones(LARGO), conObservaciones("corta"), conObservaciones(LARGO + LARGO)),
				resumen("1000000", "350000.30", "100000.10", "250000.20", "649999.70", "900000")));
	}
}
