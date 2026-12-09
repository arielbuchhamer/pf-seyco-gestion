package com.seyco.gestion.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import com.seyco.gestion.entity.Proyecto;
import com.seyco.gestion.entity.Tarea;
import com.seyco.gestion.repository.CambioPlanTareaRepository;
import com.seyco.gestion.repository.ProyectoRepository;
import com.seyco.gestion.repository.TareaRepository;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LineaBaseServiceTest {

	@Mock
	private ProyectoService proyectoService;
	@Mock
	private ProyectoRepository proyectoRepository;
	@Mock
	private TareaRepository tareaRepository;
	@Mock
	private CambioPlanTareaRepository cambioPlanTareaRepository;

	private LineaBaseService servicio;
	private Proyecto proyecto;
	private Tarea tarea;

	@BeforeEach
	void preparar() {
		servicio = new LineaBaseService(proyectoService, proyectoRepository, tareaRepository, cambioPlanTareaRepository);
		proyecto = new Proyecto();
		proyecto.setId(1L);
		tarea = new Tarea();
		tarea.setId(10L);
		tarea.setNombre("Zanjeo");
		tarea.setFechaInicio(LocalDate.of(2026, 3, 1));
		tarea.setFechaFin(LocalDate.of(2026, 3, 10));
		when(proyectoService.buscarPorId(1L)).thenReturn(proyecto);
		when(tareaRepository.findByProyectoId(1L)).thenReturn(List.of(tarea));
		when(proyectoRepository.save(any())).thenAnswer(i -> i.getArgument(0));
	}

	@Test
	void fijaLaLineaBaseConTodasLasFechasPlan() {
		servicio.fijar(1L);
		assertNotNull(proyecto.getLineaBaseFecha());
	}

	@Test
	void noFijaSiFaltanFechasPlan() {
		tarea.setFechaFin(null);
		assertThrows(ServiceException.class, () -> servicio.fijar(1L));
	}

	@Test
	void seDeshaceSiNingunaTareaEmpezo() {
		proyecto.setLineaBaseFecha(LocalDateTime.now());
		servicio.deshacer(1L);
		assertNull(proyecto.getLineaBaseFecha());
	}

	@Test
	void noSeDeshaceConAvanceCargado() {
		proyecto.setLineaBaseFecha(LocalDateTime.now());
		tarea.setAvance(20);
		assertThrows(ServiceException.class, () -> servicio.deshacer(1L));
		assertNotNull(proyecto.getLineaBaseFecha());
	}

	@Test
	void unaTareaEmpezadaEsLaQueTieneAvanceOFechasReales() {
		assertEquals(false, LineaBaseService.empezada(tarea));
		tarea.setFechaFinReal(LocalDate.of(2026, 3, 12));
		assertEquals(true, LineaBaseService.empezada(tarea));
	}
}
