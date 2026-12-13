package com.seyco.gestion.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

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

// Se genera cada informe con datos inventados y se lee de vuelta con la librería: validez, texto,
// propiedades, paginación y casos límite. No se comprueba la apariencia (eso se revisa a mano).
class ExportacionPdfServiceTest {

	private static final Clock RELOJ = Clock.fixed(Instant.parse("2026-12-13T16:40:00Z"), ZoneOffset.UTC);
	private final ExportacionPdfService servicio = new ExportacionPdfService(RELOJ);

	private static final Filtros SIN_FILTROS = new Filtros(null, null, null, null, null, null, null, null);
	private static final String LARGO = "Texto largo de prueba para comprobar que la celda se ajusta. ".repeat(5).substring(0, 300);
	private static final String OBRA_MAYUSCULAS = "SUBESTACIÓN TRANSFORMADORA NORTE 132/33 kV – ETAPA 2 N.º 5 CAÑADA";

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
		return new Portafolio(totales(2), List.of(a, b), List.of(2026),
				List.of(new AprendizajeTipoObra(TipoObra.ZANJEO, 2, 12.5, 2, -3.0, 2, Rubro.MATERIALES, 8.0)));
	}

	private static TotalesPortafolio totales(int obras) {
		return new TotalesPortafolio(obras, 1, m("3000000.50"), m("1900000.25"), m("2500000"), m("2300000"), m("200000"),
				m("500000.50"), m("700000.50"), 1, 0.95);
	}

	private static Portafolio portafolioVacio() {
		var totales = new TotalesPortafolio(0, 0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
				BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0, null);
		return new Portafolio(totales, List.of(), List.of(), List.of());
	}

	private static Portafolio portafolioMuchasFilas(int filas) {
		var cert = resumen("1000000", "500000", "300000", "200000", "500000", "700000");
		List<ResumenProyecto> obras = IntStream.rangeClosed(1, filas)
				.mapToObj(i -> obra("Obra número " + i, EstadoProyecto.EN_CURSO, "1000000", "400000", cert, List.of())).toList();
		return new Portafolio(totales(filas), obras, List.of(2026), List.of());
	}

	private static Portafolio portafolioLargo() {
		var cert = resumen("1000000", "500000", "300000", "200000", "500000", "700000");
		var largo = obra("Obra " + LARGO, EstadoProyecto.EN_CURSO, "1000000", "400000", cert,
				List.of(new Alerta(NivelAlerta.CRITICA, LARGO, "detalle")));
		var mayusculas = new ResumenProyecto(2L, OBRA_MAYUSCULAS,
				"COOPERATIVA DE PROVISIÓN DE SERVICIOS PÚBLICOS Y SOCIALES LTDA.", TipoCliente.EPE, TipoObra.REDES_ENERGIA,
				EstadoProyecto.EN_CURSO, LocalDate.of(2026, 1, 5), LocalDate.of(2026, 6, 30), m("1000000"), m("400000"), 40.5,
				35.25, 0.9, 1.0, -3L, cert, List.of());
		return new Portafolio(totales(2), List.of(largo, mayusculas), List.of(2026),
				List.of(new AprendizajeTipoObra(null, 1, null, 0, null, 0, null, null)));
	}

	private static Cobranzas cobranzas() {
		var c1 = resumen("1000000", "600000", "300000", "300000", "400000", "700000");
		var c2 = resumen("500000", "500000", "500000", "0", "0", "0");
		var obras = List.of(
				new ObraCobranza(1L, "Obra Uno", "EPE SA", TipoCliente.EPE, EstadoProyecto.FINALIZADO, 60, true, c1,
						NivelAlerta.CRITICA, "Obra terminada con saldo sin certificar"),
				new ObraCobranza(2L, "Obra Dos", "Privado SRL", TipoCliente.PRIVADO, EstadoProyecto.EN_CURSO, 100, false, c2,
						NivelAlerta.INFO, "Al día"));
		var facturas = List.of(new FacturaPendiente(1L, "Obra Uno", 10L, 2, TipoCertificacion.AVANCE, LocalDate.of(2026, 2, 1),
				"0001-00000123", m("300000"), 90, null, null, null, null));
		return new Cobranzas(m("1100000"), m("300000"), m("400000"), m("400000"), 1, obras, facturas, null);
	}

	private static Cobranzas cobranzasVacias() {
		return new Cobranzas(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0, List.of(), List.of(), null);
	}

	private static Cobranzas cobranzasLargas() {
		var c = resumen("1000000", "600000", "300000", "300000", "400000", "700000");
		var obras = List.of(new ObraCobranza(3L, OBRA_MAYUSCULAS, "COOPERATIVA DE PROVISIÓN DE SERVICIOS PÚBLICOS Y SOCIALES LTDA.",
				TipoCliente.EPE, EstadoProyecto.EN_CURSO, 60, false, c, NivelAlerta.ADVERTENCIA, LARGO));
		var facturas = List.of(new FacturaPendiente(1L, "Obra " + LARGO, 10L, 2, TipoCertificacion.AVANCE, LocalDate.of(2026, 2, 1),
				"0001-00000123", m("300000"), 90, null, null, null, null));
		return new Cobranzas(m("700000"), m("300000"), m("400000"), BigDecimal.ZERO, 0, obras, facturas, null);
	}

	private static Proyecto proyecto(String nombre) {
		Proyecto p = new Proyecto();
		p.setNombre(nombre);
		return p;
	}

	private static Certificacion certificacion(int numero, TipoCertificacion tipo, EstadoCertificacion estado, String monto,
			String observaciones) {
		Certificacion c = new Certificacion();
		c.setNumero(numero);
		c.setTipo(tipo);
		c.setFechaEmision(LocalDate.of(2026, 2, 1 + numero % 27));
		c.setPorcentaje(m("25.5"));
		c.setMonto(m(monto));
		c.setNroFactura("0001-0000" + numero);
		c.setEstado(estado);
		if (estado == EstadoCertificacion.COBRADA) {
			c.setFechaCobro(LocalDate.of(2026, 3, 1));
		}
		c.setObservaciones(observaciones);
		return c;
	}

	private static final ResumenCertificacion RESUMEN_CERT = resumen("1000000", "350000.30", "100000.10", "250000.20",
			"649999.70", "900000");

	private byte[] certificaciones() {
		var lista = List.of(certificacion(1, TipoCertificacion.ANTICIPO, EstadoCertificacion.COBRADA, "100000.10", "Anticipo del año"),
				certificacion(2, TipoCertificacion.AVANCE, EstadoCertificacion.PENDIENTE_COBRO, "250000.20", null));
		return servicio.certificaciones(proyecto("Zanjeo Ñandú – Planta Córdoba"), lista, RESUMEN_CERT);
	}

	private byte[] certificacionesVacias() {
		return servicio.certificaciones(proyecto("Obra Uno"), List.of(), RESUMEN_CERT);
	}

	// ── Lectura de vuelta ──

	private static PdfReader leer(byte[] pdf) throws IOException {
		return new PdfReader(pdf);
	}

	private static List<String> paginas(byte[] pdf) throws IOException {
		PdfReader lector = leer(pdf);
		try {
			PdfTextExtractor extractor = new PdfTextExtractor(lector);
			List<String> textos = new ArrayList<>();
			for (int i = 1; i <= lector.getNumberOfPages(); i++) {
				textos.add(extractor.getTextFromPage(i));
			}
			return textos;
		} finally {
			lector.close();
		}
	}

	private static String texto(byte[] pdf) throws IOException {
		return String.join("\n", paginas(pdf));
	}

	private static int cantidadPaginas(byte[] pdf) throws IOException {
		PdfReader lector = leer(pdf);
		try {
			return lector.getNumberOfPages();
		} finally {
			lector.close();
		}
	}

	private static Map<String, String> propiedades(byte[] pdf) throws IOException {
		PdfReader lector = leer(pdf);
		try {
			return lector.getInfo();
		} finally {
			lector.close();
		}
	}

	private List<byte[]> todosLosInformes() {
		return List.of(servicio.portafolio(portafolio(), SIN_FILTROS), servicio.cobranzas(cobranzas()), certificaciones(),
				servicio.portafolio(portafolioVacio(), null), servicio.cobranzas(cobranzasVacias()), certificacionesVacias());
	}

	// ── Pruebas ──

	@Test
	void cadaInformeEsUnPdfValidoConPaginas() throws IOException {
		for (byte[] pdf : todosLosInformes()) {
			assertEquals("%PDF", new String(pdf, 0, 4, StandardCharsets.US_ASCII));
			assertTrue(cantidadPaginas(pdf) >= 1);
		}
	}

	@Test
	void portafolioTieneTituloFiltrosResumenYTabla() throws IOException {
		String texto = texto(servicio.portafolio(portafolio(), SIN_FILTROS));
		assertTrue(texto.contains("Portafolio de obras"), texto);
		assertTrue(texto.contains("Filtros: ninguno"), texto);
		assertTrue(texto.contains("Iluminación Sur"), texto);
		assertTrue(texto.contains("$ 1.000.000,50"), texto);
		assertTrue(texto.contains("En curso"), texto);
		assertTrue(texto.contains("Finalizado"), texto);
		assertTrue(texto.contains("40,5%"), texto);
		assertTrue(texto.contains("05/01/2026"), texto);
		assertTrue(texto.contains("Plazo vencido"), texto);
		assertTrue(texto.contains("Total (2 obras)"), texto);
		assertTrue(texto.contains("Aprendizaje por tipo de obra"), texto);
	}

	@Test
	void portafolioMuestraLosFiltrosAplicados() throws IOException {
		var filtros = new Filtros(List.of(TipoCliente.EPE, TipoCliente.VIALIDAD), null, 2026, List.of(EstadoProyecto.EN_CURSO),
				m("1000"), null, null, LocalDate.of(2026, 12, 31));
		String texto = texto(servicio.portafolio(portafolio(), filtros));
		assertTrue(texto.contains("Tipo de cliente: EPE, Vialidad"), texto);
		assertTrue(texto.contains("Estado: En curso"), texto);
		assertTrue(texto.contains("Fecha hasta 31/12/2026"), texto);
	}

	@Test
	void cobranzasTieneLasDosTablasConNivelesComoTexto() throws IOException {
		String texto = texto(servicio.cobranzas(cobranzas()));
		assertTrue(texto.contains("Cobranzas"), texto);
		assertTrue(texto.contains("Facturas sin cobrar"), texto);
		assertTrue(texto.contains("Urgente"), texto);
		assertTrue(texto.contains("Al día"), texto);
		assertTrue(texto.contains("$ 1.100.000,00"), texto);
		assertTrue(texto.contains("0001-00000123"), texto);
		assertTrue(texto.contains("Total"), texto);
	}

	@Test
	void cobranzasMuestraLasCuatroTarjetasEnElOrdenDeLaPantalla() throws IOException {
		String texto = paginas(servicio.cobranzas(cobranzas())).get(0);
		int anterior = -1;
		for (String etiqueta : EtiquetasResumenCobranzas.RESUMEN) {
			int pos = texto.indexOf(etiqueta, anterior + 1);
			assertTrue(pos > anterior, etiqueta + " fuera de orden en: " + texto);
			anterior = pos + etiqueta.length();
		}
		assertEquals(List.of("Falta cobrar en total", "Facturado sin cobrar", "Sin certificar", "Se puede perder"),
				EtiquetasResumenCobranzas.RESUMEN);
		assertFalse(texto.contains("Por cobrar"), texto);
		assertTrue(texto.contains("$ 1.100.000,00"), texto);
		assertTrue(texto.contains("$ 300.000,00"), texto);
		assertTrue(texto.contains("$ 400.000,00"), texto);
		assertTrue(texto.contains("Sin certificar + facturado sin cobrar"), texto);
		assertTrue(texto.contains("1 obras terminadas con saldo sin certificar"), texto);
	}

	@Test
	void cobranzasSinDatosMuestraLasCuatroTarjetasEnCero() throws IOException {
		String texto = paginas(servicio.cobranzas(cobranzasVacias())).get(0);
		int anterior = -1;
		for (String etiqueta : EtiquetasResumenCobranzas.RESUMEN) {
			int pos = texto.indexOf(etiqueta, anterior + 1);
			assertTrue(pos > anterior, etiqueta + " fuera de orden en: " + texto);
			anterior = pos + etiqueta.length();
		}
		assertTrue(texto.contains("Ninguna obra terminada con saldo"), texto);
		assertTrue(texto.contains("$ 0,00"), texto);
		assertFalse(texto.contains("Por cobrar"), texto);
	}

	@Test
	void certificacionesTieneObraTotalesYEstados() throws IOException {
		String texto = texto(certificaciones());
		assertTrue(texto.contains("Certificaciones – Zanjeo Ñandú – Planta Córdoba"), texto);
		assertTrue(texto.contains("Obra: Zanjeo Ñandú"), texto);
		assertTrue(texto.contains("Pendiente de cobro"), texto);
		assertTrue(texto.contains("Cobrada"), texto);
		assertTrue(texto.contains("Anticipo"), texto);
		assertTrue(texto.contains("$ 250.000,20"), texto);
		assertTrue(texto.contains("$ 350.000,30"), texto);
		assertTrue(texto.contains("N.º"), texto);
		assertTrue(texto.contains("25,5%"), texto);
		assertTrue(texto.contains("Total certificado"), texto);
	}

	@Test
	void muestraCaracteresEspecialesYAcentos() throws IOException {
		String texto = texto(servicio.portafolio(portafolioLargo(), SIN_FILTROS));
		assertTrue(texto.contains("SUBESTACIÓN"), texto);
		assertTrue(texto.contains("CAÑADA"), texto);
		assertTrue(texto.contains("N.º 5"), texto);
		assertTrue(texto.contains("–"), texto);
		assertTrue(texto.contains("PROVISIÓN"), texto);
		assertTrue(texto.contains("Sin clasificar"), texto);
	}

	@Test
	void caracteresQueLaFuenteNoTieneSeReemplazan() {
		assertEquals("a-b", ExportacionPdfService.limpiar("a−b"));
		assertEquals("?", ExportacionPdfService.limpiar("😀"));
		assertEquals("Año – N.º … ñ", ExportacionPdfService.limpiar("Año – N.º … ñ"));
		assertEquals("", ExportacionPdfService.limpiar(null));
	}

	@Test
	void horaDeGeneradoEsLaDeArgentinaYNoLaDeLaJvm() throws IOException {
		for (byte[] pdf : todosLosInformes()) {
			assertTrue(texto(pdf).contains("Generado el 13/12/2026 13:40"));
		}
		assertEquals("2026-12-13", servicio.fechaArchivo());
	}

	@Test
	void laFechaDelArchivoUsaLaZonaDeArgentinaAunqueEnUtcYaSeaOtroDia() {
		var casiMedianoche = new ExportacionPdfService(Clock.fixed(Instant.parse("2026-12-14T01:30:00Z"), ZoneOffset.UTC));
		assertEquals("2026-12-13", casiMedianoche.fechaArchivo());
	}

	@Test
	void pieDePaginaIndicaPaginaYTotal() throws IOException {
		byte[] pdf = servicio.portafolio(portafolioMuchasFilas(150), SIN_FILTROS);
		List<String> paginas = paginas(pdf);
		assertTrue(paginas.size() > 1);
		for (int i = 0; i < paginas.size(); i++) {
			String pie = "Página " + (i + 1) + " de " + paginas.size();
			assertTrue(paginas.get(i).replaceAll("\\s+", " ").contains(pie), pie + " en: " + paginas.get(i));
		}
	}

	@Test
	void ningunInformeNiSusPropiedadesLlevaMarca() throws IOException {
		var marcas = List.of("obralia", "openpdf", "itext", "lowagie", "claude", "anthropic");
		List<byte[]> informes = new ArrayList<>(todosLosInformes());
		informes.add(servicio.portafolio(portafolioLargo(), SIN_FILTROS));
		informes.add(servicio.cobranzas(cobranzasLargas()));
		for (byte[] pdf : informes) {
			String todo = (texto(pdf) + "\n" + propiedades(pdf) + "\n" + new String(pdf, StandardCharsets.ISO_8859_1))
					.toLowerCase();
			for (String marca : marcas) {
				assertFalse(todo.contains(marca), marca);
			}
		}
	}

	@Test
	void laspropiedadesTienenTituloYFechaSinAutor() throws IOException {
		Map<String, String> info = propiedades(servicio.cobranzas(cobranzas()));
		assertEquals("Cobranzas", info.get("Title"));
		assertNull(info.get("Author"));
		assertTrue(info.get("CreationDate").startsWith("D:20261213134000"), info.get("CreationDate"));
		assertEquals("Certificaciones – Zanjeo Ñandú – Planta Córdoba", propiedades(certificaciones()).get("Title"));
	}

	@Test
	void sinDatosMuestraElEstadoVacioEnCadaTabla() throws IOException {
		String portafolio = texto(servicio.portafolio(portafolioVacio(), null));
		assertEquals(2, ocurrencias(portafolio, "Sin datos para mostrar"), portafolio);
		assertTrue(portafolio.contains("Filtros: ninguno"));
		String cobranzas = texto(servicio.cobranzas(cobranzasVacias()));
		assertEquals(2, ocurrencias(cobranzas, "Sin datos para mostrar"), cobranzas);
		String certificaciones = texto(certificacionesVacias());
		assertEquals(1, ocurrencias(certificaciones, "Sin datos para mostrar"), certificaciones);
		assertFalse(portafolio.contains("Total ("), portafolio);
	}

	private static int ocurrencias(String texto, String buscado) {
		return texto.split(java.util.regex.Pattern.quote(buscado), -1).length - 1;
	}

	@Test
	void conMuchasFilasHayVariasPaginasYSeRepiteElEncabezado() throws IOException {
		byte[] pdf = servicio.portafolio(portafolioMuchasFilas(150), SIN_FILTROS);
		List<String> paginas = paginas(pdf);
		assertTrue(paginas.size() > 1, "páginas: " + paginas.size());
		for (String pagina : paginas) {
			assertTrue(pagina.contains("Presupuesto") && pagina.contains("Desvío"), pagina);
		}
		String texto = String.join("\n", paginas);
		assertTrue(java.util.regex.Pattern.compile("Obra número 1(?!\\d)").matcher(texto).find(), "primera fila");
		assertTrue(texto.contains("Obra número 150"), "última fila");
		assertTrue(texto.contains("Total (150 obras)"), "total");
	}

	@Test
	void ningunaFilaSeParteEntreDosPaginas() throws IOException {
		List<Certificacion> lista = IntStream.rangeClosed(1, 40).mapToObj(i -> certificacion(i, TipoCertificacion.AVANCE,
				EstadoCertificacion.PENDIENTE_COBRO, "1000", "Inicio" + i + "x " + LARGO + " Fin" + i + "x")).toList();
		List<String> paginas = paginas(servicio.certificaciones(proyecto("Obra Uno"), lista, RESUMEN_CERT));
		assertTrue(paginas.size() > 1);
		for (int i = 1; i <= 40; i++) {
			String inicio = "Inicio" + i + "x";
			String fin = "Fin" + i + "x";
			long conInicio = paginas.stream().filter(p -> p.contains(inicio)).count();
			long conAmbos = paginas.stream().filter(p -> p.contains(inicio) && p.contains(fin)).count();
			assertEquals(1, conInicio, inicio);
			assertEquals(1, conAmbos, "la fila " + i + " quedó partida entre páginas");
		}
	}

	@Test
	void unTextoMuyLargoEnUnaCeldaNoRompeLaGeneracion() throws IOException {
		var lista = List.of(certificacion(1, TipoCertificacion.AVANCE, EstadoCertificacion.PENDIENTE_COBRO, "1000", "corto"),
				certificacion(2, TipoCertificacion.AVANCE, EstadoCertificacion.PENDIENTE_COBRO, "1000", LARGO),
				certificacion(3, TipoCertificacion.AVANCE, EstadoCertificacion.PENDIENTE_COBRO, "1000", "a".repeat(20000)),
				certificacion(4, TipoCertificacion.FINAL, EstadoCertificacion.COBRADA, "1000", "palabra ".repeat(3000)));
		byte[] pdf = servicio.certificaciones(proyecto("Obra " + LARGO + " " + "B".repeat(500)), lista, RESUMEN_CERT);
		assertTrue(cantidadPaginas(pdf) >= 1);
		assertTrue(texto(pdf).contains("Texto largo de prueba"));
		assertTrue(cantidadPaginas(servicio.portafolio(portafolioLargo(), SIN_FILTROS)) >= 1);
		assertTrue(cantidadPaginas(servicio.cobranzas(cobranzasLargas())) >= 1);
	}

	@Test
	void unNombreDeObraNuloNoRompeLaGeneracion() throws IOException {
		assertTrue(cantidadPaginas(servicio.certificaciones(proyecto(null), List.of(), RESUMEN_CERT)) >= 1);
	}

	// Escribe los informes de ejemplo para revisarlos a mano (solo si se pide la carpeta).
	@Test
	void generaInformesDeEjemploSiSePideLaCarpeta() throws IOException {
		String carpeta = System.getProperty("planillas.salida");
		if (carpeta == null) {
			return;
		}
		Path dir = Path.of(carpeta);
		Files.createDirectories(dir);
		var filtros = new Filtros(List.of(TipoCliente.EPE), null, 2026, List.of(EstadoProyecto.EN_CURSO), null, null, null, null);
		var todos = new Filtros(List.of(TipoCliente.values()), List.of(TipoObra.values()), 2026, List.of(EstadoProyecto.values()),
				m("1000000"), m("900000000"), LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));
		Files.write(dir.resolve("Portafolio.pdf"), servicio.portafolio(portafolio(), filtros));
		Files.write(dir.resolve("Portafolio con textos largos.pdf"), servicio.portafolio(portafolioLargo(), todos));
		Files.write(dir.resolve("Portafolio con 150 obras.pdf"), servicio.portafolio(portafolioMuchasFilas(150), SIN_FILTROS));
		Files.write(dir.resolve("Portafolio sin datos.pdf"), servicio.portafolio(portafolioVacio(), null));
		Files.write(dir.resolve("Cobranzas.pdf"), servicio.cobranzas(cobranzas()));
		Files.write(dir.resolve("Cobranzas con textos largos.pdf"), servicio.cobranzas(cobranzasLargas()));
		Files.write(dir.resolve("Cobranzas sin datos.pdf"), servicio.cobranzas(cobranzasVacias()));
		Files.write(dir.resolve("Certificaciones.pdf"), certificaciones());
		Proyecto largo = proyecto("AMPLIACIÓN DE LA RED DE MEDIA TENSIÓN Y ESTACIÓN TRANSFORMADORA DEL PARQUE INDUSTRIAL, ETAPA 2 Y 3 " + LARGO);
		Files.write(dir.resolve("Certificaciones con textos largos.pdf"), servicio.certificaciones(largo,
				List.of(certificacion(1, TipoCertificacion.AVANCE, EstadoCertificacion.PENDIENTE_COBRO, "1000", LARGO),
						certificacion(2, TipoCertificacion.AVANCE, EstadoCertificacion.PENDIENTE_COBRO, "1000", "corta"),
						certificacion(3, TipoCertificacion.FINAL, EstadoCertificacion.COBRADA, "1000", LARGO + LARGO)),
				RESUMEN_CERT));
		List<Certificacion> muchas = IntStream.rangeClosed(1, 60)
				.mapToObj(i -> certificacion(i, TipoCertificacion.AVANCE,
						i % 2 == 0 ? EstadoCertificacion.COBRADA : EstadoCertificacion.PENDIENTE_COBRO, "123456.78", i % 5 == 0 ? LARGO : null))
				.toList();
		Files.write(dir.resolve("Certificaciones con 60 filas.pdf"), servicio.certificaciones(proyecto("Obra Uno"), muchas, RESUMEN_CERT));
		Files.write(dir.resolve("Certificaciones sin datos.pdf"), certificacionesVacias());
	}
}
