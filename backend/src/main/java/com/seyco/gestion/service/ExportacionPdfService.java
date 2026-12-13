package com.seyco.gestion.service;

import static com.seyco.gestion.service.ExportacionExcelService.AR;
import static com.seyco.gestion.service.ExportacionExcelService.FECHA;
import static com.seyco.gestion.service.ExportacionExcelService.FECHA_HORA;
import static com.seyco.gestion.service.ExportacionExcelService.SIN_DATOS;
import static com.seyco.gestion.service.ExportacionExcelService.ZONA;
import static com.seyco.gestion.service.ExportacionExcelService.descripcion;
import static com.seyco.gestion.service.ExportacionExcelService.etiqueta;
import static com.seyco.gestion.service.ExportacionExcelService.pesos;
import static com.seyco.gestion.service.ExportacionExcelService.tono;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.function.Consumer;

import org.openpdf.text.Document;
import org.openpdf.text.DocumentException;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfDate;
import org.openpdf.text.pdf.PdfName;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfPageEventHelper;
import org.openpdf.text.pdf.PdfString;
import org.openpdf.text.pdf.PdfTemplate;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.stereotype.Service;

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
import com.seyco.gestion.entity.Proyecto;
import com.seyco.gestion.service.ExportacionExcelService.Tono;
import com.seyco.gestion.service.PortafolioService.Filtros;

// Informes en PDF (A4) con el mismo contenido y el mismo orden de columnas que las planillas Excel:
// Portafolio (con los filtros aplicados), Cobranzas y las certificaciones de una obra.
// No lleva marca ni nombre de la aplicación. Las fechas se muestran en hora de Argentina.
@Service
public class ExportacionPdfService {

	public static final String PDF = "application/pdf";

	private static final Color PRIMARIO = new Color(0x0f5fa6);
	private static final Color PRIMARIO_OSCURO = new Color(0x0b4880);
	private static final Color FONDO = new Color(0xf4f6fb);
	private static final Color TEXTO = new Color(0x1c1f2a);
	private static final Color ATENUADO = new Color(0x6b7280);
	private static final Color BORDE = new Color(0xe2e5ec);
	private static final Color FONDO_TOTAL = new Color(0xdcebf8);

	// Los textos de los acentos y la ñ salen de la codificación Windows-1252 de la fuente estándar:
	// no hace falta embeber ninguna fuente (cubre también "–", "…" y "º").
	private static final BaseFont REGULAR = base(BaseFont.HELVETICA);
	private static final BaseFont NEGRITA = base(BaseFont.HELVETICA_BOLD);
	private static final BaseFont CURSIVA = base(BaseFont.HELVETICA_OBLIQUE);

	private static final float PAD = 3.5f;
	private static final float TAMANIO_MAX = 8f;
	private static final float TAMANIO_MIN = 5.5f;
	private static final float ANCHO_TEXTO_COMODO = 70;
	private static final float ANCHO_TEXTO_MAX = 220;
	private static final float ANCHO_PALABRA_MAX = 45;

	private final Clock reloj;

	public ExportacionPdfService() {
		this(Clock.systemUTC());
	}

	ExportacionPdfService(Clock reloj) {
		this.reloj = reloj;
	}

	// Fecha de hoy en Argentina, para el nombre del archivo (la JVM corre en UTC).
	public String fechaArchivo() {
		return LocalDate.now(reloj.withZone(ZONA)).toString();
	}

	private static BaseFont base(String nombre) {
		try {
			return BaseFont.createFont(nombre, BaseFont.WINANSI, BaseFont.NOT_EMBEDDED);
		} catch (DocumentException | IOException e) {
			throw new IllegalStateException(e);
		}
	}

	// Porcentaje de 0 a 100.
	private record Pct(Double valor) {
	}

	private enum Tipo {
		TEXTO, PESOS, PCT, ENTERO, FECHA, ESTADO
	}

	private record Celda(String texto, Tipo tipo, Tono tono) {
	}

	private record Tarjeta(String etiqueta, String valor, Color color, String nota) {
		Tarjeta(String etiqueta, String valor, Color color) {
			this(etiqueta, valor, color, null);
		}
	}

	public byte[] portafolio(Portafolio portafolio, Filtros filtros) {
		TotalesPortafolio t = portafolio.totales();
		return informe("Portafolio de obras", descripcion(filtros), true, doc -> {
			doc.tarjetas(5, List.of(new Tarjeta("Obras", String.valueOf(t.proyectos()), TEXTO),
					new Tarjeta("En curso", String.valueOf(t.enCurso()), TEXTO),
					new Tarjeta("Obras con avisos urgentes", String.valueOf(t.conAlertasCriticas()),
							t.conAlertasCriticas() > 0 ? texto(Tono.PELIGRO) : TEXTO),
					new Tarjeta("Presupuesto", pesos(t.presupuesto()), TEXTO),
					new Tarjeta("Gastado", pesos(t.costoReal()), TEXTO),
					new Tarjeta("Certificado", pesos(t.certificado()), TEXTO),
					new Tarjeta("Cobrado", pesos(t.cobrado()), texto(Tono.OK)),
					new Tarjeta("Facturado sin cobrar", pesos(t.pendienteCobro()), texto(Tono.ATENCION)),
					new Tarjeta("Sin certificar", pesos(t.saldoPorCertificar()), texto(Tono.ATENCION)),
					new Tarjeta("Falta cobrar", pesos(t.saldoPorCobrar()), PRIMARIO_OSCURO)));

			Tabla obras = new Tabla("Obra", "Cliente", "Tipo de cliente", "Tipo de obra", "Estado", "Inicio", "Fin",
					"Presupuesto", "Gastado", "Avance plan", "Avance real", "Desvío de plazo (días)", "Certificado", "Cobrado",
					"Facturado sin cobrar", "Sin certificar", "Falta cobrar", "Avisos urgentes");
			for (ResumenProyecto p : portafolio.proyectos()) {
				ResumenCertificacion c = p.certificacion();
				obras.fila(p.nombre(), p.cliente(), p.tipoCliente(), p.tipoObra(), p.estado(), p.fechaInicio(), p.fechaFin(),
						p.presupuesto(), p.costoReal(), new Pct(p.avancePlan()), new Pct(p.avanceReal()), p.desvioDias(),
						c.certificado(), c.cobrado(), c.pendienteCobro(), c.saldoPorCertificar(), c.saldoPorCobrar(),
						p.alertas().stream().filter(a -> a.nivel() == NivelAlerta.CRITICA).map(a -> a.titulo())
								.reduce((a, b) -> a + "; " + b).orElse(""));
			}
			obras.total("Total (" + t.proyectos() + " obras)", 7, 8, 12, 13, 14, 15, 16);
			doc.tabla("Obras", "Obras según los filtros aplicados", obras);

			Tabla aprendizaje = new Tabla("Tipo de obra", "Obras", "Desvío de plazo", "Obras con plazo", "Desvío de costo",
					"Obras con costos", "Rubro que más se excede", "Desvío del rubro");
			for (AprendizajeTipoObra a : portafolio.aprendizaje()) {
				aprendizaje.fila(a.tipoObra() == null ? "Sin clasificar" : a.tipoObra(), a.obras(), new Pct(a.desvioPlazo()),
						a.obrasConPlazo(), new Pct(a.desvioCosto()), a.obrasConCosto(), a.rubroMasExcedido(),
						new Pct(a.desvioRubro()));
			}
			doc.tabla("Aprendizaje por tipo de obra", "Desvío promedio por tipo de obra (+ = de más, - = de menos)", aprendizaje);
		});
	}

	public byte[] cobranzas(Cobranzas cobranzas) {
		return informe("Cobranzas", "Lo que falta certificar y cobrar, por obra", true, doc -> {
			boolean hayTerminadas = cobranzas.obrasTerminadasConSaldo() > 0;
			doc.tarjetas(4, List.of(
					new Tarjeta(EtiquetasResumenCobranzas.FALTA_COBRAR_EN_TOTAL, pesos(cobranzas.porCobrar()), PRIMARIO_OSCURO,
							EtiquetasResumenCobranzas.NOTA_FALTA_COBRAR_EN_TOTAL),
					new Tarjeta(EtiquetasResumenCobranzas.FACTURADO_SIN_COBRAR, pesos(cobranzas.facturadoSinCobrar()),
							texto(Tono.ATENCION)),
					new Tarjeta(EtiquetasResumenCobranzas.SIN_CERTIFICAR, pesos(cobranzas.sinCertificar()), texto(Tono.ATENCION),
							EtiquetasResumenCobranzas.NOTA_SIN_CERTIFICAR),
					new Tarjeta(EtiquetasResumenCobranzas.SE_PUEDE_PERDER, pesos(cobranzas.sinCertificarTerminadas()),
							texto(hayTerminadas ? Tono.PELIGRO : Tono.OK),
							EtiquetasResumenCobranzas.notaSePuedePerder(cobranzas.obrasTerminadasConSaldo()))));

			Tabla obras = new Tabla("Prioridad", "Motivo", "Obra", "Cliente", "Estado", "Avance", "Contrato", "Certificado",
					"Cobrado", EtiquetasResumenCobranzas.FACTURADO_SIN_COBRAR, EtiquetasResumenCobranzas.SIN_CERTIFICAR,
					"Falta cobrar", "Última certificación");
			for (ObraCobranza o : cobranzas.obras()) {
				ResumenCertificacion c = o.certificacion();
				obras.fila(o.nivel(), o.motivo(), o.nombre(), o.cliente(), o.estado(), new Pct(o.avanceReal()), c.montoContrato(),
						c.certificado(), c.cobrado(), c.pendienteCobro(), c.saldoPorCertificar(), c.saldoPorCobrar(),
						c.ultimaCertificacion());
			}
			obras.total("Total", 9, 10, 11);
			doc.tabla("Obras", "Lo que falta certificar y cobrar, por obra", obras);

			Tabla facturas = new Tabla("Obra", "N.º", "Tipo", "Emitida", "Factura", "Monto", "Días sin cobrar");
			for (FacturaPendiente f : cobranzas.facturas()) {
				facturas.fila(f.proyecto(), f.numero(), f.tipo(), f.fechaEmision(), f.nroFactura(), f.monto(), f.dias());
			}
			facturas.total("Total", 5);
			doc.tabla("Facturas sin cobrar", "Certificaciones emitidas y no cobradas", facturas);
		});
	}

	public byte[] certificaciones(Proyecto proyecto, List<Certificacion> lista, ResumenCertificacion resumen) {
		String obra = limpiar(proyecto.getNombre());
		return informe("Certificaciones – " + obra, "Obra: " + obra, true, doc -> {
			doc.tarjetas(3, List.of(new Tarjeta(EtiquetasResumenCertificaciones.MONTO_CONTRATO, pesos(resumen.montoContrato()), TEXTO),
					new Tarjeta("Certificado", pesos(resumen.certificado()), TEXTO),
					new Tarjeta(EtiquetasResumenCertificaciones.COBRADO, pesos(resumen.cobrado()), texto(Tono.OK)),
					new Tarjeta(EtiquetasResumenCertificaciones.PENDIENTE_COBRO, pesos(resumen.pendienteCobro()), texto(Tono.ATENCION)),
					new Tarjeta(EtiquetasResumenCertificaciones.SALDO_POR_CERTIFICAR, pesos(resumen.saldoPorCertificar()),
							texto(Tono.ATENCION)),
					new Tarjeta(EtiquetasResumenCertificaciones.FALTA_COBRAR, pesos(resumen.saldoPorCobrar()), PRIMARIO_OSCURO)));

			Tabla tabla = new Tabla("N.º", "Tipo", "Emitida", "Porcentaje", "Monto", "Factura", "Estado", "Cobrada el",
					"Observaciones");
			for (Certificacion c : lista) {
				tabla.fila(c.getNumero(), c.getTipo(), c.getFechaEmision(),
						new Pct(c.getPorcentaje() == null ? null : c.getPorcentaje().doubleValue()), c.getMonto(),
						c.getNroFactura(), c.getEstado(), c.getFechaCobro(), c.getObservaciones());
			}
			tabla.total("Total certificado", 4);
			doc.tabla("Certificaciones", null, tabla);
		});
	}

	// ── Armado del documento ──

	private byte[] informe(String titulo, String alcance, boolean horizontal, Consumer<Informe> contenido) {
		ZonedDateTime ahora = ZonedDateTime.now(reloj.withZone(ZONA));
		Document documento = new Document(horizontal ? PageSize.A4.rotate() : PageSize.A4, 28, 28, 30, 42);
		ByteArrayOutputStream salida = new ByteArrayOutputStream();
		try {
			PdfWriter writer = PdfWriter.getInstance(documento, salida);
			Pie pie = new Pie();
			writer.setPageEvent(pie);
			documento.addTitle(titulo);
			documento.open();
			// Sin autor, y con la fecha de la hora de Argentina; el productor de la librería también lleva marca.
			PdfDate fecha = new PdfDate(GregorianCalendar.from(ahora));
			writer.getInfo().put(PdfName.CREATIONDATE, fecha);
			writer.getInfo().put(PdfName.MODDATE, fecha);
			writer.getInfo().put(PdfName.PRODUCER, new PdfString(""));

			Informe informe = new Informe(documento, writer);
			informe.cabecera(titulo, alcance, "Generado el " + ahora.format(FECHA_HORA));
			contenido.accept(informe);
			documento.close();
			return salida.toByteArray();
		} catch (DocumentException e) {
			throw new IllegalStateException(e);
		}
	}

	// "Página X de Y": el total se escribe al cerrar el documento, cuando ya se sabe.
	private static final class Pie extends PdfPageEventHelper {

		private static final float TAMANIO = 8;
		private PdfTemplate total;

		@Override
		public void onOpenDocument(PdfWriter writer, Document document) {
			total = writer.getDirectContent().createTemplate(30, 12);
		}

		@Override
		public void onEndPage(PdfWriter writer, Document document) {
			PdfContentByte cb = writer.getDirectContent();
			String texto = "Página " + writer.getPageNumber() + " de ";
			float ancho = REGULAR.getWidthPoint(texto, TAMANIO) + REGULAR.getWidthPoint("00", TAMANIO);
			float x = (document.getPageSize().getWidth() - ancho) / 2;
			float y = document.bottomMargin() - 22;
			cb.saveState();
			cb.setColorStroke(BORDE);
			cb.setLineWidth(0.5f);
			cb.moveTo(document.leftMargin(), y + 12);
			cb.lineTo(document.getPageSize().getWidth() - document.rightMargin(), y + 12);
			cb.stroke();
			cb.beginText();
			cb.setFontAndSize(REGULAR, TAMANIO);
			cb.setColorFill(ATENUADO);
			cb.setTextMatrix(x, y);
			cb.showText(texto);
			cb.endText();
			cb.addTemplate(total, x + REGULAR.getWidthPoint(texto, TAMANIO), y);
			cb.restoreState();
		}

		@Override
		public void onCloseDocument(PdfWriter writer, Document document) {
			total.beginText();
			total.setFontAndSize(REGULAR, TAMANIO);
			total.setColorFill(ATENUADO);
			total.setTextMatrix(0, 0);
			total.showText(String.valueOf(writer.getPageNumber() - 1));
			total.endText();
		}
	}

	private static final class Informe {

		private final Document documento;
		private final PdfWriter writer;

		Informe(Document documento, PdfWriter writer) {
			this.documento = documento;
			this.writer = writer;
		}

		void cabecera(String titulo, String alcance, String generado) {
			// Los títulos largos (nombres de obra) bajan de tamaño para no ocupar media página.
			float tamanio = titulo.length() > 110 ? 13 : titulo.length() > 60 ? 16 : 20;
			agregar(parrafo(limpiar(titulo), NEGRITA, tamanio, PRIMARIO_OSCURO, tamanio * 1.2f, 4));
			agregar(parrafo(limpiar(alcance), REGULAR, 10.5f, TEXTO, 14, 2));
			agregar(parrafo(generado, REGULAR, 9, ATENUADO, 12, 2));
			PdfPTable linea = new PdfPTable(1);
			linea.setWidthPercentage(100);
			linea.setSpacingBefore(4);
			linea.setSpacingAfter(6);
			PdfPCell c = new PdfPCell(new Phrase(" ", fuente(REGULAR, 2, TEXTO)));
			c.setBorder(Rectangle.BOTTOM);
			c.setBorderColorBottom(PRIMARIO);
			c.setBorderWidthBottom(1.5f);
			c.setPadding(0);
			linea.addCell(c);
			agregar(linea);
		}

		// Grilla de tarjetas con el indicador y su valor; las filas incompletas se rellenan.
		void tarjetas(int columnas, List<Tarjeta> tarjetas) {
			PdfPTable grilla = new PdfPTable(columnas);
			grilla.setWidthPercentage(100);
			grilla.setSpacingAfter(4);
			for (Tarjeta t : tarjetas) {
				PdfPCell c = new PdfPCell();
				c.setBackgroundColor(FONDO);
				c.setBorderWidth(3);
				c.setBorderColor(Color.WHITE);
				c.setPaddingTop(5);
				c.setPaddingBottom(6);
				c.setPaddingLeft(8);
				c.setPaddingRight(6);
				c.setNoWrap(false);
				c.addElement(parrafo(limpiar(t.etiqueta()), REGULAR, 7.5f, ATENUADO, 9.5f, 0));
				c.addElement(parrafo(t.valor(), NEGRITA, columnas > 3 ? 11 : 13, t.color(), 16, 1));
				if (t.nota() != null) {
					c.addElement(parrafo(limpiar(t.nota()), REGULAR, 6.5f, ATENUADO, 8.5f, 0));
				}
				grilla.addCell(c);
			}
			grilla.completeRow();
			agregar(grilla);
		}

		void tabla(String titulo, String descripcion, Tabla datos) {
			// Evita que el título quede solo al pie de una página, separado de su tabla.
			if (writer.getVerticalPosition(true) - documento.bottomMargin() < 90) {
				documento.newPage();
			}
			Paragraph t = parrafo(limpiar(titulo), NEGRITA, 12, PRIMARIO_OSCURO, 15, 0);
			t.setSpacingBefore(10);
			t.setKeepTogether(true);
			agregar(t);
			if (descripcion != null) {
				agregar(parrafo(limpiar(descripcion), REGULAR, 8.5f, ATENUADO, 11, 0));
			}
			float disponible = documento.right() - documento.left();
			PdfPTable tabla = datos.vacia() ? vacia() : datos.render(disponible);
			tabla.setSpacingBefore(4);
			tabla.setSpacingAfter(6);
			agregar(tabla);
		}

		private PdfPTable vacia() {
			PdfPTable t = new PdfPTable(1);
			t.setWidthPercentage(100);
			PdfPCell c = new PdfPCell(new Phrase(SIN_DATOS, fuente(CURSIVA, 9.5f, ATENUADO)));
			c.setHorizontalAlignment(Element.ALIGN_CENTER);
			c.setPadding(14);
			c.setBackgroundColor(FONDO);
			c.setBorderColor(BORDE);
			c.setBorderWidth(0.5f);
			t.addCell(c);
			return t;
		}

		private void agregar(Element e) {
			try {
				documento.add(e);
			} catch (DocumentException ex) {
				throw new IllegalStateException(ex);
			}
		}
	}

	private static Color texto(Tono tono) {
		return Color.decode("#" + tono.texto);
	}

	private static Color fondo(Tono tono) {
		return Color.decode("#" + tono.fondo);
	}

	private static Font fuente(BaseFont base, float tamanio, Color color) {
		return new Font(base, tamanio, Font.NORMAL, color);
	}

	private static Paragraph parrafo(String texto, BaseFont base, float tamanio, Color color, float interlineado, float despues) {
		Paragraph p = new Paragraph(texto, fuente(base, tamanio, color));
		p.setLeading(interlineado);
		p.setSpacingAfter(despues);
		return p;
	}

	// ── Tabla de datos ──

	private static final class Tabla {

		private final String[] titulos;
		private final List<Celda[]> filas = new ArrayList<>();
		private final Tipo[] tipos;
		private final BigDecimal[] sumas;
		private Celda[] total;

		Tabla(String... titulos) {
			this.titulos = titulos;
			this.tipos = new Tipo[titulos.length];
			this.sumas = new BigDecimal[titulos.length];
		}

		boolean vacia() {
			return filas.isEmpty();
		}

		void fila(Object... valores) {
			Celda[] fila = new Celda[titulos.length];
			for (int i = 0; i < titulos.length; i++) {
				fila[i] = celda(i < valores.length ? valores[i] : null, i);
				if (valores.length > i && valores[i] != null && tipos[i] == null) {
					tipos[i] = fila[i].tipo();
				}
			}
			filas.add(fila);
		}

		// Fila de totales: la etiqueta en la primera columna y la suma de los montos en las columnas indicadas.
		void total(String etiqueta, int... columnasSuma) {
			if (filas.isEmpty()) {
				return;
			}
			Celda[] fila = new Celda[titulos.length];
			for (int i = 0; i < titulos.length; i++) {
				fila[i] = new Celda("", tipos[i] == null ? Tipo.TEXTO : tipos[i], Tono.NINGUNO);
			}
			fila[0] = new Celda(limpiar(etiqueta), Tipo.TEXTO, Tono.NINGUNO);
			for (int col : columnasSuma) {
				if (sumas[col] != null) {
					fila[col] = new Celda(pesos(sumas[col]), Tipo.PESOS, Tono.NINGUNO);
				}
			}
			total = fila;
		}

		private Celda celda(Object valor, int col) {
			return switch (valor) {
				case null -> new Celda("", null, Tono.NINGUNO);
				case BigDecimal b -> {
					sumas[col] = sumas[col] == null ? b : sumas[col].add(b);
					yield new Celda(pesos(b), Tipo.PESOS, Tono.NINGUNO);
				}
				case Pct p -> new Celda(p.valor() == null ? "" : String.format(AR, "%.1f%%", p.valor()), Tipo.PCT, Tono.NINGUNO);
				case Number n -> new Celda(String.valueOf(n), Tipo.ENTERO, Tono.NINGUNO);
				case LocalDate d -> new Celda(d.format(FECHA), Tipo.FECHA, Tono.NINGUNO);
				case Enum<?> e -> {
					Tono tono = tono(e);
					yield new Celda(limpiar(etiqueta(e)), tono == Tono.NINGUNO ? Tipo.TEXTO : Tipo.ESTADO, tono);
				}
				default -> new Celda(limpiar(valor.toString()), Tipo.TEXTO, Tono.NINGUNO);
			};
		}

		private Tipo tipoDe(int col, Celda c) {
			return c.tipo() != null ? c.tipo() : tipos[col] != null ? tipos[col] : Tipo.TEXTO;
		}

		private static boolean numerico(Tipo t) {
			return t == Tipo.PESOS || t == Tipo.PCT || t == Tipo.ENTERO || t == Tipo.FECHA;
		}

		// El tamaño de letra baja solo lo necesario para que las columnas de números no se corten.
		PdfPTable render(float disponible) {
			int n = titulos.length;
			float tamanio = TAMANIO_MAX;
			float[] minimo = null;
			float[] preferido = null;
			for (; tamanio >= TAMANIO_MIN; tamanio -= 0.5f) {
				minimo = new float[n];
				preferido = new float[n];
				medir(tamanio, minimo, preferido);
				float suma = 0;
				for (float m : minimo) {
					suma += m;
				}
				if (suma <= disponible) {
					break;
				}
			}
			if (tamanio < TAMANIO_MIN) {
				tamanio = TAMANIO_MIN;
			}
			float[] anchos = repartir(minimo, preferido, disponible);

			PdfPTable tabla = new PdfPTable(n);
			tabla.setTotalWidth(anchos);
			tabla.setLockedWidth(true);
			tabla.setHorizontalAlignment(Element.ALIGN_LEFT);
			tabla.setHeaderRows(1);
			tabla.setSplitLate(true);
			Font enc = new Font(NEGRITA, tamanio, Font.NORMAL, Color.WHITE);
			for (String t : titulos) {
				PdfPCell c = new PdfPCell(frase(limpiar(t), enc, tamanio));
				c.setBackgroundColor(PRIMARIO);
				c.setBorderColor(PRIMARIO_OSCURO);
				c.setBorderWidth(0.5f);
				c.setHorizontalAlignment(Element.ALIGN_CENTER);
				c.setVerticalAlignment(Element.ALIGN_MIDDLE);
				c.setPadding(PAD);
				tabla.addCell(c);
			}
			int i = 0;
			for (Celda[] fila : filas) {
				Color banda = i++ % 2 == 1 ? FONDO : Color.WHITE;
				for (int col = 0; col < n; col++) {
					tabla.addCell(celdaDatos(fila[col], col, tamanio, banda, false));
				}
			}
			if (total != null) {
				for (int col = 0; col < n; col++) {
					tabla.addCell(celdaDatos(total[col], col, tamanio, FONDO_TOTAL, true));
				}
			}
			return tabla;
		}

		private PdfPCell celdaDatos(Celda c, int col, float tamanio, Color fondo, boolean esTotal) {
			Tipo tipo = tipoDe(col, c);
			boolean estado = c.tono() != Tono.NINGUNO;
			Font f = new Font(esTotal || estado ? NEGRITA : REGULAR, tamanio, Font.NORMAL, estado ? texto(c.tono()) : TEXTO);
			PdfPCell cell = new PdfPCell(frase(c.texto(), f, tamanio));
			cell.setBackgroundColor(estado ? fondo(c.tono()) : fondo);
			cell.setBorderColor(BORDE);
			cell.setBorderWidth(0.5f);
			cell.setPadding(PAD);
			cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
			cell.setHorizontalAlignment(switch (tipo) {
				case PESOS, PCT, ENTERO -> Element.ALIGN_RIGHT;
				case FECHA, ESTADO -> Element.ALIGN_CENTER;
				default -> Element.ALIGN_LEFT;
			});
			if (esTotal) {
				cell.setBorderColorTop(PRIMARIO);
				cell.setBorderWidthTop(1.2f);
			}
			return cell;
		}

		private static Phrase frase(String texto, Font f, float tamanio) {
			Phrase p = new Phrase(texto, f);
			p.setLeading(tamanio * 1.25f);
			return p;
		}

		// Ancho mínimo (no cortar números ni la palabra más larga, con tope) y ancho preferido (el texto en una línea).
		private void medir(float tamanio, float[] minimo, float[] preferido) {
			for (int col = 0; col < titulos.length; col++) {
				String enc = limpiar(titulos[col]);
				float palabraEnc = 0;
				for (String p : enc.split(" ")) {
					palabraEnc = Math.max(palabraEnc, NEGRITA.getWidthPoint(p, tamanio));
				}
				float completoEnc = NEGRITA.getWidthPoint(enc, tamanio);
				float min = palabraEnc;
				float pref = Math.min(completoEnc, Math.max(palabraEnc, completoEnc / 2));
				boolean numerica = false;
				float palabra = 0;
				float completo = 0;
				List<Celda[]> todas = new ArrayList<>(filas);
				if (total != null) {
					todas.add(total);
				}
				for (Celda[] fila : todas) {
					Celda c = fila[col];
					BaseFont base = c.tono() != Tono.NINGUNO || fila == total ? NEGRITA : REGULAR;
					numerica |= numerico(tipoDe(col, c)) && !c.texto().isEmpty();
					for (String linea : c.texto().split("\n")) {
						completo = Math.max(completo, base.getWidthPoint(linea, tamanio));
						for (String p : linea.split(" ")) {
							palabra = Math.max(palabra, base.getWidthPoint(p, tamanio));
						}
					}
				}
				if (numerica) {
					min = Math.max(min, completo);
					pref = Math.max(pref, completo);
				} else {
					min = Math.max(min, Math.min(palabra, ANCHO_PALABRA_MAX));
					pref = Math.max(pref, Math.min(completo, ANCHO_TEXTO_MAX));
					// Ancho cómodo para que un texto no quede en una columna angosta si hay lugar.
					min = Math.max(min, Math.min(pref, ANCHO_TEXTO_COMODO));
				}
				minimo[col] = min + 2 * PAD + 1;
				preferido[col] = Math.max(pref, min) + 2 * PAD + 1;
			}
		}

		// Reparte el ancho disponible: parte del mínimo, completa hasta lo preferido y el resto lo
		// reparte entre las columnas de texto para que la tabla ocupe todo el ancho de la página.
		private float[] repartir(float[] minimo, float[] preferido, float disponible) {
			int n = minimo.length;
			float[] ancho = minimo.clone();
			float sumaMin = 0;
			float sumaExtra = 0;
			for (int i = 0; i < n; i++) {
				sumaMin += minimo[i];
				sumaExtra += preferido[i] - minimo[i];
			}
			if (sumaMin > disponible) {
				for (int i = 0; i < n; i++) {
					ancho[i] = minimo[i] * disponible / sumaMin;
				}
				return ancho;
			}
			float libre = disponible - sumaMin;
			if (sumaExtra > 0) {
				float parte = Math.min(1, libre / sumaExtra);
				for (int i = 0; i < n; i++) {
					ancho[i] += (preferido[i] - minimo[i]) * parte;
				}
				libre -= sumaExtra * parte;
			}
			if (libre > 0.01f) {
				float sumaTexto = 0;
				for (int i = 0; i < n; i++) {
					if (!columnaNumerica(i)) {
						sumaTexto += ancho[i];
					}
				}
				for (int i = 0; i < n; i++) {
					if (sumaTexto > 0) {
						if (!columnaNumerica(i)) {
							ancho[i] += libre * ancho[i] / sumaTexto;
						}
					} else {
						ancho[i] += libre / n;
					}
				}
			}
			return ancho;
		}

		private boolean columnaNumerica(int col) {
			return tipos[col] != null && numerico(tipos[col]);
		}
	}

	// Deja solo caracteres que la fuente puede dibujar: reemplaza los demás por una letra equivalente o "?".
	static String limpiar(String texto) {
		if (texto == null) {
			return "";
		}
		StringBuilder sb = new StringBuilder(texto.length());
		texto.codePoints().forEach(cp -> {
			if (cp == '\n') {
				sb.append('\n');
			} else if (cp == '\t') {
				sb.append(' ');
			} else if (cp < 0x20 || cp == 0x7f) {
				return;
			} else if (cp == 0x2212) {
				sb.append('-');
			} else if (cp <= 0xFFFF && REGULAR.charExists(cp)) {
				sb.appendCodePoint(cp);
			} else {
				String base = Normalizer.normalize(new String(Character.toChars(cp)), Normalizer.Form.NFD);
				char primero = base.charAt(0);
				sb.append(base.length() > 1 && REGULAR.charExists(primero) ? primero : '?');
			}
		});
		return sb.toString();
	}
}
