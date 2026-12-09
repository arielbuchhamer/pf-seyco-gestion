package com.seyco.gestion.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import com.seyco.gestion.entity.EstadoPresupuesto;
import com.seyco.gestion.entity.TipoCliente;
import com.seyco.gestion.entity.TipoItemPresupuesto;
import com.seyco.gestion.entity.TipoObra;

// Importación de proyectos desde el Excel de presupuesto de Seyco y consulta del presupuesto.
public final class ImportacionDtos {

	private ImportacionDtos() {
	}

	// Renglón del árbol del presupuesto (capítulo › grupo › armado › ítem). Lo usan tanto la
	// previsualización (tareaId = null, todavía no hay tareas) como el presupuesto ya guardado.
	// id: el del renglón guardado (null en la previsualización); los gastos reales lo referencian.
	public record NodoPresupuesto(TipoItemPresupuesto tipo, String numero, String codigo, String descripcion,
			BigDecimal cantidad, String unidad, BigDecimal manoObra, BigDecimal equipos, BigDecimal materiales,
			BigDecimal terceros, BigDecimal unitario, BigDecimal total, Long tareaId, List<NodoPresupuesto> hijos,
			Long id) {
	}

	public record TotalesRubro(BigDecimal manoObra, BigDecimal equipos, BigDecimal materiales, BigDecimal terceros,
			BigDecimal total) {
	}

	public enum NivelVerificacion {
		OK, ADVERTENCIA, ERROR
	}

	// Un chequeo de la "Verificación automática". Con algún ERROR no se puede crear el proyecto.
	public record Verificacion(NivelVerificacion nivel, String titulo, String detalle) {
	}

	// Datos del encabezado del Excel, precargados en el formulario "Datos del proyecto".
	// cacBase: mes base del índice CAC ("Base: 11/2025" en las Notas Comerciales), o null.
	public record EncabezadoPresupuesto(String obra, String cliente, String atencion, String refCliente,
			LocalDate fecha, Integer plazoDias, LocalDate cacBase) {

		public EncabezadoPresupuesto(String obra, String cliente, String atencion, String refCliente,
				LocalDate fecha, Integer plazoDias) {
			this(obra, cliente, atencion, refCliente, fecha, plazoDias, null);
		}
	}

	// POST /api/proyectos/importacion/previsualizar
	public record PrevisualizacionImportacion(String archivoNombre, EncabezadoPresupuesto encabezado,
			int cantidadTareas, int cantidadSubtareas, int cantidadItems, int filasOmitidas,
			TotalesRubro totales, List<Verificacion> verificaciones, boolean puedeImportar,
			List<NodoPresupuesto> items) {
	}

	// POST /api/proyectos/importacion (parte "datos" del multipart, junto con el "archivo").
	// Los valores del formulario "Datos del proyecto": precargados desde el Excel y editables.
	// Sin fechas: las del proyecto salen de las fechas plan de sus tareas (ProyectoService.recalcularFechas).
	public record DatosImportacion(String nombre, String cliente, String refCliente, String atencion,
			String descripcion, TipoCliente tipoCliente, TipoObra tipoObra) {
	}

	// GET /api/proyectos/{id}/presupuesto
	public record PresupuestoDetalle(Long id, LocalDate fecha, Integer plazoDias, LocalDate cacBase,
			EstadoPresupuesto estado,
			TotalesRubro totales, List<NodoPresupuesto> items) {
	}
}
