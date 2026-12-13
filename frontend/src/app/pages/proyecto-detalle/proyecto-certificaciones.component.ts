import { httpResource } from '@angular/common/http';
import { Component, computed, inject, input, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { PuedeDirective } from '../../core/directives/puede.directive';
import {
  ActualizacionCac,
  Certificacion,
  CertificacionInput,
  ESTADO_CERTIFICACION_LABEL,
  EstadoCertificacion,
  ResumenCertificacion,
  TIPO_CERTIFICACION_LABEL,
  TipoCertificacion,
} from '../../core/models/seguimiento.model';
import { SeguimientoService } from '../../core/services/seguimiento.service';
import { diasEntre, fecha, hoy, mesAnio, numero, pesos } from '../../core/utils/formato';
import { extraerMensajeError } from '../../core/utils/http-error';
import { ConfirmarDialogComponent } from '../../shared/confirmar/confirmar-dialog.component';
import { PaginadorComponent, paginacion } from '../../shared/paginador/paginador.component';
import { SnackbarService } from '../../shared/snackbar/snackbar.service';

// Solapa "Certificaciones": certificar una obra es cobrarla. Se arranca con un anticipo (~30 %),
// se certifican avances cada 2 o 3 meses y se cierra con el final. La barra muestra cuánto del
// contrato está cobrado, pendiente de cobro y sin certificar, para que no quede un saldo olvidado.
@Component({
  selector: 'app-proyecto-certificaciones',
  standalone: true,
  imports: [ReactiveFormsModule, PuedeDirective, ConfirmarDialogComponent, PaginadorComponent],
  template: `
    <div class="seccion-apilada">
      @if (cac.value(); as k) {
        @if (k.disponible) {
          <div class="cartel-cac" role="note">
            <span class="cartel-cac__icono" aria-hidden="true">↻</span>
            <div>
              <strong>Pendientes de cobro actualizados al día de hoy con el índice CAC</strong>
              <p class="cartel-cac__base">Base del presupuesto: <strong>CAC {{ mesAnio(k.periodoBase) }}</strong> · {{ k.origenBase }}</p>
              <p>
                Cada rubro se ajusta con su índice, del CAC de {{ mes(k.periodoBase) }} (base) al de {{ mes(k.periodoActual) }} (último publicado):
              </p>
              <ul class="cartel-cac__series">
                @for (s of k.series; track s.serie) {
                  @if (s.peso > 0) {
                    <li>{{ s.rubros }} ({{ numero(s.peso) }} % del presupuesto) · CAC {{ s.serie.toLowerCase() }} {{ numero(s.indiceBase) }} → {{ numero(s.indiceActual) }}: <strong>+{{ numero(s.variacion) }} %</strong></li>
                  }
                }
              </ul>
              <p>
                Ajuste total ponderado: <strong>+{{ numero(k.variacion) }} %</strong>.
                @if (!k.mesActualPublicado) { El índice de este mes todavía no se publicó: se usa el del mes anterior. }
                Las certificaciones cobradas no se modifican@if (k.anticipoPorcentaje > 0) {; el anticipo del {{ numero(k.anticipoPorcentaje) }} % congela precio y no se actualiza}.
              </p>
            </div>
          </div>
        } @else {
          <div class="cartel-cac cartel-cac--aviso" role="note">
            <span class="cartel-cac__icono" aria-hidden="true">!</span>
            <div><strong>Sin actualización por índice CAC</strong>
              @if (k.periodoBase) { <p class="cartel-cac__base">Base del presupuesto: <strong>CAC {{ mesAnio(k.periodoBase) }}</strong> · {{ k.origenBase }}</p> }
              <p>{{ k.motivo }} Los montos pendientes se muestran sin actualizar.</p></div>
          </div>
        }
      }
      @if (resumen.value(); as r) {
        <div class="kpis">
          <div class="kpi"><div class="kpi__etiqueta">Monto del contrato</div><div class="kpi__valor">{{ r.montoContrato != null ? pesos(r.montoContrato) : '—' }}</div><div class="kpi__nota">Total del presupuesto, sin IVA</div>@if (baseCac(); as b) {<div class="kpi__nota kpi__base">A valores {{ b }}</div>}</div>
          <div class="kpi"><div class="kpi__etiqueta">Certificado</div><div class="kpi__valor">{{ pesos(r.certificado) }}</div><div class="kpi__nota">{{ numero(r.porcentajeCertificado) }} % del contrato</div>@if (baseCac(); as b) {<div class="kpi__nota kpi__base">A valores {{ b }}</div>}</div>
          <div class="kpi kpi--ok"><div class="kpi__etiqueta">Cobrado</div><div class="kpi__valor">{{ pesos(r.cobrado) }}</div><div class="kpi__nota">{{ numero(r.porcentajeCobrado) }} % del contrato</div></div>
          @if (cac.value()?.pendienteActualizado != null && r.pendienteCobro > 0) {
            <div class="kpi kpi--riesgo"><div class="kpi__etiqueta">Pendiente de cobro · hoy (CAC)</div><div class="kpi__valor">{{ pesos(cac.value()!.pendienteActualizado) }}</div><div class="kpi__nota">Actualizado por CAC al {{ mesAnio(cac.value()!.periodoActual) }}</div>@if (baseCac(); as b) {<div class="kpi__nota kpi__base">A valores {{ b }}: {{ pesos(r.pendienteCobro) }}</div>}</div>
          } @else {
            <div class="kpi" [class.kpi--riesgo]="r.pendienteCobro > 0"><div class="kpi__etiqueta">Pendiente de cobro</div><div class="kpi__valor">{{ pesos(r.pendienteCobro) }}</div><div class="kpi__nota">Certificado y no cobrado</div>@if (baseCac(); as b) {<div class="kpi__nota kpi__base">A valores {{ b }}</div>}</div>
          }
          <div class="kpi" [class.kpi--riesgo]="r.saldoPorCertificar > 0"><div class="kpi__etiqueta">Saldo por certificar</div><div class="kpi__valor">{{ pesos(r.saldoPorCertificar) }}</div><div class="kpi__nota">{{ r.diasDesdeUltima != null ? 'Última certificación hace ' + r.diasDesdeUltima + ' días' : 'Sin certificaciones' }}</div>@if (baseCac(); as b) {<div class="kpi__nota kpi__base">A valores {{ b }}</div>}</div>
        </div>
        <section class="panel">
          <h2 class="panel__titulo">Estado de cobro del contrato</h2>
          <div class="cobro" role="img" [attr.aria-label]="textoBarra(r)">
            <div class="cobro__cobrado" [style.width.%]="r.porcentajeCobrado"></div>
            <div class="cobro__pendiente" [style.width.%]="r.porcentajeCertificado - r.porcentajeCobrado"></div>
          </div>
          <div class="leyenda">
            <span><span class="punto punto--cobrado"></span>Cobrado {{ numero(r.porcentajeCobrado) }} %</span>
            <span><span class="punto punto--pendiente"></span>Pendiente de cobro {{ numero(r.porcentajeCertificado - r.porcentajeCobrado) }} %</span>
            <span><span class="punto"></span>Sin certificar {{ numero(100 - r.porcentajeCertificado) }} %</span>
          </div>
        </section>
      }

      <section class="panel panel--tabla">
        <div class="panel__cabecera">
          <div>
            <h2 class="panel__titulo">Certificaciones</h2>
            <div class="panel__subtitulo">Anticipo, certificados de avance y certificado final</div>
          </div>
          <div class="barra-acciones">
            <button type="button" class="btn-chico" [disabled]="descargando()" (click)="descargarExcel()">{{ descargando() ? 'Descargando…' : 'Descargar Excel' }}</button>
            <button type="button" class="btn-chico" [disabled]="descargandoPdf()" (click)="descargarPdf()">{{ descargandoPdf() ? 'Descargando…' : 'PDF' }}</button>
            <button type="button" class="btn btn--primary boton" *puede="'proyectos:editar'" (click)="abrir(null)">Nueva certificación</button>
          </div>
        </div>
        <div class="scroll">
          <table class="tabla-seguimiento">
            <thead><tr><th>N°</th><th>Tipo</th><th>Emisión</th><th>Factura</th><th class="num">%</th><th class="num">Monto original</th><th class="num">Con índice CAC</th><th>Estado</th><th></th></tr></thead>
            <tbody>
              @for (c of certificaciones.pagina().items; track c.id) {
                <tr>
                  <td>{{ c.numero }}</td>
                  <td>{{ tipoLabel[c.tipo] }}</td>
                  <td>{{ fecha(c.fechaEmision) }}</td>
                  <td class="muted">{{ c.nroFactura ?? '—' }}</td>
                  <td class="num">{{ c.porcentaje != null ? numero(c.porcentaje) + ' %' : '—' }}</td>
                  <td class="num">
                    <span>{{ pesos(c.monto) }}</span>
                    @if (baseCac(); as b) { <span class="nota-cac nota-cac--gris">{{ b }}</span> }
                  </td>
                  <td class="num">
                    @if (c.estado === 'COBRADA') {
                      @if (c.tipo === 'ANTICIPO') {
                        <span class="muted">{{ pesos(c.montoCobrado ?? c.monto) }}</span>
                        <span class="nota-cac nota-cac--gris">Anticipo: precio congelado</span>
                      } @else if (c.montoCobrado != null && c.cacPeriodo) {
                        <span class="monto-cac">{{ pesos(c.montoCobrado) }}</span>
                        <span class="nota-cac">Cobrado · CAC {{ mesAnio(cac.value()?.periodoBase) }} → {{ mesAnio(c.cacPeriodo) }}</span>
                      } @else {
                        <span class="muted">{{ pesos(c.montoCobrado ?? c.monto) }}</span>
                        <span class="nota-cac nota-cac--gris">Cobrado sin actualizar</span>
                      }
                    } @else if (c.tipo === 'ANTICIPO') {
                      <span class="muted">{{ pesos(c.monto) }}</span>
                      <span class="nota-cac nota-cac--gris">Anticipo: precio congelado</span>
                    } @else if (actualizada(c.id); as a) {
                      <span class="monto-cac">{{ pesos(a) }}</span>
                      <span class="nota-cac">Hoy · CAC {{ mesAnio(cac.value()?.periodoBase) }} → {{ mesAnio(cac.value()?.periodoActual) }}</span>
                    } @else {
                      <span class="muted">—</span>
                      <span class="nota-cac nota-cac--gris">Índice CAC no disponible</span>
                    }
                  </td>
                  <td>
                    @if (c.estado === 'COBRADA') {
                      <span class="badge badge--ok">Cobrada el {{ fecha(c.fechaCobro) }}</span>
                    } @else {
                      <span class="badge" [class]="diasSinCobrar(c) > 60 ? 'badge badge--critico' : 'badge badge--riesgo'">Pendiente · {{ diasSinCobrar(c) }} días</span>
                    }
                  </td>
                  <td class="table__actions">
                    <ng-container *puede="'proyectos:editar'">
                      @if (c.estado !== 'COBRADA') {
                        <button type="button" class="btn-chico" (click)="cobrar(c)">Registrar cobro</button>
                      }
                      <button type="button" class="icon-btn icon-btn--edit" (click)="abrir(c)" aria-label="Editar certificación">✎</button>
                      <button type="button" class="icon-btn icon-btn--danger" (click)="eliminando.set(c)" aria-label="Eliminar certificación">✕</button>
                    </ng-container>
                  </td>
                </tr>
              } @empty {
                <tr><td colspan="9" class="muted">Sin certificaciones. La obra normalmente arranca con un anticipo del 30 %.</td></tr>
              }
            </tbody>
          </table>
        </div>
        @if (lista.value().length) {
          <app-paginador [pagina]="certificaciones.pagina()" (cambiar)="certificaciones.actual.set($event)" />
        }
      </section>
    </div>

    @if (editando() !== undefined) {
      <button type="button" class="backdrop" aria-label="Cerrar" (click)="editando.set(undefined)"></button>
      <div class="dialog" role="dialog" aria-modal="true">
        <h2>{{ editando() ? 'Editar certificación N° ' + editando()!.numero : 'Nueva certificación' }}</h2>
        <form [formGroup]="form" (ngSubmit)="guardar()" novalidate>
          @if (error()) { <p class="error" role="alert">{{ error() }}</p> }
          <div class="field-row">
            <label class="field"><span>Tipo</span>
              <select formControlName="tipo">
                @for (t of tipos; track t) { <option [value]="t">{{ tipoLabel[t] }}</option> }
              </select>
            </label>
            <label class="field"><span>Fecha de emisión</span><input type="date" formControlName="fechaEmision" [max]="hoyIso" /></label>
          </div>
          <div class="field-row">
            <label class="field"><span>% del contrato</span><input type="number" min="0" max="100" step="0.5" formControlName="porcentaje" /></label>
            <label class="field"><span>Monto sin IVA ($)</span><input type="number" min="0" step="0.01" formControlName="monto" /></label>
          </div>
          <small class="field__hint">Si cargás sólo el porcentaje, el monto se calcula sobre el contrato.
            @if (saldoDisponible() != null) { Saldo por certificar: <strong>{{ pesos(saldoDisponible()!) }}</strong>. }
          </small>
          @if (form.controls.tipo.value !== 'ANTICIPO' && anticipo() > 0) {
            <label class="field"><span>Valor del ítem en el presupuesto ($) · opcional</span>
              <input type="number" min="0" step="0.01" formControlName="valorItem" (input)="aplicarValorItem()" placeholder="Ej.: 30000" />
            </label>
            <small class="field__hint">Se descuenta el anticipo del {{ numero(anticipo()) }} % (ya cobrado a precio congelado) y el resto queda como monto a certificar.</small>
          }
          @if (vistaPrevia(); as p) {
            <p class="vista-cac">Hoy, con el índice CAC (+{{ numero(p.variacion) }} %), se cobrarían <strong>{{ pesos(p.monto) }}</strong>.</p>
          }
          <div class="field-row">
            <label class="field"><span>N° de factura</span><input type="text" formControlName="nroFactura" maxlength="50" /></label>
            <label class="field"><span>Estado</span>
              <select formControlName="estado">
                @for (e of estados; track e) { <option [value]="e">{{ estadoLabel[e] }}</option> }
              </select>
            </label>
          </div>
          @if (form.controls.estado.value === 'COBRADA') {
            <label class="field"><span>Fecha de cobro</span><input type="date" formControlName="fechaCobro" [min]="form.controls.fechaEmision.value || null" [max]="hoyIso" /></label>
          }
          <label class="field"><span>Observaciones</span><input type="text" formControlName="observaciones" maxlength="500" placeholder="Ej.: 200 m de zanjeo" /></label>
          <div class="dialog__actions">
            <button type="button" class="btn btn--ghost" (click)="editando.set(undefined)">Cancelar</button>
            <button type="submit" class="btn btn--primary" [disabled]="guardando()">{{ guardando() ? 'Guardando…' : 'Guardar' }}</button>
          </div>
        </form>
      </div>
    }

    @if (eliminando(); as c) {
      <app-confirmar-dialog titulo="Eliminar certificación" pregunta="¿Desea eliminar la certificación" [nombre]="'N° ' + c.numero"
        [procesando]="guardando()" (confirmar)="eliminar(c)" (cancelar)="eliminando.set(null)" />
    }
  `,
  styles: `
    .cobro { display: flex; height: 16px; border-radius: 999px; overflow: hidden; background: var(--color-border); gap: 2px; }
    .cobro__cobrado { background: var(--color-success); }
    .cobro__pendiente { background: var(--color-accent); }
    .leyenda { display: flex; gap: 1.25rem; flex-wrap: wrap; margin-top: 0.6rem; font-size: var(--texto-secundario); color: var(--color-text-muted); }
    .leyenda > span { display: inline-flex; align-items: center; gap: 0.4rem; }
    .punto { width: 10px; height: 10px; border-radius: 3px; background: var(--color-border); }
    .punto--cobrado { background: var(--color-success); }
    .punto--pendiente { background: var(--color-accent); }
    .boton { font-size: var(--texto-secundario); padding: 0.45rem 0.9rem; }
    .barra-acciones { display: flex; gap: 0.5rem; flex-wrap: wrap; }
    .table__actions .btn-chico { margin-right: 0.25rem; }
    .cartel-cac { display: flex; gap: 0.75rem; align-items: flex-start; padding: 0.8rem 1rem; border-radius: 12px;
      border: 1px solid color-mix(in srgb, var(--color-primary) 30%, var(--color-surface));
      background: color-mix(in srgb, var(--color-primary) 8%, var(--color-surface)); color: var(--color-text); font-size: var(--texto-cuerpo); }
    .cartel-cac p { margin: 0.2rem 0 0; }
    .cartel-cac__base { font-size: 0.95em; }
    .kpi__base { margin-top: 0.1rem; }
    .cartel-cac__series { margin: 0.25rem 0 0; padding-left: 1.1rem; }
    .cartel-cac strong { color: var(--color-ink); }
    .cartel-cac__icono { display: inline-grid; place-items: center; flex: none; width: 1.8rem; height: 1.8rem; border-radius: 999px;
      background: var(--color-primary); color: #fff; font-weight: 700; }
    .cartel-cac--aviso { border-color: color-mix(in srgb, var(--color-accent) 35%, var(--color-surface));
      background: color-mix(in srgb, var(--color-accent) 9%, var(--color-surface)); }
    .cartel-cac--aviso .cartel-cac__icono { background: var(--color-accent); }
    .vista-cac { margin: 0.25rem 0 0.5rem; padding: 0.5rem 0.75rem; border-radius: 8px; font-size: var(--texto-secundario);
      background: color-mix(in srgb, var(--color-primary) 8%, var(--color-surface)); }
  `,
})
export class ProyectoCertificacionesComponent {
  private readonly seguimiento = inject(SeguimientoService);
  private readonly snackbar = inject(SnackbarService);
  private readonly fb = inject(FormBuilder);

  readonly proyectoId = input.required<number>();
  // Para el nombre del archivo de Excel y de PDF.
  readonly nombreProyecto = input('');

  protected readonly descargando = signal(false);
  protected readonly descargandoPdf = signal(false);

  descargarExcel(): void {
    this.descargando.set(true);
    this.seguimiento.descargarCertificaciones(this.proyectoId(), this.nombreProyecto()).subscribe({
      next: () => this.descargando.set(false),
      error: () => {
        this.descargando.set(false);
        this.snackbar.mostrar('No se pudo descargar el Excel.', 'error');
      },
    });
  }

  descargarPdf(): void {
    this.descargandoPdf.set(true);
    this.seguimiento.descargarCertificacionesPdf(this.proyectoId(), this.nombreProyecto()).subscribe({
      next: () => this.descargandoPdf.set(false),
      error: () => {
        this.descargandoPdf.set(false);
        this.snackbar.mostrar('No se pudo descargar el PDF.', 'error');
      },
    });
  }

  protected readonly lista = httpResource<Certificacion[]>(() => `/api/proyectos/${this.proyectoId()}/certificaciones`, { defaultValue: [] });
  protected readonly certificaciones = paginacion(() => this.lista.value());
  protected readonly resumen = httpResource<ResumenCertificacion>(() => `/api/proyectos/${this.proyectoId()}/certificaciones/resumen`);
  // Lo pendiente de cobro llevado a hoy con el índice CAC.
  protected readonly cac = httpResource<ActualizacionCac>(() => `/api/proyectos/${this.proyectoId()}/certificaciones/actualizacion-cac`);
  private readonly actualizadas = computed(
    () => new Map((this.cac.value()?.certificaciones ?? []).map((c) => [c.certificacionId, c.montoActualizado])),
  );
  // "Base CAC 11/2025": a qué valores están los montos del presupuesto (sin actualizar).
  protected readonly baseCac = computed(() => {
    const base = this.cac.value()?.periodoBase;
    return base ? 'Base CAC ' + mesAnio(base) : null;
  });
  protected readonly anticipo = computed(() => this.cac.value()?.anticipoPorcentaje ?? 0);

  actualizada(id: number): number | null {
    return this.actualizadas().get(id) ?? null;
  }

  // "octubre de 2026" / "oct 2026" a partir del día 1 del mes (yyyy-mm-dd).
  mes(iso: string | null | undefined): string {
    return iso ? new Date(iso + 'T00:00:00').toLocaleDateString('es-AR', { month: 'long', year: 'numeric' }) : '—';
  }

  // Valor del ítem según el presupuesto -> monto a certificar: se descuenta la parte ya cobrada
  // con el anticipo (que congeló precio). Ej.: ítem $30, anticipo 30 % -> $21.
  aplicarValorItem(): void {
    const valor = Number(this.form.controls.valorItem.value);
    if (!valor || valor <= 0) return;
    const neto = Math.round(valor * (1 - this.anticipo() / 100) * 100) / 100;
    this.form.patchValue({ monto: neto, porcentaje: null });
  }

  // Lo que se cobraría hoy con el CAC, para la certificación que se está cargando (si queda pendiente).
  vistaPrevia(): { monto: number; variacion: number } | null {
    const k = this.cac.value();
    const monto = Number(this.form.controls.monto.value);
    // El anticipo congela precio: no se actualiza.
    if (!k?.disponible || !k.factor || !monto || this.form.controls.estado.value === 'COBRADA'
      || this.form.controls.tipo.value === 'ANTICIPO') return null;
    const factor = Math.max(k.factor, 1);
    return { monto: Math.round(monto * factor * 100) / 100, variacion: k.variacion };
  }

  protected readonly pesos = pesos;
  protected readonly numero = numero;
  protected readonly fecha = fecha;
  protected readonly mesAnio = mesAnio;
  protected readonly tipoLabel = TIPO_CERTIFICACION_LABEL;
  protected readonly estadoLabel = ESTADO_CERTIFICACION_LABEL;
  protected readonly tipos = Object.keys(TIPO_CERTIFICACION_LABEL) as TipoCertificacion[];
  protected readonly estados = Object.keys(ESTADO_CERTIFICACION_LABEL) as EstadoCertificacion[];

  protected readonly editando = signal<Certificacion | null | undefined>(undefined);
  protected readonly eliminando = signal<Certificacion | null>(null);
  protected readonly guardando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly form = this.fb.group({
    tipo: ['AVANCE' as TipoCertificacion],
    fechaEmision: [''],
    porcentaje: [null as number | null],
    monto: [null as number | null],
    valorItem: [null as number | null],
    nroFactura: [''],
    estado: ['PENDIENTE_COBRO' as EstadoCertificacion],
    fechaCobro: [''],
    observaciones: [''],
  });

  private readonly sinCertificaciones = computed(() => this.lista.value().length === 0);

  diasSinCobrar(c: Certificacion): number {
    return diasEntre(c.fechaEmision, hoy());
  }

  textoBarra(r: ResumenCertificacion): string {
    return `Cobrado ${numero(r.porcentajeCobrado)} %, certificado ${numero(r.porcentajeCertificado)} % del contrato`;
  }

  // La primera certificación se propone como anticipo del 30 %.
  abrir(c: Certificacion | null): void {
    this.form.reset(c
      ? { tipo: c.tipo, fechaEmision: c.fechaEmision, porcentaje: c.porcentaje, monto: c.monto, valorItem: null, nroFactura: c.nroFactura ?? '',
          estado: c.estado, fechaCobro: c.fechaCobro ?? '', observaciones: c.observaciones ?? '' }
      : { tipo: this.sinCertificaciones() ? 'ANTICIPO' : 'AVANCE', fechaEmision: hoy(), porcentaje: this.sinCertificaciones() ? 30 : null,
          monto: null, valorItem: null, nroFactura: '', estado: 'PENDIENTE_COBRO', fechaCobro: '', observaciones: '' });
    this.error.set(null);
    this.editando.set(c);
  }

  protected readonly hoyIso = hoy();

  // Lo que queda por certificar del contrato; al editar, cuenta también el monto de la que se edita.
  protected readonly saldoDisponible = computed(() => {
    const r = this.resumen.value();
    if (!r || r.montoContrato == null) return null;
    return r.saldoPorCertificar + (this.editando()?.monto ?? 0);
  });

  // Mismas reglas que el back, para avisar antes de enviar.
  private errorDeForm(): string | null {
    const v = this.form.getRawValue();
    const actual = this.editando();
    const monto = v.monto != null && String(v.monto) !== '' ? Number(v.monto) : null;
    const porcentaje = v.porcentaje != null && String(v.porcentaje) !== '' ? Number(v.porcentaje) : null;
    if (monto == null && porcentaje == null) return 'Cargá el monto o el porcentaje del contrato.';
    if (monto != null && !(monto > 0)) return 'El monto tiene que ser mayor a cero.';
    if (porcentaje != null && !(porcentaje > 0 && porcentaje <= 100)) return 'El porcentaje tiene que ser mayor a 0 y hasta 100 %.';
    const contrato = this.resumen.value()?.montoContrato ?? null;
    const montoFinal = monto ?? (contrato != null && porcentaje != null ? (contrato * porcentaje) / 100 : null);
    const saldo = this.saldoDisponible();
    if (montoFinal != null && saldo != null && montoFinal - saldo > 0.005)
      return `Con este monto se certificaría más que el contrato: el saldo por certificar es ${pesos(Math.max(saldo, 0))}.`;
    const otras = this.lista.value().filter((c) => c.id !== actual?.id);
    if (v.tipo === 'ANTICIPO' && otras.some((c) => c.tipo === 'ANTICIPO')) return 'La obra ya tiene un anticipo: cargá esta como certificación de avance.';
    if (v.tipo === 'FINAL' && otras.some((c) => c.tipo === 'FINAL')) return 'La obra ya tiene un certificado final.';
    if (!v.fechaEmision) return 'La fecha de emisión es obligatoria.';
    if (v.fechaEmision > this.hoyIso) return 'La fecha de emisión no puede ser futura.';
    if (v.estado === 'COBRADA' && v.fechaCobro) {
      if (v.fechaCobro < v.fechaEmision) return 'El cobro no puede ser anterior a la emisión.';
      if (v.fechaCobro > this.hoyIso) return 'La fecha de cobro no puede ser futura.';
    }
    if ((v.nroFactura ?? '').length > 50) return 'El N° de factura puede tener hasta 50 caracteres.';
    if ((v.observaciones ?? '').length > 500) return 'Las observaciones pueden tener hasta 500 caracteres.';
    return null;
  }

  guardar(): void {
    const error = this.errorDeForm();
    if (error) {
      this.error.set(error);
      return;
    }
    const v = this.form.getRawValue();
    const actual = this.editando();
    // Al editar, si cambió el porcentaje y no el monto, se recalcula el monto.
    const porcentajeCambio = actual != null && v.porcentaje !== actual.porcentaje && Number(v.monto) === actual.monto;
    const datos: CertificacionInput = {
      tipo: v.tipo ?? 'AVANCE',
      fechaEmision: v.fechaEmision || hoy(),
      porcentaje: v.porcentaje != null && String(v.porcentaje) !== '' ? Number(v.porcentaje) : null,
      monto: v.monto != null && String(v.monto) !== '' && !porcentajeCambio ? Number(v.monto) : null,
      nroFactura: v.nroFactura || null,
      estado: v.estado ?? 'PENDIENTE_COBRO',
      fechaCobro: v.estado === 'COBRADA' ? v.fechaCobro || null : null,
      observaciones: v.observaciones || null,
    };
    const pedido = actual
      ? this.seguimiento.actualizarCertificacion(this.proyectoId(), actual.id, datos)
      : this.seguimiento.crearCertificacion(this.proyectoId(), datos);
    this.guardando.set(true);
    pedido.subscribe({
      next: () => this.listo('Certificación guardada.'),
      error: (err) => {
        this.guardando.set(false);
        this.error.set(extraerMensajeError(err, 'No se pudo guardar la certificación.'));
      },
    });
  }

  cobrar(c: Certificacion): void {
    this.seguimiento.registrarCobro(this.proyectoId(), c.id, hoy()).subscribe({
      next: () => this.listo(`Cobro de la certificación N° ${c.numero} registrado.`),
      error: (err) => this.snackbar.mostrar(extraerMensajeError(err, 'No se pudo registrar el cobro.'), 'error'),
    });
  }

  eliminar(c: Certificacion): void {
    this.guardando.set(true);
    this.seguimiento.eliminarCertificacion(this.proyectoId(), c.id).subscribe({
      next: () => this.listo('Certificación eliminada.'),
      error: (err) => {
        this.guardando.set(false);
        this.eliminando.set(null);
        this.snackbar.mostrar(extraerMensajeError(err, 'No se pudo eliminar la certificación.'), 'error');
      },
    });
  }

  private listo(mensaje: string): void {
    this.guardando.set(false);
    this.editando.set(undefined);
    this.eliminando.set(null);
    this.lista.reload();
    this.resumen.reload();
    this.cac.reload();
    this.snackbar.mostrar(mensaje);
  }
}
