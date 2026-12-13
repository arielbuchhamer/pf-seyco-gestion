package com.seyco.gestion.service;

import java.util.List;

// Nombres del resumen de Certificaciones de una obra, iguales a los de la solapa de la pantalla.
// Los usan el Excel y el PDF para que no se desalineen. Cobranzas tiene sus propios nombres
// ("Facturado sin cobrar", "Sin certificar") y no depende de esta clase.
final class EtiquetasResumenCertificaciones {

	static final String MONTO_CONTRATO = "Monto del contrato";
	static final String COBRADO = "Cobrado";
	static final String PENDIENTE_COBRO = "Pendiente de cobro";
	static final String SALDO_POR_CERTIFICAR = "Saldo por certificar";
	static final String FALTA_COBRAR = "Falta cobrar";

	static final List<String> RESUMEN = List.of(MONTO_CONTRATO, COBRADO, PENDIENTE_COBRO, SALDO_POR_CERTIFICAR, FALTA_COBRAR);

	private EtiquetasResumenCertificaciones() {
	}
}
