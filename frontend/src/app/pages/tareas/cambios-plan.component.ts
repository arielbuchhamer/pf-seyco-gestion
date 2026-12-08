import { Component, computed, input, output } from '@angular/core';
import { CambioPlan } from '../../core/models/proyecto.model';
import { fechaCorta } from '../../core/utils/formato';

// Historial del plan (diálogo de la Carga de fechas): cada cambio de fechas plan hecho con la
// línea base fijada, del más nuevo al más viejo. Se abre desde el botón de una fila: muestra los
// de esa tarea y, si tiene subtareas, los de ellas (con la columna Tarea para distinguirlas).
@Component({
  selector: 'app-cambios-plan',
  standalone: true,
  template: `
    <button type="button" class="backdrop" aria-label="Cerrar" (click)="cerrar.emit()"></button>
    <div class="dialog historial" role="dialog" aria-modal="true" aria-labelledby="cambios-titulo">
      <h2 id="cambios-titulo">Historial del plan · {{ titulo() }}</h2>
      <p class="intro">Cambios de fechas plan hechos después de fijar la línea base.</p>
      @if (visibles().length) {
        <div class="scroll">
          <table class="cambios">
            <thead>
              <tr>
                <th>Fecha</th>
                @if (variasTareas()) {
                  <th>Tarea</th>
                }
                <th>Antes</th>
                <th>Después</th>
                <th>Usuario</th>
              </tr>
            </thead>
            <tbody>
              @for (c of visibles(); track $index) {
                <tr>
                  <td class="nowrap">{{ fechaHoraLocal(c.fechaHora) }}</td>
                  @if (variasTareas()) {
                    <td>{{ c.numero }} {{ c.nombre }}</td>
                  }
                  <td class="nowrap muted">{{ fechaCorta(c.inicioAntes) }} → {{ fechaCorta(c.finAntes) }}</td>
                  <td class="nowrap">{{ fechaCorta(c.inicio) }} → {{ fechaCorta(c.fin) }}</td>
                  <td class="muted">{{ c.usuario ?? '—' }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      } @else {
        <p class="muted">Sin cambios: el plan sigue como se fijó.</p>
      }
      <div class="dialog__actions">
        <button type="button" class="btn btn--primary" (click)="cerrar.emit()">Cerrar</button>
      </div>
    </div>
  `,
  styles: `
    .historial { width: min(44rem, 94vw); }
    .intro { margin: -0.5rem 0 1rem; color: var(--color-text-muted); font-size: var(--texto-secundario); }
    .scroll { overflow-x: auto; }
    .cambios { width: 100%; border-collapse: collapse; font-size: var(--texto-cuerpo); }
    .cambios th, .cambios td { text-align: left; padding: 0.45rem 0.6rem; border-top: 1px solid var(--color-border); }
    .cambios th { border-top: 0; color: var(--color-text-muted); font-size: var(--texto-chico); text-transform: uppercase; }
    .nowrap { white-space: nowrap; }
    .muted { color: var(--color-text-muted); }
  `,
})
export class CambiosPlanComponent {
  readonly cambios = input.required<CambioPlan[]>();
  readonly tareas = input.required<number[]>();
  readonly titulo = input.required<string>();
  readonly cerrar = output<void>();

  protected readonly fechaCorta = fechaCorta;

  // El back guarda la hora en UTC (-Duser.timezone=UTC): se muestra en la hora local.
  protected fechaHoraLocal(iso: string): string {
    const d = new Date(iso.slice(0, 19) + 'Z');
    return d.toLocaleString('es-AR', { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit', hour12: false });
  }

  protected readonly visibles = computed(() => this.cambios().filter((c) => this.tareas().includes(c.tareaId)));
  protected readonly variasTareas = computed(() => new Set(this.visibles().map((c) => c.tareaId)).size > 1);
}
