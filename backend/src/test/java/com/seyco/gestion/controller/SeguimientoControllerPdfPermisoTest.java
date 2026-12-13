package com.seyco.gestion.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import com.seyco.gestion.dto.SeguimientoDtos.Cobranzas;
import com.seyco.gestion.dto.SeguimientoDtos.Portafolio;
import com.seyco.gestion.dto.SeguimientoDtos.ResumenCertificacion;
import com.seyco.gestion.dto.SeguimientoDtos.TotalesPortafolio;
import com.seyco.gestion.entity.Proyecto;
import com.seyco.gestion.service.CertificacionService;
import com.seyco.gestion.service.CobranzaService;
import com.seyco.gestion.service.CostoRealService;
import com.seyco.gestion.service.ExportacionExcelService;
import com.seyco.gestion.service.ExportacionPdfService;
import com.seyco.gestion.service.IndicadoresService;
import com.seyco.gestion.service.PortafolioService;
import com.seyco.gestion.service.ProyectoService;

// Prueba el @PreAuthorize real de las descargas en PDF con la seguridad por método activa, sin base de datos.
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = SeguimientoControllerPdfPermisoTest.Config.class)
class SeguimientoControllerPdfPermisoTest {

	@Configuration
	@EnableMethodSecurity
	static class Config {

		@Bean
		SeguimientoController seguimientoController() {
			PortafolioService portafolioService = mock(PortafolioService.class);
			var totales = new TotalesPortafolio(0, 0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
					BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0, null);
			when(portafolioService.portafolio(any())).thenReturn(new Portafolio(totales, List.of(), List.of(), List.of()));

			CobranzaService cobranzaService = mock(CobranzaService.class);
			when(cobranzaService.cobranzas()).thenReturn(new Cobranzas(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
					BigDecimal.ZERO, 0, List.of(), List.of(), null));

			Proyecto proyecto = new Proyecto();
			proyecto.setNombre("Obra Uno");
			ProyectoService proyectoService = mock(ProyectoService.class);
			when(proyectoService.buscarPorId(1L)).thenReturn(proyecto);

			CertificacionService certificacionService = mock(CertificacionService.class);
			when(certificacionService.listar(1L)).thenReturn(List.of());
			when(certificacionService.resumen(1L)).thenReturn(new ResumenCertificacion(BigDecimal.ZERO, BigDecimal.ZERO,
					BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, null, null, BigDecimal.ZERO));

			return new SeguimientoController(portafolioService, mock(IndicadoresService.class), mock(CostoRealService.class),
					certificacionService, cobranzaService, new ExportacionExcelService(), new ExportacionPdfService(),
					proyectoService);
		}
	}

	@Autowired
	private SeguimientoController controller;

	private ResponseEntity<byte[]> portafolio() {
		return controller.portafolioPdf(null, null, null, null, null, null, null, null);
	}

	private List<Supplier<ResponseEntity<byte[]>>> descargas() {
		return List.of(this::portafolio, controller::cobranzasPdf, () -> controller.certificacionesPdf(1L));
	}

	@Test
	@WithMockUser(authorities = "proyectos:leer")
	void conPermisoDeLeerProyectosDescargaUnPdf() {
		for (var descarga : descargas()) {
			ResponseEntity<byte[]> respuesta = descarga.get();
			assertEquals("application/pdf", respuesta.getHeaders().getContentType().toString());
			String disposicion = respuesta.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION);
			assertTrue(disposicion.startsWith("attachment"), disposicion);
			assertTrue(disposicion.contains(".pdf"), disposicion);
			assertEquals("%PDF", new String(respuesta.getBody(), 0, 4, StandardCharsets.US_ASCII));
		}
	}

	@Test
	@WithMockUser(authorities = "proyectos:leer")
	void elNombreDelArchivoLlevaElTipoDeInformeYLaObra() {
		assertTrue(portafolio().getHeaders().getContentDisposition().getFilename().startsWith("Portafolio 20"));
		assertTrue(controller.cobranzasPdf().getHeaders().getContentDisposition().getFilename().startsWith("Cobranzas 20"));
		assertEquals("Certificaciones Obra Uno.pdf",
				controller.certificacionesPdf(1L).getHeaders().getContentDisposition().getFilename());
	}

	@Test
	@WithMockUser(authorities = "usuarios:leer")
	void conPermisoDeOtroModuloSeDeniega() {
		for (var descarga : descargas()) {
			assertThrows(AccessDeniedException.class, descarga::get);
		}
	}

	@Test
	@WithMockUser(authorities = "proyectos:escribir")
	void conOtraAccionDelMismoModuloSeDeniega() {
		for (var descarga : descargas()) {
			assertThrows(AccessDeniedException.class, descarga::get);
		}
	}

	@Test
	@WithMockUser
	void sinPermisosSeDeniega() {
		for (var descarga : descargas()) {
			assertThrows(AccessDeniedException.class, descarga::get);
		}
	}
}
