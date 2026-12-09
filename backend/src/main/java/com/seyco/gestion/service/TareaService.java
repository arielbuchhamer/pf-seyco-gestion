package com.seyco.gestion.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.seyco.gestion.entity.CambioPlanTarea;
import com.seyco.gestion.entity.EstadoTarea;
import com.seyco.gestion.entity.HistorialEstadoTarea;
import com.seyco.gestion.entity.ItemPresupuesto;
import com.seyco.gestion.entity.Proyecto;
import com.seyco.gestion.entity.Tarea;
import com.seyco.gestion.entity.Usuario;
import com.seyco.gestion.repository.CambioPlanTareaRepository;
import com.seyco.gestion.repository.HistorialEstadoTareaRepository;
import com.seyco.gestion.repository.ItemPresupuestoRepository;
import com.seyco.gestion.repository.ProyectoRepository;
import com.seyco.gestion.repository.TareaRepository;
import com.seyco.gestion.repository.UsuarioRepository;

@Service
public class TareaService extends BaseService<Tarea, Long> {

	private final TareaRepository tareaRepository;
	private final ProyectoRepository proyectoRepository;
	private final UsuarioRepository usuarioRepository;
	private final HistorialEstadoTareaRepository historialEstadoTareaRepository;
	private final ProyectoService proyectoService;
	private final PermisoService permisoService;
	private final ItemPresupuestoRepository itemPresupuestoRepository;
	private final CambioPlanTareaRepository cambioPlanTareaRepository;

	public TareaService(TareaRepository tareaRepository, ProyectoRepository proyectoRepository,
			UsuarioRepository usuarioRepository, HistorialEstadoTareaRepository historialEstadoTareaRepository,
			ProyectoService proyectoService, PermisoService permisoService,
			ItemPresupuestoRepository itemPresupuestoRepository, CambioPlanTareaRepository cambioPlanTareaRepository) {
		super("La tarea no existe.");
		this.tareaRepository = tareaRepository;
		this.proyectoRepository = proyectoRepository;
		this.usuarioRepository = usuarioRepository;
		this.historialEstadoTareaRepository = historialEstadoTareaRepository;
		this.proyectoService = proyectoService;
		this.permisoService = permisoService;
		this.itemPresupuestoRepository = itemPresupuestoRepository;
		this.cambioPlanTareaRepository = cambioPlanTareaRepository;
	}

	@Override
	protected JpaRepository<Tarea, Long> getRepository() {
		return tareaRepository;
	}

	public List<Tarea> listar(Long proyectoId) {
		return proyectoId == null ? listar() : tareaRepository.findByProyectoId(proyectoId);
	}

	// Historia #7: "la tarea asignada aparece en la lista de tareas del miembro correspondiente".
	public List<Tarea> listarAsignadas(String emailResponsable) {
		return tareaRepository.findByResponsableEmail(emailResponsable);
	}

	// El body sólo trae los ids de proyecto/responsable (no hay DTO): acá se resuelven
	// contra la base para no persistir una referencia a una entidad no gestionada por JPA.
	// padreId: si viene, la tarea es una subtarea de esa (sólo dos niveles, como las del Excel).
	// El número ("2.5", o "4" si es principal) y el orden se calculan: va al final de sus hermanas.
	@Transactional
	public Tarea crear(Tarea nueva, String emailCreador, Long padreId) {
		if (nueva.getProyecto() == null || nueva.getProyecto().getId() == null) {
			throw ServiceException.datosInvalidos("La tarea debe pertenecer a un proyecto.");
		}
		Proyecto proyecto = proyectoRepository.findById(nueva.getProyecto().getId())
				.orElseThrow(() -> ServiceException.noEncontrado("El proyecto no existe."));
		nueva.setProyecto(proyecto);
		validarTextos(nueva.getNombre(), nueva.getDescripcion());
		validarFechasPlan(nueva.getNombre(), nueva.getFechaInicio(), nueva.getFechaFin());
		validarPlanDesdeHoy(nueva.getNombre(), null, null, nueva.getFechaInicio(), nueva.getFechaFin());
		if (proyecto.getLineaBaseFecha() != null && (nueva.getFechaInicio() == null || nueva.getFechaFin() == null)) {
			throw ServiceException.datosInvalidos("Con la línea base fijada, la tarea nueva necesita inicio y fin plan.");
		}

		Tarea padre = null;
		if (padreId != null) {
			padre = tareaRepository.findById(padreId)
					.filter(t -> t.getProyecto().getId().equals(proyecto.getId()))
					.orElseThrow(() -> ServiceException.noEncontrado("La tarea principal no existe en este proyecto."));
			if (padre.getPadre() != null) {
				throw ServiceException.datosInvalidos("Una subtarea no puede tener subtareas.");
			}
		}
		List<Tarea> hermanas = padre == null
				? tareaRepository.findByProyectoId(proyecto.getId()).stream().filter(t -> t.getPadre() == null).toList()
				: tareaRepository.findByPadre_Id(padre.getId());
		nueva.setPadre(padre);
		nueva.setOrden(hermanas.stream().map(Tarea::getOrden).filter(Objects::nonNull).max(Integer::compare).orElse(-1) + 1);
		nueva.setNumero(siguienteNumero(padre, hermanas));

		if (nueva.getResponsable() != null && nueva.getResponsable().getId() != null) {
			Usuario responsable = usuarioRepository.findByIdAndFechaBajaIsNull(nueva.getResponsable().getId())
					.orElseThrow(() -> ServiceException.noEncontrado("El usuario no existe."));
			nueva.setResponsable(responsable);
		} else {
			nueva.setResponsable(null);
		}

		if (nueva.getEstado() == null) {
			nueva.setEstado(EstadoTarea.PENDIENTE);
		}

		Usuario creador = usuarioPorEmail(emailCreador);
		Tarea creada = tareaRepository.save(nueva);
		registrarHistorial(creada, null, creada.getEstado(), creador);
		// La tarea principal pasa a mostrar el consolidado de sus subtareas.
		if (padre != null) {
			consolidarFechas(padre, creador);
		}
		proyectoService.recalcularFechas(proyecto.getId());
		// CUU_7: apenas el proyecto tiene una tarea, deja de estar PLANIFICADO.
		proyectoService.recalcularEstado(proyecto.getId());
		return creada;
	}

	// Siguiente número entre hermanas: el último número entero + 1 ("4", o "2.5" con el prefijo del padre).
	private static String siguienteNumero(Tarea padre, List<Tarea> hermanas) {
		int ultimo = hermanas.stream()
				.map(Tarea::getNumero)
				.filter(Objects::nonNull)
				.map(n -> n.substring(n.lastIndexOf('.') + 1))
				.filter(n -> n.matches("\\d+"))
				.mapToInt(Integer::parseInt)
				.max()
				.orElse(0);
		String propio = String.valueOf(Math.max(ultimo, hermanas.size()) + 1);
		return padre == null ? propio : (padre.getNumero() == null ? "" : padre.getNumero() + ".") + propio;
	}

	// Alta de las tareas y subtareas que salen de la importación del Excel (ImportacionService):
	// el proyecto, el padre y las fechas ya vienen resueltos. Registra el historial igual que
	// crear(); el estado del proyecto lo recalcula la importación una sola vez al final.
	public Tarea crearImportada(Tarea nueva, Usuario creador) {
		nueva.setEstado(EstadoTarea.PENDIENTE);
		Tarea creada = tareaRepository.save(nueva);
		registrarHistorial(creada, null, creada.getEstado(), creador);
		return creada;
	}

	// Edición general (nombre, descripción, fechas, prioridad, responsable). El estado se
	// cambia aparte con cambiarEstado(), porque ese cambio es el que genera historial.
	// Transaccional y con el cambio de plan registrado al final, después de todas las validaciones:
	// si algo falla no queda en el historial un cambio que no se guardó.
	@Transactional
	public Tarea actualizar(Long id, Tarea cambios, String emailUsuario) {
		Tarea existente = buscarPorId(id);

		validarTextos(cambios.getNombre(), cambios.getDescripcion());

		boolean cambiaPlan = !Objects.equals(existente.getFechaInicio(), cambios.getFechaInicio())
				|| !Objects.equals(existente.getFechaFin(), cambios.getFechaFin());
		boolean conLineaBase = existente.getProyecto().getLineaBaseFecha() != null;
		if (cambiaPlan) {
			// Igual que en guardarFechas: el plan de una tarea con subtareas es el consolidado de ellas.
			if (!tareaRepository.findByPadre_Id(existente.getId()).isEmpty()) {
				throw ServiceException.datosInvalidos("Las fechas de «" + existente.getNombre()
						+ "» salen de sus subtareas: cargalas en cada subtarea.");
			}
			validarFechasPlan(existente.getNombre(), cambios.getFechaInicio(), cambios.getFechaFin());
			validarPlanDesdeHoy(existente.getNombre(), existente.getFechaInicio(), existente.getFechaFin(),
					cambios.getFechaInicio(), cambios.getFechaFin());
			if (conLineaBase) {
				validarCambioDePlan(existente, existente, cambios.getFechaInicio(), cambios.getFechaFin());
			}
		}

		Usuario responsable = null;
		if (cambios.getResponsable() != null && cambios.getResponsable().getId() != null) {
			responsable = usuarioRepository.findByIdAndFechaBajaIsNull(cambios.getResponsable().getId())
					.orElseThrow(() -> ServiceException.noEncontrado("El usuario no existe."));
		}
		if (cambiaPlan && conLineaBase) {
			registrarCambioPlan(existente, cambios.getFechaInicio(), cambios.getFechaFin(), emailUsuario);
		}

		existente.setNombre(cambios.getNombre().trim());
		existente.setDescripcion(cambios.getDescripcion() == null || cambios.getDescripcion().isBlank() ? null
				: cambios.getDescripcion().trim());
		existente.setFechaInicio(cambios.getFechaInicio());
		existente.setFechaFin(cambios.getFechaFin());
		existente.setPrioridad(cambios.getPrioridad());
		existente.setResponsable(responsable);

		Tarea guardada = tareaRepository.save(existente);
		if (guardada.getPadre() != null) {
			consolidarFechas(guardada.getPadre(), usuarioPorEmail(emailUsuario));
		}
		proyectoService.recalcularFechas(guardada.getProyecto().getId());
		return guardada;
	}

	// Único punto donde cambia el estado de una tarea: además de persistirlo, deja
	// registrado el cambio en HistorialEstadoTarea sin que el usuario haga nada extra
	// (Historia #8: "el historial de cambios de estado se guarda y puede ser consultado").
	// Quien puede editar el módulo `tareas` cambia cualquier tarea; el resto, sólo las que tiene
	// asignadas. No alcanza con @PreAuthorize en el controller: depende de la tarea, no sólo de los permisos.
	public Tarea cambiarEstado(Long id, EstadoTarea nuevoEstado, String emailUsuario) {
		Tarea tarea = buscarPorId(id);
		Usuario usuario = usuarioRepository.findByEmailIgnoreCaseAndFechaBajaIsNull(emailUsuario)
				.orElseThrow(ServiceException::credencialesInvalidas);

		boolean esResponsable = tarea.getResponsable() != null
				&& tarea.getResponsable().getId().equals(usuario.getId());
		if (!esResponsable && !permisoService.tienePermiso(usuario.getId(), "tareas", PermisoService.EDITAR)) {
			throw ServiceException.prohibido("Sólo podés cambiar el estado de las tareas que tenés asignadas.");
		}

		EstadoTarea anterior = tarea.getEstado();
		tarea.setEstado(nuevoEstado);
		Tarea guardada = tareaRepository.save(tarea);

		registrarHistorial(guardada, anterior, nuevoEstado, usuario);
		// CUU_8: recalcula si el proyecto pasa a FINALIZADO (todas sus tareas completadas)
		// o vuelve a EN_CURSO (si se reabre una tarea de un proyecto ya finalizado).
		proyectoService.recalcularEstado(guardada.getProyecto().getId());
		return guardada;
	}

	// Carga de fechas de la solapa Tareas: se guardan todas las filas editadas juntas ("Guardar
	// cambios"). Cada elemento trae el id, las cuatro fechas (plan y reales) y el % de avance. Antes
	// de fijar la línea base sólo se edita el plan. Después se carga el avance (reales y %), y el
	// plan sólo se cambia en tareas que no empezaron, dejando registro (CambioPlanTarea). Las
	// fechas se cargan en las tareas sin subtareas; las de una tarea con subtareas se recalculan.
	@Transactional
	public List<Tarea> guardarFechas(Long proyectoId, List<Tarea> cambios, String emailUsuario) {
		Proyecto proyecto = proyectoService.buscarPorId(proyectoId);
		boolean lineaBaseFijada = proyecto.getLineaBaseFecha() != null;
		List<Tarea> tareas = tareaRepository.findByProyectoId(proyectoId);
		Map<Long, Tarea> porId = tareas.stream().collect(Collectors.toMap(Tarea::getId, Function.identity()));
		Set<Long> conSubtareas = tareas.stream().map(Tarea::getPadreId).filter(Objects::nonNull)
				.collect(Collectors.toSet());
		Set<Tarea> padresTocados = new HashSet<>();
		Usuario usuario = usuarioPorEmail(emailUsuario);

		for (Tarea cambio : cambios) {
			Tarea tarea = cambio.getId() == null ? null : porId.get(cambio.getId());
			if (tarea == null) {
				throw ServiceException.datosInvalidos("La tarea no pertenece al proyecto.");
			}
			if (conSubtareas.contains(tarea.getId())) {
				throw ServiceException.datosInvalidos("Las fechas de «" + tarea.getNombre()
						+ "» salen de sus subtareas: cargalas en cada subtarea.");
			}

			if (lineaBaseFijada) {
				if (!Objects.equals(tarea.getFechaInicio(), cambio.getFechaInicio())
						|| !Objects.equals(tarea.getFechaFin(), cambio.getFechaFin())) {
					validarFechasPlan(tarea.getNombre(), cambio.getFechaInicio(), cambio.getFechaFin());
					validarCambioDePlan(tarea, cambio, cambio.getFechaInicio(), cambio.getFechaFin());
					validarPlanDesdeHoy(tarea.getNombre(), tarea.getFechaInicio(), tarea.getFechaFin(),
							cambio.getFechaInicio(), cambio.getFechaFin());
					registrarCambioPlan(tarea, cambio.getFechaInicio(), cambio.getFechaFin(), emailUsuario);
					tarea.setFechaInicio(cambio.getFechaInicio());
					tarea.setFechaFin(cambio.getFechaFin());
				}
				validarFechasReales(tarea.getNombre(), cambio.getFechaInicioReal(), cambio.getFechaFinReal());
				validarAvance(tarea.getNombre(), cambio.getFechaInicioReal(), cambio.getFechaFinReal(), cambio.getAvance());
				tarea.setFechaInicioReal(cambio.getFechaInicioReal());
				tarea.setFechaFinReal(cambio.getFechaFinReal());
				tarea.setAvance(cambio.getAvance());
				actualizarEstado(tarea, estadoSegunAvance(tarea), usuario);
			} else {
				// Sin línea base no se carga avance (si hubiera datos de antes, vienen igual).
				if (!Objects.equals(tarea.getFechaInicioReal(), cambio.getFechaInicioReal())
						|| !Objects.equals(tarea.getFechaFinReal(), cambio.getFechaFinReal())
						|| !Objects.equals(tarea.getAvance(), cambio.getAvance())) {
					throw ServiceException.datosInvalidos("Las fechas reales y el avance se cargan con la línea base fijada.");
				}
				validarFechasPlan(tarea.getNombre(), cambio.getFechaInicio(), cambio.getFechaFin());
				validarPlanDesdeHoy(tarea.getNombre(), tarea.getFechaInicio(), tarea.getFechaFin(),
						cambio.getFechaInicio(), cambio.getFechaFin());
				tarea.setFechaInicio(cambio.getFechaInicio());
				tarea.setFechaFin(cambio.getFechaFin());
			}
			if (tarea.getPadre() != null) {
				padresTocados.add(tarea.getPadre());
			}
		}

		tareaRepository.saveAll(porId.values());
		padresTocados.forEach(padre -> consolidarFechas(padre, usuario));
		proyectoService.recalcularFechas(proyectoId);
		// Con el 100 % en todas las tareas el proyecto pasa a FINALIZADO (y vuelve a EN_CURSO si se baja).
		proyectoService.recalcularEstado(proyectoId);
		return tareaRepository.findByProyectoId(proyectoId);
	}

	// Con la línea base fijada sólo se mueve el plan de lo que falta hacer: una tarea que ya empezó
	// (tiene inicio o fin real, o % de avance, guardados o en este mismo cambio) conserva su plan,
	// y su desvío se sigue midiendo contra él. El plan tampoco puede quedar vacío.
	private static void validarCambioDePlan(Tarea guardada, Tarea cambio, LocalDate inicio, LocalDate fin) {
		if (LineaBaseService.empezada(guardada) || LineaBaseService.empezada(cambio)) {
			throw ServiceException.conflicto("«" + guardada.getNombre()
					+ "» ya empezó: su plan no se cambia, sólo el de las tareas que todavía no empezaron.");
		}
		if (inicio == null || fin == null) {
			throw ServiceException.datosInvalidos("«" + guardada.getNombre()
					+ "»: con la línea base fijada el inicio y fin plan no pueden quedar vacíos.");
		}
	}

	private void registrarCambioPlan(Tarea tarea, LocalDate inicio, LocalDate fin, String emailUsuario) {
		CambioPlanTarea registro = new CambioPlanTarea();
		registro.setProyecto(tarea.getProyecto());
		registro.setTareaId(tarea.getId());
		registro.setNumero(tarea.getNumero());
		registro.setNombre(tarea.getNombre());
		registro.setInicioAntes(tarea.getFechaInicio());
		registro.setFinAntes(tarea.getFechaFin());
		registro.setInicioNuevo(inicio);
		registro.setFinNuevo(fin);
		registro.setFechaHora(LocalDateTime.now());
		registro.setUsuario(emailUsuario == null ? null
				: usuarioRepository.findByEmailIgnoreCaseAndFechaBajaIsNull(emailUsuario).orElse(null));
		cambioPlanTareaRepository.save(registro);
	}

	// Sin límite por las fechas del proyecto: son ellas las que salen de las tareas.
	private static void validarFechasPlan(String tarea, LocalDate inicio, LocalDate fin) {
		if (inicio != null && fin != null && fin.isBefore(inicio)) {
			throw ServiceException.datosInvalidos("«" + tarea + "»: el fin plan no puede ser anterior al inicio.");
		}
	}

	// El fin real puede ser futuro (es la estimación mientras la tarea sigue abierta); el inicio
	// real no: si no empezó, todavía no tiene inicio real.
	private void validarFechasReales(String tarea, LocalDate inicio, LocalDate fin) {
		if (inicio != null && inicio.isAfter(LocalDate.now())) {
			throw ServiceException.datosInvalidos("«" + tarea + "»: el inicio real no puede ser una fecha futura.");
		}
		if (inicio != null && fin != null && fin.isBefore(inicio)) {
			throw ServiceException.datosInvalidos("«" + tarea + "»: el fin estimado/real no puede ser anterior al inicio real.");
		}
	}

	// El avance tiene que cerrar con las fechas reales: para tener % hay que haber empezado, y una
	// tarea terminada (100 %) tiene fin real, que no puede ser futuro.
	private static void validarAvance(String tarea, LocalDate inicioReal, LocalDate finReal, Integer avance) {
		if (avance != null && (avance < 0 || avance > 100)) {
			throw ServiceException.datosInvalidos("«" + tarea + "»: el avance va de 0 a 100 %.");
		}
		if (finReal != null && inicioReal == null) {
			throw ServiceException.datosInvalidos("«" + tarea + "»: cargá el inicio real antes del fin estimado/real.");
		}
		if (avance != null && avance > 0 && inicioReal == null) {
			throw ServiceException.datosInvalidos("«" + tarea + "»: cargá el inicio real antes del % de avance.");
		}
		if (avance != null && avance == 100) {
			if (finReal == null) {
				throw ServiceException.datosInvalidos("«" + tarea + "»: con el 100 % de avance cargá el fin real.");
			}
			if (finReal.isAfter(LocalDate.now())) {
				throw ServiceException.datosInvalidos("«" + tarea
						+ "»: está al 100 %, así que el fin real no puede ser una fecha futura.");
			}
		}
	}

	// Lo que se planifica es de hoy en adelante. Sólo se controla la fecha que cambia: una tarea
	// planificada antes conserva su fecha aunque ya haya pasado.
	private static void validarPlanDesdeHoy(String tarea, LocalDate inicioAntes, LocalDate finAntes, LocalDate inicio,
			LocalDate fin) {
		if (!Objects.equals(inicioAntes, inicio)) {
			Validaciones.noPasada(inicio, "«" + tarea + "»: el inicio plan");
		}
		if (!Objects.equals(finAntes, fin)) {
			Validaciones.noPasada(fin, "«" + tarea + "»: el fin plan");
		}
	}

	private static void validarTextos(String nombre, String descripcion) {
		if (nombre == null || nombre.isBlank()) {
			throw ServiceException.datosInvalidos("El nombre es obligatorio.");
		}
		Validaciones.largoMaximo(nombre, 150, "El nombre");
		Validaciones.largoMaximo(descripcion, 1000, "La descripción");
	}

	// El estado de una tarea sale de su avance: 100 % completada; con inicio real o algo de avance,
	// en progreso; si no, pendiente. Así no puede haber una tarea al 100 % "pendiente".
	static EstadoTarea estadoSegunAvance(Tarea tarea) {
		Integer avance = tarea.getAvance();
		if (avance != null && avance >= 100) {
			return EstadoTarea.COMPLETADA;
		}
		if ((avance != null && avance > 0) || tarea.getFechaInicioReal() != null) {
			return EstadoTarea.EN_PROGRESO;
		}
		return EstadoTarea.PENDIENTE;
	}

	// Cambia el estado sólo si es distinto, y deja el cambio en el historial.
	private void actualizarEstado(Tarea tarea, EstadoTarea nuevo, Usuario usuario) {
		EstadoTarea anterior = tarea.getEstado();
		if (anterior != nuevo) {
			tarea.setEstado(nuevo);
			registrarHistorial(tarea, anterior, nuevo, usuario);
		}
	}

	private Usuario usuarioPorEmail(String email) {
		return email == null ? null : usuarioRepository.findByEmailIgnoreCaseAndFechaBajaIsNull(email).orElse(null);
	}

	// Fechas de una tarea con subtareas = consolidado de las subtareas: plan y inicio real de
	// punta a punta (la primera que empieza y la última que termina). El fin estimado/real es
	// el de la última en terminar, tomando el plan de las que todavía no tienen estimación; si
	// ninguna subtarea tiene fin estimado/real, la tarea tampoco.
	// El estado también se consolida: completada si lo están todas las subtareas, en progreso si
	// alguna empezó, pendiente si ninguna.
	private void consolidarFechas(Tarea padre, Usuario usuario) {
		List<Tarea> subtareas = tareaRepository.findByPadre_Id(padre.getId());
		padre.setFechaInicio(minimo(subtareas, Tarea::getFechaInicio));
		padre.setFechaFin(maximo(subtareas, Tarea::getFechaFin));
		padre.setFechaInicioReal(minimo(subtareas, Tarea::getFechaInicioReal));
		boolean hayFinReal = subtareas.stream().anyMatch(s -> s.getFechaFinReal() != null);
		padre.setFechaFinReal(hayFinReal
				? maximo(subtareas, s -> s.getFechaFinReal() != null ? s.getFechaFinReal() : s.getFechaFin())
				: null);
		boolean hayAvance = subtareas.stream().anyMatch(s -> s.getAvance() != null);
		padre.setAvance(hayAvance
				? (int) Math.round(subtareas.stream().mapToInt(s -> s.getAvance() == null ? 0 : s.getAvance()).average().orElse(0))
				: null);
		if (!subtareas.isEmpty()) {
			EstadoTarea estado = subtareas.stream().allMatch(s -> s.getEstado() == EstadoTarea.COMPLETADA)
					? EstadoTarea.COMPLETADA
					: subtareas.stream().anyMatch(s -> s.getEstado() != EstadoTarea.PENDIENTE) ? EstadoTarea.EN_PROGRESO
							: EstadoTarea.PENDIENTE;
			actualizarEstado(padre, estado, usuario);
		}
		tareaRepository.save(padre);
	}

	private static LocalDate minimo(List<Tarea> tareas, Function<Tarea, LocalDate> fecha) {
		return tareas.stream().map(fecha).filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(null);
	}

	private static LocalDate maximo(List<Tarea> tareas, Function<Tarea, LocalDate> fecha) {
		return tareas.stream().map(fecha).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
	}

	// El historial no cae en cascada solo: no hay @OneToMany desde Tarea hacia
	// HistorialEstadoTarea, y ddl-auto=update no agrega ON DELETE CASCADE a una FK ya
	// creada. Sin este borrado manual, eliminar cualquier tarea tira un 500 (toda tarea
	// tiene al menos un registro de historial desde que se crea).
	// Las subtareas se borran junto con la tarea, y los renglones del presupuesto que
	// apuntaban a ella quedan sin tarea (el presupuesto no se toca).
	@Override
	@Transactional
	public void eliminar(Long id) {
		Tarea tarea = buscarPorId(id);
		Long proyectoId = tarea.getProyecto().getId();
		Tarea padre = tarea.getPadre();

		// Con avance cargado la tarea ya forma parte del seguimiento (curva S, desvíos): no se borra.
		if (tarea.getProyecto().getLineaBaseFecha() != null && (LineaBaseService.empezada(tarea)
				|| tareaRepository.findByPadre_Id(tarea.getId()).stream().anyMatch(LineaBaseService::empezada))) {
			throw ServiceException.conflicto("«" + tarea.getNombre() + "» ya tiene avance cargado: no se puede eliminar. "
					+ "Si fue un error, borrá primero su avance en la Carga de fechas.");
		}

		borrarConSubtareas(tarea);
		// Si era una subtarea, las fechas de la tarea que la agrupa dejan de contarla.
		if (padre != null) {
			consolidarFechas(padre, null);
		}

		proyectoService.recalcularFechas(proyectoId);
		// Si era la última tarea pendiente/en progreso, el proyecto puede pasar a FINALIZADO.
		proyectoService.recalcularEstado(proyectoId);
	}

	private void borrarConSubtareas(Tarea tarea) {
		tareaRepository.findByPadre_Id(tarea.getId()).forEach(this::borrarConSubtareas);
		List<ItemPresupuesto> items = itemPresupuestoRepository.findByTareaId(tarea.getId());
		items.forEach(item -> item.setTarea(null));
		itemPresupuestoRepository.saveAll(items);
		historialEstadoTareaRepository.deleteAll(
				historialEstadoTareaRepository.findByTareaIdOrderByFechaHoraAsc(tarea.getId()));
		tareaRepository.delete(tarea);
	}

	private void registrarHistorial(Tarea tarea, EstadoTarea anterior, EstadoTarea nuevo, Usuario usuario) {
		HistorialEstadoTarea historial = new HistorialEstadoTarea();
		historial.setTarea(tarea);
		historial.setEstadoAnterior(anterior);
		historial.setEstadoNuevo(nuevo);
		historial.setFechaHora(LocalDateTime.now());
		historial.setUsuario(usuario);
		historialEstadoTareaRepository.save(historial);
	}
}
