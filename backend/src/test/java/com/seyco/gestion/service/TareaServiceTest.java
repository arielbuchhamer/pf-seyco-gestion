package com.seyco.gestion.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import com.seyco.gestion.entity.Proyecto;
import com.seyco.gestion.entity.Tarea;
import com.seyco.gestion.entity.Usuario;
import com.seyco.gestion.repository.CambioPlanTareaRepository;
import com.seyco.gestion.repository.HistorialEstadoTareaRepository;
import com.seyco.gestion.repository.ItemPresupuestoRepository;
import com.seyco.gestion.repository.ProyectoRepository;
import com.seyco.gestion.repository.TareaRepository;
import com.seyco.gestion.repository.UsuarioRepository;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TareaServiceTest {

	@Mock
	private TareaRepository tareaRepository;
	@Mock
	private ProyectoRepository proyectoRepository;
	@Mock
	private UsuarioRepository usuarioRepository;
	@Mock
	private HistorialEstadoTareaRepository historialEstadoTareaRepository;
	@Mock
	private ProyectoService proyectoService;
	@Mock
	private PermisoService permisoService;
	@Mock
	private ItemPresupuestoRepository itemPresupuestoRepository;
	@Mock
	private CambioPlanTareaRepository cambioPlanTareaRepository;

	private TareaService servicio;
	private Proyecto proyecto;
	private Tarea tarea;

	@BeforeEach
	void preparar() {
		servicio = new TareaService(tareaRepository, proyectoRepository, usuarioRepository,
				historialEstadoTareaRepository, proyectoService, permisoService, itemPresupuestoRepository,
				cambioPlanTareaRepository);
		proyecto = new Proyecto();
		proyecto.setId(1L);
		proyecto.setLineaBaseFecha(LocalDateTime.of(2026, 3, 1, 10, 0));
		tarea = new Tarea();
		tarea.setId(10L);
		tarea.setNombre("Zanjeo");
		tarea.setProyecto(proyecto);
		tarea.setFechaInicio(LocalDate.of(2026, 3, 1));
		tarea.setFechaFin(LocalDate.of(2026, 3, 10));
		when(tareaRepository.findById(10L)).thenReturn(Optional.of(tarea));
		when(tareaRepository.findByPadre_Id(10L)).thenReturn(List.of());
		when(tareaRepository.save(any())).thenAnswer(i -> i.getArgument(0));
		when(proyectoRepository.findById(1L)).thenReturn(Optional.of(proyecto));
	}

	private Tarea cambioDePlan(LocalDate fin) {
		Tarea cambios = new Tarea();
		cambios.setNombre("Zanjeo");
		cambios.setFechaInicio(tarea.getFechaInicio());
		cambios.setFechaFin(fin);
		return cambios;
	}

	@Test
	void conLineaBaseUnCambioDePlanQuedaEnElHistorial() {
		servicio.actualizar(10L, cambioDePlan(LocalDate.of(2026, 3, 15)), "admin@seyco.test");
		verify(cambioPlanTareaRepository).save(any());
		assertEquals(LocalDate.of(2026, 3, 15), tarea.getFechaFin());
	}

	@Test
	void siLaEdicionFallaNoQuedaUnCambioDePlanEnElHistorial() {
		Tarea cambios = cambioDePlan(LocalDate.of(2026, 3, 15));
		Usuario inexistente = new Usuario();
		inexistente.setId(99L);
		cambios.setResponsable(inexistente);
		when(usuarioRepository.findByIdAndFechaBajaIsNull(99L)).thenReturn(Optional.empty());

		assertThrows(ServiceException.class, () -> servicio.actualizar(10L, cambios, "admin@seyco.test"));
		verify(cambioPlanTareaRepository, never()).save(any());
		assertEquals(LocalDate.of(2026, 3, 10), tarea.getFechaFin());
	}

	@Test
	void elPlanDeUnaTareaConSubtareasNoSeEditaAMano() {
		Tarea subtarea = new Tarea();
		subtarea.setId(11L);
		when(tareaRepository.findByPadre_Id(10L)).thenReturn(List.of(subtarea));

		assertThrows(ServiceException.class,
				() -> servicio.actualizar(10L, cambioDePlan(LocalDate.of(2026, 4, 15)), "admin@seyco.test"));
		verify(cambioPlanTareaRepository, never()).save(any());
	}

	@Test
	void noSeCreaUnaTareaConElFinPlanAntesDelInicio() {
		Tarea nueva = new Tarea();
		nueva.setNombre("Cableado");
		nueva.setProyecto(proyecto);
		nueva.setFechaInicio(LocalDate.of(2026, 5, 10));
		nueva.setFechaFin(LocalDate.of(2026, 5, 1));

		assertThrows(ServiceException.class, () -> servicio.crear(nueva, "admin@seyco.test", null));
		verify(tareaRepository, never()).save(any());
	}
}
