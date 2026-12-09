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

import com.seyco.gestion.entity.EstadoTarea;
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

	// Las fechas plan van de hoy en adelante: los tests usan fechas relativas a hoy.
	private static final LocalDate HOY = LocalDate.now();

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
		tarea.setFechaInicio(HOY.plusDays(10));
		tarea.setFechaFin(HOY.plusDays(20));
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
		servicio.actualizar(10L, cambioDePlan(HOY.plusDays(25)), "admin@seyco.test");
		verify(cambioPlanTareaRepository).save(any());
		assertEquals(HOY.plusDays(25), tarea.getFechaFin());
	}

	@Test
	void siLaEdicionFallaNoQuedaUnCambioDePlanEnElHistorial() {
		Tarea cambios = cambioDePlan(HOY.plusDays(25));
		Usuario inexistente = new Usuario();
		inexistente.setId(99L);
		cambios.setResponsable(inexistente);
		when(usuarioRepository.findByIdAndFechaBajaIsNull(99L)).thenReturn(Optional.empty());

		assertThrows(ServiceException.class, () -> servicio.actualizar(10L, cambios, "admin@seyco.test"));
		verify(cambioPlanTareaRepository, never()).save(any());
		assertEquals(HOY.plusDays(20), tarea.getFechaFin());
	}

	@Test
	void elPlanDeUnaTareaConSubtareasNoSeEditaAMano() {
		Tarea subtarea = new Tarea();
		subtarea.setId(11L);
		when(tareaRepository.findByPadre_Id(10L)).thenReturn(List.of(subtarea));

		assertThrows(ServiceException.class,
				() -> servicio.actualizar(10L, cambioDePlan(HOY.plusDays(40)), "admin@seyco.test"));
		verify(cambioPlanTareaRepository, never()).save(any());
	}

	@Test
	void noSeCreaUnaTareaConElFinPlanAntesDelInicio() {
		Tarea nueva = new Tarea();
		nueva.setNombre("Cableado");
		nueva.setProyecto(proyecto);
		nueva.setFechaInicio(HOY.plusDays(20));
		nueva.setFechaFin(HOY.plusDays(10));

		assertThrows(ServiceException.class, () -> servicio.crear(nueva, "admin@seyco.test", null));
		verify(tareaRepository, never()).save(any());
	}

	@Test
	void noSeCreaUnaTareaConElInicioPlanEnElPasado() {
		Tarea nueva = new Tarea();
		nueva.setNombre("Cableado");
		nueva.setProyecto(proyecto);
		nueva.setFechaInicio(HOY.minusDays(1));
		nueva.setFechaFin(HOY.plusDays(5));

		assertThrows(ServiceException.class, () -> servicio.crear(nueva, "admin@seyco.test", null));
		verify(tareaRepository, never()).save(any());
	}

	@Test
	void unPlanQueYaPasoSeConservaSiNoSeCambia() {
		tarea.setFechaInicio(HOY.minusDays(30));
		tarea.setFechaFin(HOY.minusDays(10));
		Tarea cambios = cambioDePlan(HOY.minusDays(10));
		cambios.setDescripcion("Sólo cambia la descripción");

		servicio.actualizar(10L, cambios, "admin@seyco.test");
		assertEquals("Sólo cambia la descripción", tarea.getDescripcion());
	}

	@Test
	void elEstadoSaleDelAvance() {
		assertEquals(EstadoTarea.PENDIENTE, TareaService.estadoSegunAvance(tarea));
		tarea.setFechaInicioReal(HOY.minusDays(3));
		assertEquals(EstadoTarea.EN_PROGRESO, TareaService.estadoSegunAvance(tarea));
		tarea.setAvance(100);
		assertEquals(EstadoTarea.COMPLETADA, TareaService.estadoSegunAvance(tarea));
	}

	@Test
	void conElCienPorCientoHaceFaltaElFinReal() {
		when(proyectoService.buscarPorId(1L)).thenReturn(proyecto);
		when(tareaRepository.findByProyectoId(1L)).thenReturn(List.of(tarea));
		Tarea cambio = new Tarea();
		cambio.setId(10L);
		cambio.setFechaInicio(tarea.getFechaInicio());
		cambio.setFechaFin(tarea.getFechaFin());
		cambio.setFechaInicioReal(HOY.minusDays(3));
		cambio.setAvance(100);

		assertThrows(ServiceException.class, () -> servicio.guardarFechas(1L, List.of(cambio), "admin@seyco.test"));
	}

	@Test
	void alCargarElAvanceLaTareaCambiaDeEstado() {
		when(proyectoService.buscarPorId(1L)).thenReturn(proyecto);
		when(tareaRepository.findByProyectoId(1L)).thenReturn(List.of(tarea));
		tarea.setEstado(EstadoTarea.PENDIENTE);
		Tarea cambio = new Tarea();
		cambio.setId(10L);
		cambio.setFechaInicio(tarea.getFechaInicio());
		cambio.setFechaFin(tarea.getFechaFin());
		cambio.setFechaInicioReal(HOY.minusDays(3));
		cambio.setFechaFinReal(HOY);
		cambio.setAvance(100);

		servicio.guardarFechas(1L, List.of(cambio), "admin@seyco.test");
		assertEquals(EstadoTarea.COMPLETADA, tarea.getEstado());
		verify(proyectoService).recalcularEstado(1L);
	}

	@Test
	void noSeEliminaUnaTareaConAvance() {
		tarea.setAvance(40);
		tarea.setFechaInicioReal(HOY.minusDays(3));

		assertThrows(ServiceException.class, () -> servicio.eliminar(10L));
		verify(tareaRepository, never()).delete(any());
	}
}
