package com.seyco.gestion;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class GestionApplication {

	public static void main(String[] args) {
		// Las fechas y horas (LocalDateTime) se guardan en UTC y el front las muestra en hora local.
		// Se fija acá y no sólo con -Duser.timezone=UTC del pom, que no aplica al correr desde el
		// IDE o con java -jar.
		TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
		SpringApplication.run(GestionApplication.class, args);
	}

}
