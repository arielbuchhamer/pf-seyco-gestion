package com.seyco.gestion.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.seyco.gestion.dto.SeguimientoDtos.ActualizacionCac;
import com.seyco.gestion.dto.SeguimientoDtos.CertificacionActualizada;
import com.seyco.gestion.dto.SeguimientoDtos.ResumenCertificacion;
import com.seyco.gestion.dto.SeguimientoDtos.SerieCac;
import com.seyco.gestion.entity.Certificacion;
import com.seyco.gestion.entity.EstadoCertificacion;
import com.seyco.gestion.entity.ItemPresupuesto;
import com.seyco.gestion.entity.Presupuesto;
import com.seyco.gestion.entity.Proyecto;
import com.seyco.gestion.entity.TipoCertificacion;
import com.seyco.gestion.repository.CertificacionRepository;
import com.seyco.gestion.repository.ItemPresupuestoRepository;
import com.seyco.gestion.repository.PresupuestoRepository;

// Certificaciones de obra (solapa Certificaciones): anticipo, avances y final. El monto del
// contrato es el total del presupuesto importado; si se carga sólo el porcentaje, el monto se
// calcula sobre él.
@Service
public class CertificacionService {

	private static final BigDecimal CIEN = BigDecimal.valueOf(100);

	private final CertificacionRepository certificacionRepository;
	private final PresupuestoRepository presupuestoRepository;
	private final ProyectoService proyectoService;
	private final IndiceCacService indiceCac;
	private final ItemPresupuestoRepository itemPresupuestoRepository;

	public CertificacionService(CertificacionRepository certificacionRepository,
			PresupuestoRepository presupuestoRepository, ProyectoService proyectoService, IndiceCacService indiceCac,
			ItemPresupuestoRepository itemPresupuestoRepository) {
		this.certificacionRepository = certificacionRepository;
		this.presupuestoRepository = presupuestoRepository;
		this.proyectoService = proyectoService;
		this.indiceCac = indiceCac;
		this.itemPresupuestoRepository = itemPresupuestoRepository;
	}

	public List<Certificacion> listar(Long proyectoId) {
		proyectoService.buscarPorId(proyectoId);
		return certificacionRepository.findByProyectoIdOrderByNumeroAsc(proyectoId);
	}

	public Certificacion crear(Long proyectoId, Certificacion nueva) {
		Proyecto proyecto = proyectoService.buscarPorId(proyectoId);
		List<Certificacion> existentes = certificacionRepository.findByProyectoIdOrderByNumeroAsc(proyectoId);
		int siguiente = existentes.stream().mapToInt(Certificacion::getNumero).max().orElse(0) + 1;
		Certificacion certificacion = new Certificacion();
		certificacion.setProyecto(proyecto);
		certificacion.setNumero(siguiente);
		copiar(nueva, certificacion, montoContrato(proyectoId), existentes);
		congelarSiCobrada(certificacion, true);
		return certificacionRepository.save(certificacion);
	}

	public Certificacion actualizar(Long proyectoId, Long id, Certificacion cambios) {
		Certificacion certificacion = buscar(proyectoId, id);
		BigDecimal montoAntes = certificacion.getMonto();
		LocalDate cobroAntes = certificacion.getFechaCobro();
		List<Certificacion> otras = certificacionRepository.findByProyectoIdOrderByNumeroAsc(proyectoId).stream()
				.filter(c -> !c.getId().equals(id)).toList();
		copiar(cambios, certificacion, montoContrato(proyectoId), otras);
		boolean cambio = montoAntes.compareTo(certificacion.getMonto()) != 0
				|| !Objects.equals(cobroAntes, certificacion.getFechaCobro());
		congelarSiCobrada(certificacion, cambio || certificacion.getMontoCobrado() == null);
		return certificacionRepository.save(certificacion);
	}

	// Marca la certificación como cobrada (botón "Registrar cobro").
	public Certificacion registrarCobro(Long proyectoId, Long id, LocalDate fecha) {
		Certificacion certificacion = buscar(proyectoId, id);
		LocalDate fechaCobro = fecha != null ? fecha : LocalDate.now();
		if (fechaCobro.isBefore(certificacion.getFechaEmision())) {
			throw ServiceException.datosInvalidos("El cobro no puede ser anterior a la emisión.");
		}
		Validaciones.noFutura(fechaCobro, "La fecha de cobro");
		certificacion.setEstado(EstadoCertificacion.COBRADA);
		certificacion.setFechaCobro(fechaCobro);
		congelarSiCobrada(certificacion, true);
		return certificacionRepository.save(certificacion);
	}

	/*
	 * ACTUALIZACIÓN POR ÍNDICE CAC, POR RUBRO, de lo pendiente de cobro.
	 * El presupuesto se cotizó con los índices de un mes base: el que dice el Excel ("Base: 11/2025"
	 * en las Notas Comerciales) o, si no lo dice, el mes de la fecha del presupuesto (o del inicio de
	 * obra). Lo que se cobra después se lleva a valores de hoy ajustando cada rubro con su serie:
	 *   mano de obra -> CAC mano de obra;  materiales -> CAC materiales;  equipos y terceros -> CAC general.
	 *   factor = Σ peso del rubro × (índice actual / índice base) de su serie
	 * con el peso = parte del rubro en el total del presupuesto. Si el CAC de este mes todavía no se
	 * publicó, se usa el del mes anterior (el último disponible). El factor nunca baja de 1.
	 * El anticipo congela precio: se cobra siempre por su valor nominal. Por eso el monto de un avance
	 * es neto del anticipo (ej. 20 % de anticipo: un avance del 40 % sobre $100 certifica $32 y, con
	 * un factor de 1,10, se cobran $35,20). Las cobradas no se tocan.
	 */
	public ActualizacionCac actualizacionCac(Long proyectoId) {
		Proyecto proyecto = proyectoService.buscarPorId(proyectoId);
		List<Certificacion> certificaciones = certificacionRepository.findByProyectoIdOrderByNumeroAsc(proyectoId);
		BigDecimal contrato = montoContrato(proyectoId);
		double anticipo = certificaciones.stream().filter(c -> c.getTipo() == TipoCertificacion.ANTICIPO)
				.mapToDouble(c -> c.getPorcentaje() != null ? c.getPorcentaje().doubleValue()
						: contrato != null ? porcentaje(c.getMonto(), contrato) : 0)
				.sum();
		List<Certificacion> pendientes = certificaciones.stream()
				.filter(c -> c.getEstado() == EstadoCertificacion.PENDIENTE_COBRO).toList();
		BigDecimal nominal = pendientes.stream().map(Certificacion::getMonto).reduce(BigDecimal.ZERO, BigDecimal::add);

		BaseCac fechaBase = baseCac(proyecto);
		Optional<IndiceCacService.Indice> base = fechaBase == null ? Optional.empty() : indiceCac.al(fechaBase.mes());
		Optional<IndiceCacService.Indice> actual = indiceCac.hoy();
		if (base.isEmpty() || actual.isEmpty()) {
			String motivo = fechaBase == null ? "El proyecto no tiene base CAC, fecha de presupuesto ni de inicio."
					: "No se pudo obtener el índice CAC en este momento.";
			LocalDate mesBase = fechaBase == null ? null : fechaBase.mes().withDayOfMonth(1);
			return new ActualizacionCac(false, motivo, mesBase, null, null, null, false, 0, anticipo, nominal, null,
					pendientes.stream().map(c -> new CertificacionActualizada(c.getId(), c.getMonto(), null)).toList(),
					fechaBase == null ? null : fechaBase.origen(), null, List.of());
		}
		Pesos pesos = pesos(proyectoId);
		BigDecimal factor = factor(pesos, base.get(), actual.get());
		List<CertificacionActualizada> filas = pendientes.stream()
				.map(c -> new CertificacionActualizada(c.getId(), c.getMonto(),
						c.getTipo() == TipoCertificacion.ANTICIPO ? redondear(c.getMonto()) : ajustar(c.getMonto(), factor)))
				.toList();
		BigDecimal actualizado = filas.stream().map(CertificacionActualizada::montoActualizado)
				.reduce(BigDecimal.ZERO, BigDecimal::add);
		boolean mesPublicado = actual.get().periodo().equals(LocalDate.now().withDayOfMonth(1));
		return new ActualizacionCac(true, null, base.get().periodo(), base.get().valor(), actual.get().periodo(),
				actual.get().valor(), mesPublicado, variacion(factor), anticipo, nominal, actualizado, filas,
				fechaBase.origen(), factor, series(pesos, base.get(), actual.get()));
	}

	// Al cobrar, el monto actualizado al mes del cobro queda fijo (montoCobrado) y ya no cambia.
	// El anticipo se cobra por su valor nominal (congela precio).
	private void congelarSiCobrada(Certificacion c, boolean recalcular) {
		if (c.getEstado() != EstadoCertificacion.COBRADA) {
			c.setMontoCobrado(null);
			c.setIndiceCac(null);
			c.setCacPeriodo(null);
			return;
		}
		if (!recalcular) {
			return;
		}
		BaseCac fechaBase = c.getTipo() == TipoCertificacion.ANTICIPO ? null : baseCac(c.getProyecto());
		LocalDate cobro = c.getFechaCobro() != null ? c.getFechaCobro() : LocalDate.now();
		Optional<IndiceCacService.Indice> base = fechaBase == null ? Optional.empty() : indiceCac.al(fechaBase.mes());
		Optional<IndiceCacService.Indice> alCobro = indiceCac.al(cobro);
		if (base.isEmpty() || alCobro.isEmpty()) {
			c.setMontoCobrado(redondear(c.getMonto())); // anticipo o sin índice: se cobra el monto nominal
			c.setIndiceCac(null);
			c.setCacPeriodo(null);
			return;
		}
		BigDecimal factor = factor(pesos(c.getProyecto().getId()), base.get(), alCobro.get());
		c.setMontoCobrado(ajustar(c.getMonto(), factor));
		c.setIndiceCac(alCobro.get().valor());
		c.setCacPeriodo(alCobro.get().periodo());
	}

	// Mes base del índice y de dónde salió.
	record BaseCac(LocalDate mes, String origen) {
	}

	// 1) la base del CAC que dice el Excel; 2) la fecha del presupuesto; 3) el inicio de obra.
	private BaseCac baseCac(Proyecto proyecto) {
		Optional<Presupuesto> presupuesto = presupuestoRepository.findByProyectoId(proyecto.getId());
		if (presupuesto.map(Presupuesto::getCacBase).isPresent()) {
			return new BaseCac(presupuesto.get().getCacBase(), "Indicada en el Excel del presupuesto");
		}
		if (presupuesto.map(Presupuesto::getFecha).isPresent()) {
			return new BaseCac(presupuesto.get().getFecha(), "Fecha del presupuesto (el Excel no indica base CAC)");
		}
		return proyecto.getFechaInicio() == null ? null : new BaseCac(proyecto.getFechaInicio(), "Inicio de obra (sin fecha de presupuesto)");
	}

	// Peso de cada serie: parte del presupuesto en mano de obra, en materiales y en el resto
	// (equipos y terceros). Sin presupuesto, todo va con el índice general.
	record Pesos(double manoObra, double materiales, double general) {
	}

	private Pesos pesos(Long proyectoId) {
		Optional<Presupuesto> presupuesto = presupuestoRepository.findByProyectoId(proyectoId);
		if (presupuesto.isEmpty()) {
			return new Pesos(0, 0, 1);
		}
		double mo = 0;
		double mat = 0;
		double otros = 0;
		for (ItemPresupuesto capitulo : itemPresupuestoRepository.findByPresupuestoIdOrderByOrdenAsc(presupuesto.get().getId())) {
			if (capitulo.getPadre() == null) {
				mo += valor(capitulo.getManoObra());
				mat += valor(capitulo.getMateriales());
				otros += valor(capitulo.getEquipos()) + valor(capitulo.getTerceros());
			}
		}
		double total = mo + mat + otros;
		return total <= 0 ? new Pesos(0, 0, 1) : new Pesos(mo / total, mat / total, otros / total);
	}

	static BigDecimal factor(Pesos p, IndiceCacService.Indice base, IndiceCacService.Indice actual) {
		BigDecimal f = razon(actual.manoObra(), base.manoObra()).multiply(BigDecimal.valueOf(p.manoObra()))
				.add(razon(actual.materiales(), base.materiales()).multiply(BigDecimal.valueOf(p.materiales())))
				.add(razon(actual.valor(), base.valor()).multiply(BigDecimal.valueOf(p.general())))
				.setScale(6, RoundingMode.HALF_UP);
		// Si el presupuesto es de un mes más nuevo que el último índice publicado, no se actualiza.
		return f.max(BigDecimal.ONE.setScale(6));
	}

	private static List<SerieCac> series(Pesos p, IndiceCacService.Indice base, IndiceCacService.Indice actual) {
		return List.of(
				serie("Mano de obra", "Mano de obra", p.manoObra(), base.manoObra(), actual.manoObra()),
				serie("Materiales", "Materiales", p.materiales(), base.materiales(), actual.materiales()),
				serie("General", "Equipos y terceros", p.general(), base.valor(), actual.valor()));
	}

	private static SerieCac serie(String nombre, String rubros, double peso, BigDecimal base, BigDecimal actual) {
		return new SerieCac(nombre, rubros, Math.round(peso * 10000) / 100.0, base, actual,
				variacion(razon(actual, base)));
	}

	private static BigDecimal razon(BigDecimal actual, BigDecimal base) {
		return actual.divide(base, 10, RoundingMode.HALF_UP);
	}

	private static double variacion(BigDecimal factor) {
		return factor.subtract(BigDecimal.ONE).multiply(CIEN).setScale(2, RoundingMode.HALF_UP).doubleValue();
	}

	private static double valor(BigDecimal v) {
		return v == null ? 0 : v.doubleValue();
	}

	private static BigDecimal redondear(BigDecimal monto) {
		return monto.setScale(2, RoundingMode.HALF_UP);
	}

	private static BigDecimal ajustar(BigDecimal monto, BigDecimal factor) {
		return monto.multiply(factor).setScale(2, RoundingMode.HALF_UP);
	}

	public void eliminar(Long proyectoId, Long id) {
		certificacionRepository.delete(buscar(proyectoId, id));
	}

	public ResumenCertificacion resumen(Long proyectoId) {
		return resumen(montoContrato(proyectoId), certificacionRepository.findByProyectoIdOrderByNumeroAsc(proyectoId));
	}

	static ResumenCertificacion resumen(BigDecimal contrato, List<Certificacion> certificaciones) {
		BigDecimal certificado = certificaciones.stream().map(Certificacion::getMonto)
				.reduce(BigDecimal.ZERO, BigDecimal::add);
		BigDecimal cobrado = certificaciones.stream().filter(c -> c.getEstado() == EstadoCertificacion.COBRADA)
				.map(Certificacion::getMonto).reduce(BigDecimal.ZERO, BigDecimal::add);
		BigDecimal cobradoPesos = certificaciones.stream().filter(c -> c.getEstado() == EstadoCertificacion.COBRADA)
				.map(c -> c.getMontoCobrado() != null ? c.getMontoCobrado() : c.getMonto())
				.reduce(BigDecimal.ZERO, BigDecimal::add);
		BigDecimal base = contrato == null ? BigDecimal.ZERO : contrato;
		LocalDate ultima = certificaciones.stream().map(Certificacion::getFechaEmision)
				.max(Comparator.naturalOrder()).orElse(null);
		return new ResumenCertificacion(contrato, certificado, cobrado, certificado.subtract(cobrado),
				base.subtract(certificado).max(BigDecimal.ZERO), base.subtract(cobrado).max(BigDecimal.ZERO),
				porcentaje(certificado, base), porcentaje(cobrado, base), ultima,
				ultima == null ? null : ChronoUnit.DAYS.between(ultima, LocalDate.now()), cobradoPesos);
	}

	BigDecimal montoContrato(Long proyectoId) {
		return presupuestoRepository.findByProyectoId(proyectoId).map(Presupuesto::getTotal).orElse(null);
	}

	private Certificacion buscar(Long proyectoId, Long id) {
		return certificacionRepository.findById(id)
				.filter(c -> c.getProyecto().getId().equals(proyectoId))
				.orElseThrow(() -> ServiceException.noEncontrado("La certificación no existe."));
	}

	// otras: las demás certificaciones de la obra (sin la que se está editando), para controlar que
	// entre todas no superen el contrato y que no haya dos anticipos ni dos certificados finales.
	private static void copiar(Certificacion origen, Certificacion destino, BigDecimal contrato, List<Certificacion> otras) {
		BigDecimal monto = origen.getMonto();
		BigDecimal porcentaje = origen.getPorcentaje();
		if (monto != null && monto.signum() <= 0) {
			throw ServiceException.datosInvalidos("El monto tiene que ser mayor a cero.");
		}
		if (porcentaje != null && (porcentaje.signum() <= 0 || porcentaje.compareTo(CIEN) > 0)) {
			throw ServiceException.datosInvalidos("El porcentaje tiene que ser mayor a 0 y hasta 100 %.");
		}
		if (monto == null && porcentaje != null && contrato != null) {
			monto = contrato.multiply(porcentaje).divide(CIEN, 2, RoundingMode.HALF_UP);
		}
		if (monto == null || monto.signum() <= 0) {
			throw ServiceException.datosInvalidos("Cargá el monto (o el porcentaje del contrato) de la certificación.");
		}
		// Con contrato, el porcentaje siempre sale del monto: así no queda un % viejo si se cambió el monto.
		if (contrato != null && contrato.signum() > 0) {
			porcentaje = monto.multiply(CIEN).divide(contrato, 2, RoundingMode.HALF_UP);
			BigDecimal certificado = otras.stream().map(Certificacion::getMonto).reduce(BigDecimal.ZERO, BigDecimal::add);
			BigDecimal saldo = contrato.subtract(certificado);
			if (monto.setScale(2, RoundingMode.HALF_UP).compareTo(saldo.setScale(2, RoundingMode.HALF_UP)) > 0) {
				throw ServiceException.datosInvalidos("Con este monto se certificaría más que el contrato: el saldo por certificar es "
						+ pesos(saldo.max(BigDecimal.ZERO)) + ".");
			}
		}

		TipoCertificacion tipo = origen.getTipo() != null ? origen.getTipo() : TipoCertificacion.AVANCE;
		if (tipo == TipoCertificacion.ANTICIPO && otras.stream().anyMatch(c -> c.getTipo() == TipoCertificacion.ANTICIPO)) {
			throw ServiceException.datosInvalidos("La obra ya tiene un anticipo: cargá esta como certificación de avance.");
		}
		if (tipo == TipoCertificacion.FINAL && otras.stream().anyMatch(c -> c.getTipo() == TipoCertificacion.FINAL)) {
			throw ServiceException.datosInvalidos("La obra ya tiene un certificado final.");
		}

		LocalDate emision = origen.getFechaEmision() != null ? origen.getFechaEmision() : LocalDate.now();
		Validaciones.noFutura(emision, "La fecha de emisión");
		EstadoCertificacion estado = origen.getEstado() != null ? origen.getEstado() : EstadoCertificacion.PENDIENTE_COBRO;
		LocalDate cobro = estado == EstadoCertificacion.COBRADA
				? (origen.getFechaCobro() != null ? origen.getFechaCobro() : emision)
				: null;
		if (cobro != null && cobro.isBefore(emision)) {
			throw ServiceException.datosInvalidos("El cobro no puede ser anterior a la emisión.");
		}
		Validaciones.noFutura(cobro, "La fecha de cobro");
		Validaciones.largoMaximo(origen.getNroFactura(), 50, "El N° de factura");
		Validaciones.largoMaximo(origen.getObservaciones(), 500, "Las observaciones");

		destino.setTipo(tipo);
		destino.setFechaEmision(emision);
		destino.setMonto(monto.setScale(2, RoundingMode.HALF_UP));
		destino.setPorcentaje(porcentaje);
		destino.setNroFactura(vacioANull(origen.getNroFactura()));
		destino.setObservaciones(vacioANull(origen.getObservaciones()));
		destino.setEstado(estado);
		destino.setFechaCobro(cobro);
	}

	private static double porcentaje(BigDecimal parte, BigDecimal total) {
		return total.signum() == 0 ? 0 : parte.multiply(CIEN).divide(total, 2, RoundingMode.HALF_UP).doubleValue();
	}

	private static String pesos(BigDecimal monto) {
		java.text.NumberFormat formato = java.text.NumberFormat.getCurrencyInstance(java.util.Locale.of("es", "AR"));
		return formato.format(monto);
	}

	private static String vacioANull(String texto) {
		return texto == null || texto.isBlank() ? null : texto.trim();
	}
}
