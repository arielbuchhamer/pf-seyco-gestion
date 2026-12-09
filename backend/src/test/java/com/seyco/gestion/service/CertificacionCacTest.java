package com.seyco.gestion.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import com.seyco.gestion.dto.SeguimientoDtos.ActualizacionCac;
import com.seyco.gestion.entity.Certificacion;
import com.seyco.gestion.entity.EstadoCertificacion;
import com.seyco.gestion.entity.ItemPresupuesto;
import com.seyco.gestion.entity.Presupuesto;
import com.seyco.gestion.entity.Proyecto;
import com.seyco.gestion.entity.TipoCertificacion;
import com.seyco.gestion.repository.CertificacionRepository;
import com.seyco.gestion.repository.ItemPresupuestoRepository;
import com.seyco.gestion.repository.PresupuestoRepository;

// Actualización por índice CAC por rubro: mano de obra con su serie, materiales con la suya y
// equipos y terceros con la general. El anticipo congela precio.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CertificacionCacTest {

	private static final LocalDate BASE = LocalDate.of(2025, 11, 1);

	@Mock
	private CertificacionRepository certificacionRepository;
	@Mock
	private PresupuestoRepository presupuestoRepository;
	@Mock
	private ItemPresupuestoRepository itemPresupuestoRepository;
	@Mock
	private ProyectoService proyectoService;
	@Mock
	private IndiceCacService indiceCac;

	private CertificacionService servicio;
	private Proyecto proyecto;
	private Presupuesto presupuesto;

	@BeforeEach
	void preparar() {
		servicio = new CertificacionService(certificacionRepository, presupuestoRepository, proyectoService, indiceCac,
				itemPresupuestoRepository);
		proyecto = new Proyecto();
		proyecto.setId(1L);
		presupuesto = new Presupuesto();
		presupuesto.setId(10L);
		presupuesto.setTotal(new BigDecimal("100"));
		presupuesto.setFecha(LocalDate.of(2026, 1, 13));
		presupuesto.setCacBase(BASE);
		when(proyectoService.buscarPorId(1L)).thenReturn(proyecto);
		when(presupuestoRepository.findByProyectoId(1L)).thenReturn(Optional.of(presupuesto));
	}

	@Test
	void elFactorPonderaCadaSeriePorSuRubro() {
		var pesos = new CertificacionService.Pesos(0.5, 0.3, 0.2);
		var base = new IndiceCacService.Indice(BASE, cien(), cien(), cien());
		var actual = new IndiceCacService.Indice(LocalDate.of(2026, 10, 1), new BigDecimal("105"),
				new BigDecimal("120"), new BigDecimal("110"));
		// 0,5 × 1,10 (MO) + 0,3 × 1,20 (materiales) + 0,2 × 1,05 (general) = 1,12
		assertEquals(0, new BigDecimal("1.12").compareTo(CertificacionService.factor(pesos, base, actual)));
	}

	@Test
	void elFactorNoBajaDeUno() {
		var pesos = new CertificacionService.Pesos(0, 0, 1);
		var base = new IndiceCacService.Indice(BASE, cien());
		var actual = new IndiceCacService.Indice(LocalDate.of(2026, 10, 1), new BigDecimal("90"));
		assertEquals(0, BigDecimal.ONE.compareTo(CertificacionService.factor(pesos, base, actual)));
	}

	// Anticipo del 20 % ($20) congelado; avance del 40 % sobre el saldo de $80 = $32 × 1,10 = $35,20.
	@Test
	void elAnticipoQuedaCongeladoYElAvanceSeActualizaConLaBaseDelExcel() {
		ItemPresupuesto capitulo = new ItemPresupuesto();
		capitulo.setManoObra(new BigDecimal("100"));
		when(itemPresupuestoRepository.findByPresupuestoIdOrderByOrdenAsc(10L)).thenReturn(List.of(capitulo));
		when(certificacionRepository.findByProyectoIdOrderByNumeroAsc(1L)).thenReturn(List.of(
				certificacion(TipoCertificacion.ANTICIPO, "20", "20"), certificacion(TipoCertificacion.AVANCE, "32", "32")));
		// Sólo existe el índice de la base del Excel (11/2025): si usara la fecha del presupuesto, no habría.
		when(indiceCac.al(any())).thenReturn(Optional.empty());
		when(indiceCac.al(BASE)).thenReturn(Optional.of(new IndiceCacService.Indice(BASE, cien(), cien(), cien())));
		when(indiceCac.hoy()).thenReturn(Optional.of(new IndiceCacService.Indice(LocalDate.of(2026, 10, 1),
				new BigDecimal("150"), new BigDecimal("150"), new BigDecimal("110"))));

		ActualizacionCac cac = servicio.actualizacionCac(1L);

		assertTrue(cac.disponible());
		assertEquals("Indicada en el Excel del presupuesto", cac.origenBase());
		assertEquals(BASE, cac.periodoBase());
		assertEquals(0, new BigDecimal("1.10").compareTo(cac.factor()), "sólo mano de obra: su serie, no la general");
		assertEquals(new BigDecimal("20.00"), cac.certificaciones().get(0).montoActualizado());
		assertEquals(new BigDecimal("35.20"), cac.certificaciones().get(1).montoActualizado());
		assertEquals(new BigDecimal("55.20"), cac.pendienteActualizado());
	}

	@Test
	void sinBaseEnElExcelUsaLaFechaDelPresupuesto() {
		presupuesto.setCacBase(null);
		when(certificacionRepository.findByProyectoIdOrderByNumeroAsc(1L)).thenReturn(List.of());
		LocalDate enero = LocalDate.of(2026, 1, 13);
		when(indiceCac.al(enero)).thenReturn(Optional.of(new IndiceCacService.Indice(LocalDate.of(2026, 1, 1), cien())));
		when(indiceCac.hoy()).thenReturn(Optional.of(new IndiceCacService.Indice(LocalDate.of(2026, 10, 1), cien())));

		ActualizacionCac cac = servicio.actualizacionCac(1L);

		assertTrue(cac.disponible());
		assertEquals("Fecha del presupuesto (el Excel no indica base CAC)", cac.origenBase());
		assertEquals(LocalDate.of(2026, 1, 1), cac.periodoBase());
	}

	private Certificacion certificacion(TipoCertificacion tipo, String porcentaje, String monto) {
		Certificacion c = new Certificacion();
		c.setProyecto(proyecto);
		c.setTipo(tipo);
		c.setPorcentaje(new BigDecimal(porcentaje));
		c.setMonto(new BigDecimal(monto));
		c.setEstado(EstadoCertificacion.PENDIENTE_COBRO);
		return c;
	}

	private static BigDecimal cien() {
		return new BigDecimal("100");
	}
}
