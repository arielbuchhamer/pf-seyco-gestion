package com.seyco.gestion.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.seyco.gestion.entity.EstadoProyecto;
import com.seyco.gestion.entity.EstadoTarea;
import com.seyco.gestion.entity.ItemPresupuesto;
import com.seyco.gestion.entity.Proyecto;
import com.seyco.gestion.entity.Tarea;
import com.seyco.gestion.entity.Usuario;
import com.seyco.gestion.repository.ArchivoProyectoRepository;
import com.seyco.gestion.repository.CertificacionRepository;
import com.seyco.gestion.repository.CostoRealRepository;
import com.seyco.gestion.repository.HistorialEstadoTareaRepository;
import com.seyco.gestion.repository.ItemPresupuestoRepository;
import com.seyco.gestion.repository.CambioPlanTareaRepository;
import com.seyco.gestion.repository.PresupuestoRepository;
import com.seyco.gestion.repository.ProyectoRepository;
import com.seyco.gestion.repository.TareaRepository;

@Service
public class ProyectoService extends BaseService<Proyecto, Long> {

	private final ProyectoRepository proyectoRepository;
	private final TareaRepository tareaRepository;
	private final HistorialEstadoTareaRepository historialEstadoTareaRepository;
	private final PresupuestoRepository presupuestoRepository;
	private final ItemPresupuestoRepository itemPresupuestoRepository;
	private final ArchivoProyectoRepository archivoProyectoRepository;
	private final CostoRealRepository costoRealRepository;
	private final CertificacionRepository certificacionRepository;
	private final CambioPlanTareaRepository cambioPlanTareaRepository;

	public ProyectoService(ProyectoRepository proyectoRepository, TareaRepository tareaRepository,
			HistorialEstadoTareaRepository historialEstadoTareaRepository, PresupuestoRepository presupuestoRepository,
			ItemPresupuestoRepository itemPresupuestoRepository,
			ArchivoProyectoRepository archivoProyectoRepository, CostoRealRepository costoRealRepository,
			CertificacionRepository certificacionRepository, CambioPlanTareaRepository cambioPlanTareaRepository) {
		super("El proyecto no existe.");
		this.proyectoRepository = proyectoRepository;
		this.tareaRepository = tareaRepository;
		this.historialEstadoTareaRepository = historialEstadoTareaRepository;
		this.presupuestoRepository = presupuestoRepository;
		this.itemPresupuestoRepository = itemPresupuestoRepository;
		this.archivoProyectoRepository = archivoProyectoRepository;
		this.costoRealRepository = costoRealRepository;
		this.certificacionRepository = certificacionRepository;
		this.cambioPlanTareaRepository = cambioPlanTareaRepository;
	}

	// Borra el proyecto con todo lo que cuelga de él: presupuesto con sus renglones, Excel
	// original, costos reales, certificaciones, historial del plan y tareas con su historial. Sin cascadas en la base (ddl-auto=update), se
	// borra a mano de las hojas hacia arriba: renglones, subtareas y después tareas.
	@Override
	@Transactional
	public void eliminar(Long id) {
		Proyecto proyecto = buscarPorId(id);

		// Los gastos van antes que el presupuesto: pueden apuntar a sus renglones.
		costoRealRepository.deleteAll(costoRealRepository.findByProyectoIdOrderByFechaDescIdDesc(id));
		presupuestoRepository.findByProyectoId(id).ifPresent(presupuesto -> {
			List<ItemPresupuesto> items = itemPresupuestoRepository.findByPresupuestoIdOrderByOrdenAsc(presupuesto.getId());
			itemPresupuestoRepository.deleteAll(items.reversed());
			presupuestoRepository.delete(presupuesto);
		});
		archivoProyectoRepository.findByProyectoId(id).ifPresent(archivoProyectoRepository::delete);
		certificacionRepository.deleteAll(certificacionRepository.findByProyectoIdOrderByNumeroAsc(id));
		cambioPlanTareaRepository.deleteAll(cambioPlanTareaRepository.findByProyectoIdOrderByFechaHoraDescIdDesc(id));

		List<Tarea> tareas = new ArrayList<>(tareaRepository.findByProyectoId(id));
		tareas.sort(Comparator.comparing((Tarea t) -> t.getPadre() == null));
		for (Tarea tarea : tareas) {
			historialEstadoTareaRepository.deleteAll(
					historialEstadoTareaRepository.findByTareaIdOrderByFechaHoraAsc(tarea.getId()));
			tareaRepository.delete(tarea);
		}

		proyectoRepository.delete(proyecto);
	}

	@Override
	protected JpaRepository<Proyecto, Long> getRepository() {
		return proyectoRepository;
	}

	@Override
	public Proyecto crear(Proyecto nuevo) {
		if (proyectoRepository.findByNombre(nuevo.getNombre()).isPresent()) {
			throw ServiceException.conflicto("Ya existe un proyecto con ese nombre.");
		}
		if (nuevo.getEstado() == null) {
			nuevo.setEstado(EstadoProyecto.PLANIFICADO);
		}
		return super.crear(nuevo);
	}

	// Búsqueda por nombre/estado (CUU_27). Sin filtros, se comporta igual que listar().
	public List<Proyecto> listar(String nombre, EstadoProyecto estado) {
		boolean hayNombre = nombre != null && !nombre.isBlank();
		if (hayNombre && estado != null) {
			return proyectoRepository.findByNombreContainingIgnoreCaseAndEstado(nombre, estado);
		}
		if (hayNombre) {
			return proyectoRepository.findByNombreContainingIgnoreCase(nombre);
		}
		if (estado != null) {
			return proyectoRepository.findByEstado(estado);
		}
		return listar();
	}

	// Ciclo de vida automático del proyecto (según el diagrama de estados: la transición la
	// dispara CUU_8/CUU_7, no una acción manual de "cerrar proyecto"). Se llama desde
	// TareaService después de crear una tarea o cambiar su estado.
	// - Sin tareas: no se toca (queda como esté, típicamente PLANIFICADO).
	// - Con al menos una tarea, todas COMPLETADA (100 % de avance): FINALIZADO.
	// - Si no, con la línea base fijada: EN_CURSO (cubre también bajar el avance de una tarea de
	//   un proyecto FINALIZADO, que lo vuelve a EN_CURSO).
	// - Sin línea base: PLANIFICADO (todavía se están cargando las fechas plan).
	public void recalcularEstado(Long proyectoId) {
		List<Tarea> tareas = tareaRepository.findByProyectoId(proyectoId);
		if (tareas.isEmpty()) {
			return;
		}

		Proyecto proyecto = buscarPorId(proyectoId);
		boolean todasCompletadas = tareas.stream().allMatch(t -> t.getEstado() == EstadoTarea.COMPLETADA);
		EstadoProyecto nuevoEstado = todasCompletadas ? EstadoProyecto.FINALIZADO
				: proyecto.getLineaBaseFecha() != null ? EstadoProyecto.EN_CURSO
				: EstadoProyecto.PLANIFICADO;

		if (proyecto.getEstado() != nuevoEstado) {
			proyecto.setEstado(nuevoEstado);
			proyectoRepository.save(proyecto);
		}
	}

	// Fechas del proyecto = las del plan de sus tareas: el inicio más temprano y el fin más tardío
	// (no se cargan a mano ni se leen del Excel). Se recalculan cada vez que cambia el plan de
	// una tarea (también con la línea base fijada, al ajustar tareas que no empezaron).
	public void recalcularFechas(Long proyectoId) {
		Proyecto proyecto = buscarPorId(proyectoId);
		List<Tarea> tareas = tareaRepository.findByProyectoId(proyectoId);
		LocalDate inicio = tareas.stream().map(Tarea::getFechaInicio).filter(Objects::nonNull)
				.min(Comparator.naturalOrder()).orElse(null);
		LocalDate fin = tareas.stream().map(Tarea::getFechaFin).filter(Objects::nonNull)
				.max(Comparator.naturalOrder()).orElse(null);
		if (!Objects.equals(inicio, proyecto.getFechaInicio()) || !Objects.equals(fin, proyecto.getFechaFin())) {
			proyecto.setFechaInicio(inicio);
			proyecto.setFechaFin(fin);
			proyectoRepository.save(proyecto);
		}
	}

	public Proyecto actualizar(Long id, Proyecto cambios) {
		Proyecto existente = buscarPorId(id);

		validarDatos(cambios.getNombre(), cambios.getCliente(), cambios.getRefCliente(), cambios.getAtencion(),
				cambios.getDescripcion());
		String nombre = cambios.getNombre().trim();
		proyectoRepository.findByNombre(nombre)
				.filter(otro -> !otro.getId().equals(id))
				.ifPresent(otro -> {
					throw ServiceException.conflicto("Ya existe un proyecto con ese nombre.");
				});

		existente.setNombre(nombre);
		existente.setDescripcion(cambios.getDescripcion());
		existente.setCliente(cambios.getCliente());
		existente.setRefCliente(cambios.getRefCliente());
		existente.setAtencion(cambios.getAtencion());
		existente.setTipoCliente(cambios.getTipoCliente());
		existente.setTipoObra(cambios.getTipoObra());
		// Ni las fechas ni el estado se editan acá: las fechas salen de las tareas (recalcularFechas)
		// y el estado, del avance y la línea base (recalcularEstado).

		return proyectoRepository.save(existente);
	}

	// Mismos largos que las columnas de la tabla proyecto. También lo usa la importación.
	static void validarDatos(String nombre, String cliente, String refCliente, String atencion, String descripcion) {
		if (nombre == null || nombre.isBlank()) {
			throw ServiceException.datosInvalidos("El nombre es obligatorio.");
		}
		Validaciones.largoMaximo(nombre, 150, "El nombre");
		Validaciones.largoMaximo(cliente, 200, "El cliente");
		Validaciones.largoMaximo(refCliente, 200, "La referencia del cliente");
		Validaciones.largoMaximo(atencion, 200, "El campo «Atención»");
		Validaciones.largoMaximo(descripcion, 1000, "La descripción");
	}

	// Seguimiento: foto del estado actual de las tareas del proyecto (CUU_18/CUU_24).
	public Map<String, Object> progreso(Long proyectoId) {
		Proyecto proyecto = buscarPorId(proyectoId);
		// Sólo cuentan las tareas sin subtareas: el trabajo real está en las subtareas (grupos
		// del presupuesto importado), y la tarea que las agrupa no se completa por sí sola.
		List<Tarea> todas = tareaRepository.findByProyectoId(proyectoId);
		Set<Long> conSubtareas = todas.stream().map(Tarea::getPadreId).filter(Objects::nonNull)
				.collect(Collectors.toSet());
		List<Tarea> tareas = todas.stream().filter(t -> !conSubtareas.contains(t.getId())).toList();

		Map<EstadoTarea, Long> tareasPorEstado = tareas.stream()
				.collect(Collectors.groupingBy(Tarea::getEstado, Collectors.counting()));

		long total = tareas.size();
		long completadas = tareasPorEstado.getOrDefault(EstadoTarea.COMPLETADA, 0L);
		double porcentajeAvance = total == 0 ? 0 : (completadas * 100.0) / total;

		Map<String, Object> resultado = new LinkedHashMap<>();
		resultado.put("proyectoId", proyecto.getId());
		resultado.put("totalTareas", total);
		resultado.put("tareasPorEstado", tareasPorEstado);
		resultado.put("porcentajeAvance", porcentajeAvance);
		// Equipo del proyecto = responsables de sus tareas, sin repetir (avatares del listado,
		// como en el prototipo). No hay una entidad "miembros del proyecto" aparte.
		resultado.put("responsables", todas.stream()
				.map(Tarea::getResponsable)
				.filter(Objects::nonNull)
				.collect(Collectors.toMap(Usuario::getId, u -> u, (a, b) -> a, LinkedHashMap::new))
				.values());
		return resultado;
	}

}
