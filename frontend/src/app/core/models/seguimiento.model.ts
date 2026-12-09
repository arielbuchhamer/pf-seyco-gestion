// Seguimiento de obra: indicadores proyectado vs. real, costos reales, certificaciones y
// portafolio (ver SeguimientoDtos en el backend). Montos en pesos sin IVA; porcentajes 0-100.

import { EstadoProyecto, TipoCliente, TipoObra } from './proyecto.model';

export type Rubro = 'MANO_OBRA' | 'EQUIPOS' | 'MATERIALES' | 'TERCEROS';

// Mismos nombres y colores que la "Distribución por rubro" del presupuesto (paleta validada
// para daltonismo y contraste sobre fondo blanco).
export const RUBRO_LABEL: Record<Rubro, string> = {
  MANO_OBRA: 'Mano de obra',
  EQUIPOS: 'Equipos y grúas',
  MATERIALES: 'Materiales',
  TERCEROS: 'Provisión de terceros',
};
export const RUBRO_COLOR: Record<Rubro, string> = {
  MANO_OBRA: '#0f5fa6',
  EQUIPOS: '#c8790f',
  MATERIALES: '#2a9d8f',
  TERCEROS: '#8a5cc2',
};
export const RUBROS = Object.keys(RUBRO_LABEL) as Rubro[];

export type NivelAlerta = 'INFO' | 'ADVERTENCIA' | 'CRITICA';

export interface Alerta {
  nivel: NivelAlerta;
  titulo: string;
  detalle: string | null;
  // Cuándo empezó la situación (ej. el fin plan en un atraso, el último gasto en un excedido).
  fecha?: string | null;
}

export interface ResumenCertificacion {
  montoContrato: number | null;
  certificado: number;
  cobrado: number;
  pendienteCobro: number;
  // Lo que todavía no se facturó: si la obra terminó, es plata que se pierde si nadie la sigue.
  saldoPorCertificar: number;
  saldoPorCobrar: number;
  porcentajeCertificado: number;
  porcentajeCobrado: number;
  ultimaCertificacion: string | null;
  diasDesdeUltima: number | null;
  // Lo que realmente entró: cada cobro con su actualización por índice CAC.
  cobradoPesos?: number;
}

// Lo pendiente de cobro llevado a hoy con el índice CAC por rubro: monto × factor, donde el factor
// pondera la variación de cada serie (mano de obra, materiales, general) por el peso de su rubro.
export interface ActualizacionCac {
  disponible: boolean;
  motivo: string | null;
  periodoBase: string | null;
  indiceBase: number | null;
  periodoActual: string | null;
  indiceActual: number | null;
  // false = el CAC de este mes todavía no se publicó y se usa el del mes anterior.
  mesActualPublicado: boolean;
  variacion: number;
  anticipoPorcentaje: number;
  pendienteNominal: number;
  pendienteActualizado: number | null;
  certificaciones: { certificacionId: number; monto: number; montoActualizado: number | null }[];
  // De dónde salió el mes base: la base CAC del Excel, la fecha del presupuesto o el inicio de obra.
  origenBase: string | null;
  factor: number | null;
  series: SerieCac[];
}

export interface SerieCac {
  serie: string;
  rubros: string;
  peso: number;
  indiceBase: number;
  indiceActual: number;
  variacion: number;
}

export interface ComparacionRubro {
  rubro: Rubro;
  presupuestado: number;
  real: number;
  desvio: number;
  porcentajeConsumido: number;
}

// Lo cotizado en un renglón del presupuesto (en el rubro del gasto) contra los gastos cargados
// para ese renglón. Ej.: "Hora de grúa", Equipos: cotizado $30 M, real $40 M.
export interface ComparacionRenglon {
  itemId: number;
  numero: string | null;
  descripcion: string | null;
  rubro: Rubro;
  cotizado: number;
  real: number;
  desvio: number;
  porcentajeConsumido: number;
}

// La obra en dólares (sin el efecto de la inflación): lo cotizado al dólar del día del
// presupuesto y cada gasto al dólar de su fecha. presupuestoActualizado = lo cotizado en pesos de hoy.
export interface EnDolares {
  disponible: boolean;
  motivo: string | null;
  casa: string | null;
  fechaPresupuesto: string | null;
  dolarPresupuesto: number | null;
  fechaHoy: string | null;
  dolarHoy: number | null;
  presupuestoUsd: number | null;
  costoRealUsd: number | null;
  presupuestoActualizado: number | null;
  rubros: ComparacionRubro[];
}

export interface PuntoCurvaS {
  fecha: string;
  plan: number;
  real: number | null;
}

export interface DesvioTarea {
  tareaId: number;
  numero: string | null;
  nombre: string;
  finPlan: string;
  finEstimado: string;
  desvioDias: number;
  avance: number;
}

// desvioDias < 0 = termina antes que el plan (rendimiento positivo).
export interface Plazo {
  inicioPlan: string | null;
  finPlan: string | null;
  inicioReal: string | null;
  finEstimado: string | null;
  diasPlan: number | null;
  diasEstimados: number | null;
  desvioDias: number | null;
  plazoCotizadoDias: number | null;
}

// GET /api/proyectos/{id}/indicadores
export interface Indicadores {
  proyectoId: number;
  nombre: string;
  lineaBaseFijada: boolean;
  plazo: Plazo;
  avancePlan: number;
  avanceReal: number;
  // SPI = avance real / plan; CPI = valor ganado / costo real. < 1 = peor que lo previsto.
  spi: number | null;
  cpi: number | null;
  presupuesto: number;
  costoReal: number;
  valorGanado: number;
  costoProyectado: number | null;
  rubros: ComparacionRubro[];
  certificacion: ResumenCertificacion;
  curvaS: PuntoCurvaS[];
  desvios: DesvioTarea[];
  alertas: Alerta[];
  // Sólo los renglones que tienen gastos asignados.
  renglones: ComparacionRenglon[];
  // null en el portafolio (se calcula sólo en el detalle de la obra).
  enDolares: EnDolares | null;
  // Mes base del CAC al que están los montos del presupuesto (null sin presupuesto).
  cacBase?: string | null;
}

export interface CostoReal {
  id: number;
  fecha: string;
  rubro: Rubro;
  descripcion: string;
  comprobante: string | null;
  monto: number;
  // Renglón del presupuesto al que corresponde el gasto (opcional).
  itemPresupuestoId: number | null;
}

export type CostoRealInput = Omit<CostoReal, 'id'>;

export type TipoCertificacion = 'ANTICIPO' | 'AVANCE' | 'FINAL';
export type EstadoCertificacion = 'PENDIENTE_COBRO' | 'COBRADA';

export const TIPO_CERTIFICACION_LABEL: Record<TipoCertificacion, string> = {
  ANTICIPO: 'Anticipo',
  AVANCE: 'Avance',
  FINAL: 'Final',
};
export const ESTADO_CERTIFICACION_LABEL: Record<EstadoCertificacion, string> = {
  PENDIENTE_COBRO: 'Pendiente de cobro',
  COBRADA: 'Cobrada',
};

export interface Certificacion {
  id: number;
  numero: number;
  tipo: TipoCertificacion;
  fechaEmision: string;
  porcentaje: number | null;
  monto: number;
  nroFactura: string | null;
  estado: EstadoCertificacion;
  fechaCobro: string | null;
  observaciones: string | null;
  // Al cobrar: el monto actualizado por CAC al mes del cobro (queda fijo).
  montoCobrado?: number | null;
  indiceCac?: number | null;
  cacPeriodo?: string | null;
}

// Monto o porcentaje: si viene sólo el porcentaje, el backend calcula el monto sobre el contrato.
export interface CertificacionInput {
  tipo: TipoCertificacion;
  fechaEmision: string;
  porcentaje: number | null;
  monto: number | null;
  nroFactura: string | null;
  estado: EstadoCertificacion;
  fechaCobro: string | null;
  observaciones: string | null;
}

export interface ResumenProyecto {
  id: number;
  nombre: string;
  cliente: string | null;
  tipoCliente: TipoCliente | null;
  tipoObra: TipoObra | null;
  estado: EstadoProyecto;
  fechaInicio: string | null;
  fechaFin: string | null;
  presupuesto: number;
  costoReal: number;
  avancePlan: number;
  avanceReal: number;
  spi: number | null;
  cpi: number | null;
  // null mientras no se fija la línea base.
  desvioDias: number | null;
  certificacion: ResumenCertificacion;
  alertas: Alerta[];
}

export interface TotalesPortafolio {
  proyectos: number;
  enCurso: number;
  presupuesto: number;
  costoReal: number;
  certificado: number;
  cobrado: number;
  pendienteCobro: number;
  saldoPorCertificar: number;
  saldoPorCobrar: number;
  conAlertasCriticas: number;
  spiPromedio: number | null;
}

// Cómo vienen en promedio las obras de un tipo (para cotizar mejor la próxima). Porcentajes:
// + = de más (más días, más caro), − = de menos. null = ninguna obra con datos para calcularlo.
export interface AprendizajeTipoObra {
  tipoObra: TipoObra | null;
  obras: number;
  desvioPlazo: number | null;
  obrasConPlazo: number;
  desvioCosto: number | null;
  obrasConCosto: number;
  rubroMasExcedido: Rubro | null;
  desvioRubro: number | null;
}

// GET /api/portafolio
export interface Portafolio {
  totales: TotalesPortafolio;
  proyectos: ResumenProyecto[];
  anios: number[];
  aprendizaje: AprendizajeTipoObra[];
}

// ── Cobranzas (GET /api/cobranzas) ──

export interface ObraCobranza {
  proyectoId: number;
  nombre: string;
  cliente: string | null;
  tipoCliente: TipoCliente | null;
  estado: EstadoProyecto;
  avanceReal: number;
  terminada: boolean;
  certificacion: ResumenCertificacion;
  // CRITICA = obra terminada con saldo sin certificar (el 15 % que se pierde).
  nivel: NivelAlerta;
  motivo: string;
}

export interface FacturaPendiente {
  proyectoId: number;
  proyecto: string;
  certificacionId: number;
  numero: number;
  tipo: TipoCertificacion;
  fechaEmision: string;
  nroFactura: string | null;
  monto: number;
  dias: number;
  // El monto llevado a hoy con el índice CAC (null si no hay índice) y el mes del índice usado.
  montoActualizado?: number | null;
  cacPeriodo?: string | null;
  // Mes base del CAC con el que se cotizó la obra y de dónde salió.
  cacBase?: string | null;
  origenBase?: string | null;
}

export interface Cobranzas {
  // Todo lo que falta entrar: sin certificar + facturado sin cobrar.
  porCobrar: number;
  facturadoSinCobrar: number;
  sinCertificar: number;
  sinCertificarTerminadas: number;
  obrasTerminadasConSaldo: number;
  obras: ObraCobranza[];
  facturas: FacturaPendiente[];
  // Lo facturado sin cobrar actualizado a hoy por índice CAC (null si no hay índice).
  facturadoSinCobrarCac?: number | null;
}
