package com.seyco.gestion.service;

import java.util.List;

// Nombres de las tarjetas de Cobranzas, iguales a los de la pantalla y en el mismo orden.
// El PDF y el Excel los leen de acá para que no se desalineen.
final class EtiquetasResumenCobranzas {

	static final String FALTA_COBRAR_EN_TOTAL = "Falta cobrar en total";
	static final String FACTURADO_SIN_COBRAR = "Facturado sin cobrar";
	static final String SIN_CERTIFICAR = "Sin certificar";
	static final String SE_PUEDE_PERDER = "Se puede perder";

	static final String NOTA_FALTA_COBRAR_EN_TOTAL = "Sin certificar + facturado sin cobrar";
	static final String NOTA_SIN_CERTIFICAR = "Trabajo del contrato todavía no facturado";
	static final String NOTA_SIN_OBRAS_TERMINADAS = "Ninguna obra terminada con saldo";

	static final List<String> RESUMEN = List.of(FALTA_COBRAR_EN_TOTAL, FACTURADO_SIN_COBRAR, SIN_CERTIFICAR, SE_PUEDE_PERDER);

	private EtiquetasResumenCobranzas() {
	}

	static String notaSePuedePerder(int obrasTerminadasConSaldo) {
		return obrasTerminadasConSaldo > 0 ? obrasTerminadasConSaldo + " obras terminadas con saldo sin certificar"
				: NOTA_SIN_OBRAS_TERMINADAS;
	}
}
