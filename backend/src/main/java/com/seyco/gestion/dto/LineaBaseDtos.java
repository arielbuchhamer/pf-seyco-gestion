package com.seyco.gestion.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

// Historial del plan de un proyecto (cambios de fechas plan con la línea base fijada).
public final class LineaBaseDtos {

	private LineaBaseDtos() {
	}

	// GET /api/proyectos/{id}/cambios-plan: del más nuevo al más viejo.
	public record CambioPlan(Long tareaId, String numero, String nombre, LocalDate inicioAntes, LocalDate finAntes,
			LocalDate inicio, LocalDate fin, LocalDateTime fechaHora, String usuario) {
	}
}
