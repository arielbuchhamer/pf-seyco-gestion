package com.seyco.gestion.service;

import java.time.LocalDate;

// Validaciones comunes de los formularios. Cada servicio las usa antes de guardar, así un dato
// mal cargado vuelve con un mensaje claro en vez de un error de la base (texto más largo que la
// columna, fecha imposible, etc.).
final class Validaciones {

	private Validaciones() {
	}

	// El largo máximo es el de la columna en la base.
	static void largoMaximo(String valor, int maximo, String campo) {
		if (valor != null && valor.trim().length() > maximo) {
			throw ServiceException.datosInvalidos(campo + " puede tener hasta " + maximo + " caracteres.");
		}
	}

	// Fechas de cosas que ya pasaron (un gasto, una emisión, un cobro): no pueden ser futuras.
	static void noFutura(LocalDate fecha, String campo) {
		if (fecha != null && fecha.isAfter(LocalDate.now())) {
			throw ServiceException.datosInvalidos(campo + " no puede ser una fecha futura.");
		}
	}

	// Fechas que se planifican: de hoy en adelante.
	static void noPasada(LocalDate fecha, String campo) {
		if (fecha != null && fecha.isBefore(LocalDate.now())) {
			throw ServiceException.datosInvalidos(campo + " no puede ser anterior a hoy.");
		}
	}
}
