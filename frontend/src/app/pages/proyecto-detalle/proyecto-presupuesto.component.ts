import { Component, input } from '@angular/core';
import { PresupuestoDetalle } from '../../core/models/presupuesto.model';
import { fecha, mesAnio } from '../../core/utils/formato';
import { DistribucionRubrosComponent } from '../../shared/presupuesto/distribucion-rubros.component';
import { PresupuestoTablaComponent } from '../../shared/presupuesto/presupuesto-tabla.component';

// Solapa Presupuesto: distribución por rubro y el detalle jerárquico con buscador.
// (El Excel original es del proyecto: se descarga desde el encabezado.)
@Component({
  selector: 'app-proyecto-presupuesto',
  standalone: true,
  imports: [DistribucionRubrosComponent, PresupuestoTablaComponent],
  template: `
    <p class="datos-cotizacion">
      Cotización del {{ fecha(presupuesto().fecha) }}
      @if (presupuesto().plazoDias != null) { · {{ presupuesto().plazoDias }} días de plazo }
      · <strong>Base CAC {{ mesAnio(presupuesto().cacBase ?? presupuesto().fecha) }}</strong>
      <span class="muted">({{ presupuesto().cacBase ? 'indicada en el Excel' : 'el Excel no indica base: se usa la fecha de cotización' }})</span>
    </p>
    <app-distribucion-rubros [totales]="presupuesto().totales" />
    <app-presupuesto-tabla
      titulo="Detalle del presupuesto"
      subtitulo="Tarea › subtarea › armado › ítem"
      [items]="presupuesto().items"
      [totales]="presupuesto().totales"
      [conBuscador]="true"
      [abrir]="abrir()"
    />
  `,
  styles: `
    .datos-cotizacion { margin: 0; }
    :host {
      display: flex;
      flex-direction: column;
      gap: 1rem;
    }
  `,
})
export class ProyectoPresupuestoComponent {
  readonly presupuesto = input.required<PresupuestoDetalle>();
  protected readonly fecha = fecha;
  protected readonly mesAnio = mesAnio;
  readonly abrir = input<string[] | null>(null);
}
