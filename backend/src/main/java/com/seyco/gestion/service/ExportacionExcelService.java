package com.seyco.gestion.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import com.seyco.gestion.dto.SeguimientoDtos.AprendizajeTipoObra;
import com.seyco.gestion.dto.SeguimientoDtos.Cobranzas;
import com.seyco.gestion.dto.SeguimientoDtos.FacturaPendiente;
import com.seyco.gestion.dto.SeguimientoDtos.NivelAlerta;
import com.seyco.gestion.dto.SeguimientoDtos.ObraCobranza;
import com.seyco.gestion.dto.SeguimientoDtos.Portafolio;
import com.seyco.gestion.dto.SeguimientoDtos.ResumenCertificacion;
import com.seyco.gestion.dto.SeguimientoDtos.ResumenProyecto;
import com.seyco.gestion.entity.Certificacion;
import com.seyco.gestion.entity.EstadoCertificacion;
import com.seyco.gestion.entity.EstadoProyecto;
import com.seyco.gestion.entity.Proyecto;
import com.seyco.gestion.entity.Rubro;
import com.seyco.gestion.entity.TipoCertificacion;
import com.seyco.gestion.entity.TipoCliente;
import com.seyco.gestion.entity.TipoObra;
import com.seyco.gestion.service.PortafolioService.Filtros;

// Exportación a Excel (.xlsx) para administración: Portafolio (con los filtros aplicados),
// Cobranzas y las certificaciones de una obra. Montos en pesos sin IVA, igual que en pantalla.
@Service
public class ExportacionExcelService {

	public static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

	static final Map<Enum<?>, String> ETIQUETAS = Map.ofEntries(
			Map.entry(TipoCliente.EPE, "EPE"), Map.entry(TipoCliente.VIALIDAD, "Vialidad"),
			Map.entry(TipoCliente.PRIVADO, "Privado"), Map.entry(TipoCliente.INDUSTRIA, "Industria"),
			Map.entry(TipoObra.ZANJEO, "Zanjeo"), Map.entry(TipoObra.ILUMINACION, "Iluminación"),
			Map.entry(TipoObra.REDES_ENERGIA, "Redes de energía"), Map.entry(TipoObra.INDUSTRIAL, "Industrial"),
			Map.entry(TipoObra.OTRA, "Otra"), Map.entry(EstadoProyecto.PLANIFICADO, "Planificado"),
			Map.entry(EstadoProyecto.EN_CURSO, "En curso"), Map.entry(EstadoProyecto.FINALIZADO, "Finalizado"),
			Map.entry(TipoCertificacion.ANTICIPO, "Anticipo"), Map.entry(TipoCertificacion.AVANCE, "Avance"),
			Map.entry(TipoCertificacion.FINAL, "Final"), Map.entry(EstadoCertificacion.PENDIENTE_COBRO, "Pendiente de cobro"),
			Map.entry(EstadoCertificacion.COBRADA, "Cobrada"), Map.entry(Rubro.MANO_OBRA, "Mano de obra"),
			Map.entry(Rubro.EQUIPOS, "Equipos y grúas"), Map.entry(Rubro.MATERIALES, "Materiales"),
			Map.entry(Rubro.TERCEROS, "Provisión de terceros"), Map.entry(NivelAlerta.CRITICA, "Urgente"),
			Map.entry(NivelAlerta.ADVERTENCIA, "Revisar"), Map.entry(NivelAlerta.INFO, "Al día"));

	static final DateTimeFormatter FECHA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
	static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
	static final Locale AR = Locale.of("es", "AR");
	static final String SIN_DATOS = "Sin datos para mostrar";

	// La JVM corre en UTC a propósito; la hora que se muestra en las planillas es la de Argentina.
	static final ZoneId ZONA = ZoneId.of("America/Argentina/Buenos_Aires");

	static final float ALTO_FILA = 20;
	static final float ALTO_MAX = 160;
	private static final double ALTO_LINEA_11 = 15;
	private static final double RELLENO_VERTICAL = 4;

	private final Clock reloj;
	private final MedidorTexto medidor;

	public ExportacionExcelService() {
		this(Clock.systemUTC());
	}

	ExportacionExcelService(Clock reloj) {
		this(reloj, MedidorTexto.PREDETERMINADO);
	}

	ExportacionExcelService(Clock reloj, MedidorTexto medidor) {
		this.reloj = reloj;
		this.medidor = medidor;
	}

	// Porcentaje de 0 a 100; en la celda se guarda como fracción (0,452) con formato de porcentaje.
	private record Pct(Double valor) {
	}

	public byte[] portafolio(Portafolio portafolio, Filtros filtros) {
		String textoFiltros = descripcion(filtros);
		return libro(wb -> {
			Hoja obras = new Hoja(wb, "Obras", "Portafolio de obras", "Obras según los filtros aplicados", textoFiltros);
			obras.encabezado("Obra", "Cliente", "Tipo de cliente", "Tipo de obra", "Estado", "Inicio", "Fin", "Presupuesto",
					"Gastado", "Avance plan", "Avance real", "Desvío de plazo (días)", "Certificado", "Cobrado",
					"Facturado sin cobrar", "Sin certificar", "Falta cobrar", "Avisos urgentes");
			for (ResumenProyecto p : portafolio.proyectos()) {
				ResumenCertificacion c = p.certificacion();
				obras.fila(p.nombre(), p.cliente(), p.tipoCliente(), p.tipoObra(), p.estado(), p.fechaInicio(), p.fechaFin(),
						p.presupuesto(), p.costoReal(), new Pct(p.avancePlan()), new Pct(p.avanceReal()), p.desvioDias(),
						c.certificado(), c.cobrado(), c.pendienteCobro(), c.saldoPorCertificar(), c.saldoPorCobrar(),
						p.alertas().stream().filter(a -> a.nivel() == NivelAlerta.CRITICA).map(a -> a.titulo())
								.reduce((a, b) -> a + "; " + b).orElse(""));
			}
			obras.total("Total (" + portafolio.totales().proyectos() + " obras)", 7, 8, 12, 13, 14, 15, 16);
			obras.cerrar();

			Hoja aprendizaje = new Hoja(wb, "Aprendizaje", "Aprendizaje por tipo de obra",
					"Desvío promedio por tipo de obra (+ = de más, − = de menos)", textoFiltros);
			aprendizaje.encabezado("Tipo de obra", "Obras", "Desvío de plazo", "Obras con plazo", "Desvío de costo",
					"Obras con costos", "Rubro que más se excede", "Desvío del rubro");
			for (AprendizajeTipoObra a : portafolio.aprendizaje()) {
				aprendizaje.fila(a.tipoObra() == null ? "Sin clasificar" : a.tipoObra(), a.obras(), new Pct(a.desvioPlazo()),
						a.obrasConPlazo(), new Pct(a.desvioCosto()), a.obrasConCosto(), a.rubroMasExcedido(),
						new Pct(a.desvioRubro()));
			}
			aprendizaje.cerrar();
		});
	}

	public byte[] cobranzas(Cobranzas cobranzas) {
		return libro(wb -> {
			Hoja obras = new Hoja(wb, "Obras", "Cobranzas", "Lo que falta certificar y cobrar, por obra", null);
			obras.encabezado("Prioridad", "Motivo", "Obra", "Cliente", "Estado", "Avance", "Contrato", "Certificado",
					"Cobrado", EtiquetasResumenCobranzas.FACTURADO_SIN_COBRAR, EtiquetasResumenCobranzas.SIN_CERTIFICAR,
					"Falta cobrar", "Última certificación");
			for (ObraCobranza o : cobranzas.obras()) {
				ResumenCertificacion c = o.certificacion();
				obras.fila(o.nivel(), o.motivo(), o.nombre(), o.cliente(), o.estado(), new Pct(o.avanceReal()), c.montoContrato(),
						c.certificado(), c.cobrado(), c.pendienteCobro(), c.saldoPorCertificar(), c.saldoPorCobrar(),
						c.ultimaCertificacion());
			}
			obras.total("Total", 9, 10, 11);
			obras.cerrar();

			Hoja facturas = new Hoja(wb, "Facturas sin cobrar", "Cobranzas: facturas sin cobrar",
					"Certificaciones emitidas y no cobradas", null);
			facturas.encabezado("Obra", "N.º", "Tipo", "Emitida", "Factura", "Monto", "Días sin cobrar");
			for (FacturaPendiente f : cobranzas.facturas()) {
				facturas.fila(f.proyecto(), f.numero(), f.tipo(), f.fechaEmision(), f.nroFactura(), f.monto(), f.dias());
			}
			facturas.total("Total", 5);
			facturas.cerrar();
		});
	}

	public byte[] certificaciones(Proyecto proyecto, List<Certificacion> lista, ResumenCertificacion resumen) {
		return libro(wb -> {
			Hoja hoja = new Hoja(wb, "Certificaciones", "Certificaciones", "Obra: " + proyecto.getNombre(), null);
			hoja.encabezado("N.º", "Tipo", "Emitida", "Porcentaje", "Monto", "Factura", "Estado", "Cobrada el",
					"Observaciones");
			for (Certificacion c : lista) {
				hoja.fila(c.getNumero(), c.getTipo(), c.getFechaEmision(),
						new Pct(c.getPorcentaje() == null ? null : c.getPorcentaje().doubleValue()), c.getMonto(),
						c.getNroFactura(), c.getEstado(), c.getFechaCobro(), c.getObservaciones());
			}
			hoja.total("Total certificado", 4);
			hoja.vacia();
			hoja.dato(EtiquetasResumenCertificaciones.MONTO_CONTRATO, resumen.montoContrato(), 4);
			hoja.dato(EtiquetasResumenCertificaciones.COBRADO, resumen.cobrado(), 4);
			hoja.dato(EtiquetasResumenCertificaciones.PENDIENTE_COBRO, resumen.pendienteCobro(), 4);
			hoja.dato(EtiquetasResumenCertificaciones.SALDO_POR_CERTIFICAR, resumen.saldoPorCertificar(), 4);
			hoja.dato(EtiquetasResumenCertificaciones.FALTA_COBRAR, resumen.saldoPorCobrar(), 4);
			hoja.cerrar();
		});
	}

	private interface Contenido {
		void escribir(XSSFWorkbook wb);
	}

	private static byte[] libro(Contenido contenido) {
		try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream salida = new ByteArrayOutputStream()) {
			contenido.escribir(wb);
			// Con los valores calculados guardados, los totales se ven también en visores que no recalculan.
			wb.getCreationHelper().createFormulaEvaluator().evaluateAll();
			wb.setForceFormulaRecalculation(true);
			wb.write(salida);
			return salida.toByteArray();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private String generado() {
		return "Generado el " + ZonedDateTime.now(reloj.withZone(ZONA)).format(FECHA_HORA);
	}

	static String etiqueta(Enum<?> valor) {
		return ETIQUETAS.getOrDefault(valor, valor.name());
	}

	static String pesos(BigDecimal monto) {
		return String.format(AR, "$ %,.2f", monto);
	}

	static String descripcion(Filtros f) {
		List<String> partes = new ArrayList<>();
		if (f != null) {
			agregar(partes, "Tipo de cliente", f.tiposCliente());
			agregar(partes, "Tipo de obra", f.tiposObra());
			agregar(partes, "Estado", f.estados());
			if (f.anio() != null) {
				partes.add("Año: " + f.anio());
			}
			if (f.montoMin() != null) {
				partes.add("Presupuesto desde " + pesos(f.montoMin()));
			}
			if (f.montoMax() != null) {
				partes.add("Presupuesto hasta " + pesos(f.montoMax()));
			}
			if (f.desde() != null) {
				partes.add("Fecha desde " + f.desde().format(FECHA));
			}
			if (f.hasta() != null) {
				partes.add("Fecha hasta " + f.hasta().format(FECHA));
			}
		}
		return "Filtros: " + (partes.isEmpty() ? "ninguno" : String.join(" | ", partes));
	}

	private static void agregar(List<String> partes, String nombre, List<? extends Enum<?>> valores) {
		if (valores != null && !valores.isEmpty()) {
			partes.add(nombre + ": " + String.join(", ", valores.stream().map(ExportacionExcelService::etiqueta).toList()));
		}
	}

	private enum Tipo {
		TEXTO, ETIQUETA, DETALLE, PESOS, PCT, ENTERO, FECHA, ESTADO
	}

	private enum Fondo {
		BLANCO(null, false), BANDA("f4f6fb", false), TOTAL("dcebf8", true), RESUMEN("f4f6fb", true);

		final String color;
		final boolean negrita;

		Fondo(String color, boolean negrita) {
			this.color = color;
			this.negrita = negrita;
		}
	}

	// Relleno suave + texto oscuro del mismo tono: el estado nunca depende solo del color.
	enum Tono {
		NINGUNO(null, null), OK("dff3e7", "14673a"), ATENCION("fbebd3", "8a5209"), PELIGRO("fbe0de", "a12d26"),
		INFO("dcebf8", "0b4880"), NEUTRO("eceef3", "4b5563");

		final String fondo;
		final String texto;

		Tono(String fondo, String texto) {
			this.fondo = fondo;
			this.texto = texto;
		}
	}

	static Tono tono(Enum<?> valor) {
		return switch (valor) {
			case NivelAlerta n when n == NivelAlerta.CRITICA -> Tono.PELIGRO;
			case NivelAlerta n when n == NivelAlerta.ADVERTENCIA -> Tono.ATENCION;
			case NivelAlerta n -> Tono.OK;
			case EstadoCertificacion e when e == EstadoCertificacion.COBRADA -> Tono.OK;
			case EstadoCertificacion e -> Tono.ATENCION;
			case EstadoProyecto e when e == EstadoProyecto.EN_CURSO -> Tono.INFO;
			case EstadoProyecto e when e == EstadoProyecto.FINALIZADO -> Tono.OK;
			case EstadoProyecto e -> Tono.NEUTRO;
			default -> Tono.NINGUNO;
		};
	}

	private record Estilo(Tipo tipo, Fondo fondo, Tono tono) {
	}

	private record Fuente(boolean negrita, boolean cursiva, int tamanio, String color) {
	}

	private static final String PRIMARIO = "0f5fa6";
	private static final String PRIMARIO_OSCURO = "0b4880";
	private static final String FONDO = "f4f6fb";
	private static final String TEXTO = "1c1f2a";
	private static final String ATENUADO = "6b7280";
	private static final String BORDE = "e2e5ec";

	private static final int ANCHO_MIN = 10;
	private static final int ANCHO_MAX_COMPACTO = 24;
	private static final int ANCHO_MAX_TEXTO = 60;

	// Textos de una fila que se ajustan al ancho de su columna (null en las demás).
	private record FilaTexto(Row fila, String[] textos) {
	}

	// Texto de una fila o banda que ocupa varias columnas combinadas.
	private record Combinada(Row fila, String texto, int desde, int hasta, Fuente fuente, float altoBase) {
	}

	// Una hoja con bloque de título, encabezado y filas; cada valor se escribe según su tipo.
	// La altura de las filas se fija al cerrar, cuando ya se conoce el ancho final de las columnas.
	private final class Hoja {
		private final XSSFWorkbook wb;
		private final XSSFSheet sheet;
		private final String titulo;
		private final String subtitulo;
		private final String filtros;
		private final Map<Estilo, XSSFCellStyle> estilos = new HashMap<>();
		private final Map<Fuente, XSSFFont> fuentes = new HashMap<>();
		private int fila;
		private int filaEncabezado;
		private int columnas;
		private int datos;
		private boolean tablaCerrada;
		private double[] anchos;
		private double[] anchoEncabezado;
		private int[] anchoFinal;
		private String[] titulosEncabezado;
		private Row filaEncabezadoRow;
		private final List<FilaTexto> filasTexto = new ArrayList<>();
		private final List<Combinada> combinadas = new ArrayList<>();
		private Tipo[] tipos;
		private BigDecimal[] sumas;

		Hoja(XSSFWorkbook wb, String nombre, String titulo, String subtitulo, String filtros) {
			this.wb = wb;
			this.sheet = wb.createSheet(nombre);
			this.titulo = titulo;
			this.subtitulo = subtitulo;
			this.filtros = filtros;
			sheet.setDisplayGridlines(false);
		}

		void encabezado(String... titulos) {
			columnas = titulos.length;
			anchos = new double[columnas];
			anchoEncabezado = new double[columnas];
			tipos = new Tipo[columnas];
			sumas = new BigDecimal[columnas];

			bloqueTitulo();
			filaEncabezado = ++fila;
			Row row = sheet.createRow(fila++);
			row.setHeightInPoints(34);
			titulosEncabezado = titulos;
			filaEncabezadoRow = row;
			XSSFCellStyle estiloEncabezado = estiloEncabezado();
			for (int i = 0; i < columnas; i++) {
				Cell c = row.createCell(i);
				c.setCellValue(titulos[i]);
				c.setCellStyle(estiloEncabezado);
				double completo = medidor.ancho(titulos[i], true, 11);
				anchoEncabezado[i] = completo <= MedidorTexto.pixelesColumna(16) ? completo : palabraMasLarga(titulos[i]);
			}
			sheet.createFreezePane(0, fila);
			configurarImpresion();
		}

		void fila(Object... valores) {
			Fondo fondo = datos % 2 == 1 ? Fondo.BANDA : Fondo.BLANCO;
			datos++;
			Row row = sheet.createRow(fila++);
			row.setHeightInPoints(ALTO_FILA);
			String[] textos = new String[columnas];
			for (int i = 0; i < columnas; i++) {
				escribir(row.createCell(i), i < valores.length ? valores[i] : null, fondo, i, textos);
			}
			filasTexto.add(new FilaTexto(row, textos));
		}

		// Fila de totales: la etiqueta en la primera columna y, en las columnas indicadas, un SUBTOTAL
		// de los datos (suma solo las filas visibles, así acompaña al filtro automático de la tabla).
		void total(String etiqueta, int... columnasSuma) {
			finTabla();
			if (datos == 0) {
				return;
			}
			Row row = sheet.createRow(fila++);
			row.setHeightInPoints(24);
			for (int i = 0; i < columnas; i++) {
				Cell c = row.createCell(i);
				c.setCellStyle(estilo(i == 0 ? Tipo.ETIQUETA : tipos[i] == null ? Tipo.TEXTO : tipos[i], Fondo.TOTAL, Tono.NINGUNO));
			}
			row.getCell(0).setCellValue(etiqueta);
			int primera = filaEncabezado + 2;
			int ultima = filaEncabezado + 1 + datos;
			for (int col : columnasSuma) {
				String letra = CellReference.convertNumToColString(col);
				Cell c = row.getCell(col);
				c.setCellFormula("SUBTOTAL(109," + letra + primera + ":" + letra + ultima + ")");
				c.setCellStyle(estilo(tipos[col] == null ? Tipo.PESOS : tipos[col], Fondo.TOTAL, Tono.NINGUNO));
				if (sumas[col] != null) {
					medir(col, pesos(sumas[col]), true);
				}
			}
		}

		// Renglón de resumen: la etiqueta ocupa desde la primera columna hasta la anterior a columnaValor.
		void dato(String etiqueta, BigDecimal valor, int columnaValor) {
			finTabla();
			Row row = sheet.createRow(fila++);
			row.setHeightInPoints(ALTO_FILA);
			XSSFCellStyle estiloEtiqueta = estilo(Tipo.DETALLE, Fondo.RESUMEN, Tono.NINGUNO);
			for (int i = 0; i < columnaValor; i++) {
				row.createCell(i).setCellStyle(estiloEtiqueta);
			}
			row.getCell(0).setCellValue(etiqueta);
			if (columnaValor > 1) {
				sheet.addMergedRegion(new CellRangeAddress(row.getRowNum(), row.getRowNum(), 0, columnaValor - 1));
			}
			combinadas.add(new Combinada(row, etiqueta, 0, Math.max(columnaValor - 1, 0), new Fuente(true, false, 11, TEXTO), ALTO_FILA));
			Cell c = row.createCell(columnaValor);
			c.setCellStyle(estilo(Tipo.PESOS, Fondo.RESUMEN, Tono.NINGUNO));
			if (valor != null) {
				c.setCellValue(valor.doubleValue());
				medir(columnaValor, pesos(valor), true);
			}
		}

		void vacia() {
			finTabla();
			fila++;
		}

		void cerrar() {
			finTabla();
			anchoFinal = new int[columnas];
			for (int i = 0; i < columnas; i++) {
				int ancho = MedidorTexto.anchoColumnaPara(Math.max(anchos[i], anchoEncabezado[i])) + 1;
				int tope = tipos[i] == Tipo.TEXTO ? ANCHO_MAX_TEXTO : ANCHO_MAX_COMPACTO;
				anchoFinal[i] = Math.min(Math.max(ancho, ANCHO_MIN), tope);
				sheet.setColumnWidth(i, anchoFinal[i] * 256);
			}
			ajustarAlturas();
		}

		// Excel no recalcula la altura de filas generadas por programa ni la de celdas combinadas:
		// se calcula la cantidad de líneas de cada texto midiéndolo contra el ancho de su columna.
		private void ajustarAlturas() {
			for (FilaTexto f : filasTexto) {
				int lineas = 1;
				for (int i = 0; i < columnas; i++) {
					if (f.textos()[i] != null) {
						lineas = Math.max(lineas, medidor.lineas(f.textos()[i], MedidorTexto.pixelesColumna(anchoFinal[i]), false, 11));
					}
				}
				f.fila().setHeightInPoints(alto(ALTO_FILA, lineas, 11));
			}
			if (filaEncabezadoRow != null) {
				int lineas = 1;
				for (int i = 0; i < columnas; i++) {
					lineas = Math.max(lineas, medidor.lineas(titulosEncabezado[i], MedidorTexto.pixelesColumna(anchoFinal[i]), true, 11));
				}
				filaEncabezadoRow.setHeightInPoints(alto(34, lineas, 11));
			}
			for (Combinada c : combinadas) {
				double pixeles = 0;
				for (int i = c.desde(); i <= c.hasta(); i++) {
					pixeles += MedidorTexto.pixelesColumna(anchoFinal[i]);
				}
				int lineas = medidor.lineas(c.texto(), pixeles, c.fuente().negrita(), c.fuente().tamanio());
				c.fila().setHeightInPoints(alto(c.altoBase(), lineas, c.fuente().tamanio()));
			}
		}

		private static float alto(float base, int lineas, int tamanio) {
			if (lineas <= 1) {
				return base;
			}
			return (float) Math.min(ALTO_MAX, Math.max(base, lineas * ALTO_LINEA_11 * tamanio / 11 + RELLENO_VERTICAL));
		}

		private void finTabla() {
			if (tablaCerrada) {
				return;
			}
			tablaCerrada = true;
			if (datos > 0) {
				sheet.setAutoFilter(new CellRangeAddress(filaEncabezado, filaEncabezado + datos, 0, columnas - 1));
				return;
			}
			Row row = sheet.createRow(fila++);
			row.setHeightInPoints(28);
			XSSFCellStyle vacio = estiloLibre(null, new Fuente(false, true, 11, ATENUADO), HorizontalAlignment.CENTER);
			vacio.setWrapText(true);
			for (int i = 0; i < columnas; i++) {
				row.createCell(i).setCellStyle(vacio);
			}
			row.getCell(0).setCellValue(SIN_DATOS);
			if (columnas > 1) {
				sheet.addMergedRegion(new CellRangeAddress(row.getRowNum(), row.getRowNum(), 0, columnas - 1));
			}
			combinadas.add(new Combinada(row, SIN_DATOS, 0, columnas - 1, new Fuente(false, true, 11, ATENUADO), 28));
		}

		private void bloqueTitulo() {
			String generado = generado();
			String meta = filtros == null ? generado : generado + "  |  " + filtros;
			Object[][] lineas = {
					{ titulo, PRIMARIO_OSCURO, new Fuente(true, false, 18, "ffffff"), 32f },
					{ subtitulo, PRIMARIO, new Fuente(false, false, 12, "ffffff"), 22f },
					{ meta, FONDO, new Fuente(false, false, 10, ATENUADO), 20f } };
			for (Object[] l : lineas) {
				Row row = sheet.createRow(fila++);
				row.setHeightInPoints((Float) l[3]);
				XSSFCellStyle estilo = estiloLibre((String) l[1], (Fuente) l[2], HorizontalAlignment.LEFT);
				estilo.setWrapText(true);
				for (int i = 0; i < columnas; i++) {
					row.createCell(i).setCellStyle(estilo);
				}
				row.getCell(0).setCellValue((String) l[0]);
				if (columnas > 1) {
					sheet.addMergedRegion(new CellRangeAddress(row.getRowNum(), row.getRowNum(), 0, columnas - 1));
				}
				combinadas.add(new Combinada(row, (String) l[0], 0, columnas - 1, (Fuente) l[2], (Float) l[3]));
			}
		}

		private void configurarImpresion() {
			sheet.setFitToPage(true);
			sheet.setHorizontallyCenter(true);
			PrintSetup impresion = sheet.getPrintSetup();
			impresion.setPaperSize(PrintSetup.A4_PAPERSIZE);
			impresion.setLandscape(true);
			impresion.setFitWidth((short) 1);
			impresion.setFitHeight((short) 0);
			sheet.setRepeatingRows(new CellRangeAddress(filaEncabezado, filaEncabezado, 0, columnas - 1));
			sheet.getFooter().setCenter("Página &P de &N");
		}

		private void escribir(Cell celda, Object valor, Fondo fondo, int col, String[] textos) {
			Tipo tipo;
			Tono tono = Tono.NINGUNO;
			switch (valor) {
				case null -> tipo = tipos[col] == null ? Tipo.TEXTO : tipos[col];
				case BigDecimal b -> {
					tipo = Tipo.PESOS;
					celda.setCellValue(b.doubleValue());
					sumas[col] = sumas[col] == null ? b : sumas[col].add(b);
					medir(col, pesos(b), false);
				}
				case Pct p -> {
					tipo = Tipo.PCT;
					if (p.valor() != null) {
						celda.setCellValue(p.valor() / 100);
						medir(col, "-100,0%", false);
					}
				}
				case Number n -> {
					tipo = Tipo.ENTERO;
					celda.setCellValue(n.doubleValue());
					medir(col, String.valueOf(n), false);
				}
				case LocalDate d -> {
					tipo = Tipo.FECHA;
					celda.setCellValue(d);
					medir(col, "00/00/0000", false);
				}
				case Enum<?> e -> {
					tono = tono(e);
					tipo = tono == Tono.NINGUNO ? Tipo.TEXTO : Tipo.ESTADO;
					celda.setCellValue(etiqueta(e));
					medir(col, etiqueta(e), tono != Tono.NINGUNO);
				}
				default -> {
					tipo = Tipo.TEXTO;
					celda.setCellValue(valor.toString());
					medir(col, valor.toString(), false);
				}
			}
			if (valor != null && tipos[col] == null) {
				tipos[col] = tipo;
			}
			if (tipo == Tipo.TEXTO && valor != null) {
				textos[col] = celda.getStringCellValue();
			}
			celda.setCellStyle(estilo(tipo, fondo, tono));
		}

		private void medir(int col, String texto, boolean negrita) {
			anchos[col] = Math.max(anchos[col], medidor.ancho(texto, negrita, 11));
		}

		private double palabraMasLarga(String texto) {
			double mayor = 0;
			for (String palabra : texto.split(" ")) {
				mayor = Math.max(mayor, medidor.ancho(palabra, true, 11));
			}
			return mayor;
		}

		private XSSFColor color(String hex) {
			return new XSSFColor(HexFormat.of().parseHex(hex), null);
		}

		private XSSFFont fuente(Fuente f) {
			return fuentes.computeIfAbsent(f, k -> {
				XSSFFont font = wb.createFont();
				font.setFontName("Calibri");
				font.setFontHeightInPoints((short) k.tamanio());
				font.setBold(k.negrita());
				font.setItalic(k.cursiva());
				font.setColor(color(k.color()));
				return font;
			});
		}

		private void bordes(XSSFCellStyle s, BorderStyle estilo, String colorSuperior) {
			s.setBorderTop(colorSuperior == null ? BorderStyle.THIN : estilo);
			s.setBorderBottom(BorderStyle.THIN);
			s.setBorderLeft(BorderStyle.THIN);
			s.setBorderRight(BorderStyle.THIN);
			s.setTopBorderColor(color(colorSuperior == null ? BORDE : colorSuperior));
			s.setBottomBorderColor(color(BORDE));
			s.setLeftBorderColor(color(BORDE));
			s.setRightBorderColor(color(BORDE));
		}

		private XSSFCellStyle estiloLibre(String fondo, Fuente fuente, HorizontalAlignment alineacion) {
			XSSFCellStyle s = wb.createCellStyle();
			s.setFont(fuente(fuente));
			s.setAlignment(alineacion);
			s.setVerticalAlignment(VerticalAlignment.CENTER);
			if (fondo != null) {
				s.setFillForegroundColor(color(fondo));
				s.setFillPattern(FillPatternType.SOLID_FOREGROUND);
			}
			return s;
		}

		private XSSFCellStyle estiloEncabezado() {
			XSSFCellStyle s = estiloLibre(PRIMARIO, new Fuente(true, false, 11, "ffffff"), HorizontalAlignment.CENTER);
			s.setWrapText(true);
			s.setBorderBottom(BorderStyle.THIN);
			s.setBorderLeft(BorderStyle.THIN);
			s.setBorderRight(BorderStyle.THIN);
			s.setBottomBorderColor(color(PRIMARIO_OSCURO));
			s.setLeftBorderColor(color(PRIMARIO_OSCURO));
			s.setRightBorderColor(color(PRIMARIO_OSCURO));
			return s;
		}

		private XSSFCellStyle estilo(Tipo tipo, Fondo fondo, Tono tono) {
			return estilos.computeIfAbsent(new Estilo(tipo, fondo, tono), k -> {
				HorizontalAlignment alineacion = switch (tipo) {
					case TEXTO, ETIQUETA, DETALLE -> HorizontalAlignment.LEFT;
					case PESOS, PCT, ENTERO -> HorizontalAlignment.RIGHT;
					case FECHA, ESTADO -> HorizontalAlignment.CENTER;
				};
				boolean negrita = fondo.negrita || tono != Tono.NINGUNO;
				XSSFCellStyle s = estiloLibre(tono != Tono.NINGUNO ? tono.fondo : fondo.color,
						new Fuente(negrita, false, 11, tono != Tono.NINGUNO ? tono.texto : TEXTO), alineacion);
				s.setWrapText(tipo == Tipo.TEXTO || tipo == Tipo.DETALLE);
				bordes(s, BorderStyle.MEDIUM, fondo == Fondo.TOTAL ? PRIMARIO : null);
				String formato = switch (tipo) {
					case PESOS -> "$ #,##0.00";
					case PCT -> "0.0%";
					case ENTERO -> "0";
					case FECHA -> "dd/mm/yyyy";
					default -> null;
				};
				if (formato != null) {
					s.setDataFormat(wb.createDataFormat().getFormat(formato));
				}
				return s;
			});
		}
	}
}
