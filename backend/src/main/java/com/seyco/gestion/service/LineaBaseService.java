package com.seyco.gestion.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.seyco.gestion.dto.LineaBaseDtos.CambioPlan;
import com.seyco.gestion.entity.Proyecto;
import com.seyco.gestion.entity.Tarea;
import com.seyco.gestion.entity.Usuario;
import com.seyco.gestion.repository.CambioPlanTareaRepository;
import com.seyco.gestion.repository.ProyectoRepository;
import com.seyco.gestion.repository.TareaRepository;

// Línea base del proyecto: el plan de fechas contra el que se mide el desvío.
// - Fijar: cierra la planificación y habilita cargar el avance (fechas reales y %).
// - Con la línea base fijada, el plan de las tareas que todavía no empezaron se puede seguir
//   ajustando desde la grilla; cada cambio queda en el historial (CambioPlanTarea, lo registra
//   TareaService). Las que ya empezaron conservan su plan.
// - No se deshace: un error al fijarla se corrige ajustando el plan, y queda en el historial.
@Service
public class LineaBaseService {

	private final ProyectoService proyectoService;
	private final ProyectoRepository proyectoRepository;
	private final TareaRepository tareaRepository;
	private final CambioPlanTareaRepository cambioPlanTareaRepository;

	public LineaBaseService(ProyectoService proyectoService, ProyectoRepository proyectoRepository,
			TareaRepository tareaRepository, CambioPlanTareaRepository cambioPlanTareaRepository) {
		this.proyectoService = proyectoService;
		this.proyectoRepository = proyectoRepository;
		this.tareaRepository = tareaRepository;
		this.cambioPlanTareaRepository = cambioPlanTareaRepository;
	}

	// Pide que toda tarea sin subtareas tenga inicio y fin plan (las que tienen subtareas toman
	// las de ellas).
	@Transactional
	public Proyecto fijar(Long proyectoId) {
		Proyecto proyecto = proyectoService.buscarPorId(proyectoId);
		if (proyecto.getLineaBaseFecha() != null) {
			throw ServiceException.conflicto("La línea base del proyecto ya está fijada.");
		}
		List<Tarea> tareas = tareaRepository.findByProyectoId(proyectoId);
		if (tareas.isEmpty()) {
			throw ServiceException.datosInvalidos("El proyecto no tiene tareas para planificar.");
		}
		Set<Long> conSubtareas = tareas.stream().map(Tarea::getPadreId).filter(Objects::nonNull)
				.collect(Collectors.toSet());
		long sinFechas = tareas.stream()
				.filter(t -> !conSubtareas.contains(t.getId()))
				.filter(t -> t.getFechaInicio() == null || t.getFechaFin() == null)
				.count();
		if (sinFechas > 0) {
			throw ServiceException.datosInvalidos(sinFechas == 1
					? "Falta cargar el inicio y fin plan de 1 tarea."
					: "Falta cargar el inicio y fin plan de " + sinFechas + " tareas.");
		}
		proyecto.setLineaBaseFecha(LocalDateTime.now());
		Proyecto guardado = proyectoRepository.save(proyecto);
		proyectoService.recalcularEstado(proyectoId);
		return guardado;
	}

	@Transactional(readOnly = true)
	public List<CambioPlan> historial(Long proyectoId) {
		proyectoService.buscarPorId(proyectoId);
		return cambioPlanTareaRepository.findByProyectoIdOrderByFechaHoraDescIdDesc(proyectoId).stream()
				.map(c -> {
					Usuario u = c.getUsuario();
					return new CambioPlan(c.getTareaId(), c.getNumero(), c.getNombre(), c.getInicioAntes(),
							c.getFinAntes(), c.getInicioNuevo(), c.getFinNuevo(), c.getFechaHora(),
							u == null ? null : nombreCompleto(u));
				})
				.toList();
	}

	private static String nombreCompleto(Usuario u) {
		String nombre = java.util.stream.Stream.of(u.getNombre(), u.getApellido()).filter(Objects::nonNull)
				.collect(Collectors.joining(" ")).strip();
		return nombre.isEmpty() ? u.getEmail() : nombre;
	}

	// Ya empezó: tiene inicio o fin real, o % de avance.
	static boolean empezada(Tarea tarea) {
		return tarea.getFechaInicioReal() != null || tarea.getFechaFinReal() != null || tarea.getAvance() != null;
	}
}
