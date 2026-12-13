package com.seyco.gestion.service;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// Mide texto en píxeles con la tipografía de las planillas (Calibri, 96 ppp) para saber cuántas líneas
// ocupa en una celda. Si Calibri y Carlito no están instaladas se usa una fuente genérica y, si AWT
// falla del todo, una estimación por caracteres. En todos los casos se tiende a sobrestimar:
// es preferible una fila alta que un texto cortado.
final class MedidorTexto {

	static final MedidorTexto PREDETERMINADO = detectar();

	private static final double PX_POR_PUNTO = 96.0 / 72;
	private static final double SEGURIDAD = 1.10;
	private static final int MARGEN_CELDA = 6;
	private static final double FACTOR_GENERICA = 0.95;

	private final String familia;
	private final double factor;
	private final Map<Long, Double> anchos = new ConcurrentHashMap<>();

	MedidorTexto(String familia, double factor) {
		this.familia = familia;
		this.factor = factor;
	}

	static MedidorTexto estimado() {
		return new MedidorTexto(null, 1);
	}

	private static MedidorTexto detectar() {
		try {
			System.setProperty("java.awt.headless", "true");
			for (String nombre : List.of("Calibri", "Carlito")) {
				if (new Font(nombre, Font.PLAIN, 12).getFamily().equalsIgnoreCase(nombre)) {
					return probado(new MedidorTexto(nombre, 1));
				}
			}
			return probado(new MedidorTexto(Font.SANS_SERIF, FACTOR_GENERICA));
		} catch (Exception | LinkageError e) {
			return estimado();
		}
	}

	private static MedidorTexto probado(MedidorTexto medidor) {
		medidor.medirCaracter('M', false, 11);
		return medidor;
	}

	// Ancho en píxeles de una columna de Excel de "ancho" caracteres (Calibri 11).
	static double pixelesColumna(int ancho) {
		return ancho * 7 + 5;
	}

	// Menor ancho de columna (en caracteres) donde entra un texto de "pixeles" de largo, con margen y seguridad.
	static int anchoColumnaPara(double pixeles) {
		return (int) Math.ceil((pixeles * SEGURIDAD + MARGEN_CELDA - 5) / 7);
	}

	// Ancho de la línea más larga del texto.
	double ancho(String texto, boolean negrita, int tamanio) {
		double mayor = 0;
		for (String linea : texto.split("\\R", -1)) {
			double suma = 0;
			for (int i = 0; i < linea.length(); i++) {
				suma += anchoCaracter(linea.charAt(i), negrita, tamanio);
			}
			mayor = Math.max(mayor, suma);
		}
		return mayor;
	}

	// Simula el ajuste de texto de Excel: corta por palabras y parte por caracteres las que no entran solas.
	int lineas(String texto, double pixelesColumna, boolean negrita, int tamanio) {
		double disponible = Math.max(1, pixelesColumna - MARGEN_CELDA);
		double espacio = anchoCaracter(' ', negrita, tamanio) * SEGURIDAD;
		int total = 0;
		for (String parrafo : texto.split("\\R", -1)) {
			int lineas = 1;
			double usado = 0;
			for (String palabra : parrafo.split(" ")) {
				if (palabra.isEmpty()) {
					continue;
				}
				double largo = ancho(palabra, negrita, tamanio) * SEGURIDAD;
				if (usado > 0 && usado + espacio + largo <= disponible) {
					usado += espacio + largo;
					continue;
				}
				if (usado > 0) {
					lineas++;
				}
				usado = 0;
				if (largo <= disponible) {
					usado = largo;
					continue;
				}
				for (int i = 0; i < palabra.length(); i++) {
					double letra = anchoCaracter(palabra.charAt(i), negrita, tamanio) * SEGURIDAD;
					if (usado > 0 && usado + letra > disponible) {
						lineas++;
						usado = 0;
					}
					usado += letra;
				}
			}
			total += lineas;
		}
		return total;
	}

	private double anchoCaracter(char c, boolean negrita, int tamanio) {
		long clave = c | (negrita ? 1L << 16 : 0) | ((long) tamanio << 20);
		return anchos.computeIfAbsent(clave, k -> medirCaracter(c, negrita, tamanio));
	}

	private double medirCaracter(char c, boolean negrita, int tamanio) {
		if (familia != null) {
			try {
				Font fuente = new Font(familia, negrita ? Font.BOLD : Font.PLAIN, 1).deriveFont((float) (tamanio * PX_POR_PUNTO));
				return fuente.getStringBounds(String.valueOf(c), new FontRenderContext(null, true, true)).getWidth() * factor;
			} catch (Exception | LinkageError e) {
				// se sigue con la estimación por caracteres
			}
		}
		return estimar(c, negrita, tamanio);
	}

	// Anchos a 11 pt algo mayores que los de Calibri; mayúsculas y letras anchas pesan más que el promedio.
	private static double estimar(char c, boolean negrita, int tamanio) {
		double base;
		if ("MWmw@%".indexOf(c) >= 0) {
			base = 14;
		} else if (Character.isUpperCase(c)) {
			base = 10.5;
		} else if ("iljI.,;:'!|` ".indexOf(c) >= 0) {
			base = 4.5;
		} else if (Character.isLetterOrDigit(c)) {
			base = 8;
		} else {
			base = 9;
		}
		return base * tamanio / 11.0 * (negrita ? 1.07 : 1);
	}
}
