import { Component, ElementRef, input, output, signal, viewChild } from '@angular/core';

// Fecha de la grilla de carga de fechas. Vacía se ve como «—» (igual que las fechas que todavía
// no se cargaron en el resto de la app) y no como un campo con «dd/mm/aaaa»; al hacer clic se
// abre el calendario. No precarga ninguna fecha: si se cierra sin elegir, vuelve a «—».
// min/max limitan el calendario (ej.: el plan, de hoy en adelante; el inicio real, hasta hoy).
@Component({
  selector: 'app-campo-fecha',
  standalone: true,
  template: `
    @if (valor() || abierto()) {
      <input
        #campo
        type="date"
        class="fecha-input"
        [class.fecha-input--real]="real()"
        [value]="valor() ?? ''"
        [min]="min() ?? ''"
        [max]="max() ?? ''"
        [attr.aria-label]="etiqueta()"
        (change)="cambio.emit(campo.value)"
        (blur)="cerrarSiVacio(campo)"
        (keydown.escape)="cerrarSiVacio(campo)"
      />
    } @else {
      <button type="button" class="fecha-vacia" [class.fecha-vacia--real]="real()" [attr.aria-label]="'Cargar ' + etiqueta()" [title]="'Cargar ' + etiqueta()" (click)="abrir()">—</button>
    }
  `,
  styles: `
    .fecha-input {
      font: inherit;
      font-size: var(--texto-secundario);
      border: 1px solid color-mix(in srgb, var(--color-primary) 35%, var(--color-surface));
      border-radius: var(--radius-sm);
      padding: 0.25rem 0.4rem;
      background: var(--color-surface);
      color: var(--color-text);
    }
    .fecha-input--real {
      border-color: color-mix(in srgb, var(--color-success) 45%, var(--color-surface));
    }
    .fecha-vacia {
      font: inherit;
      font-size: var(--texto-secundario);
      min-width: 7.5rem;
      padding: 0.25rem 0.4rem;
      border: 1px dashed color-mix(in srgb, var(--color-primary) 35%, var(--color-surface));
      border-radius: var(--radius-sm);
      background: transparent;
      color: var(--color-text-muted);
      cursor: pointer;
      text-align: center;
    }
    .fecha-vacia--real {
      border-color: color-mix(in srgb, var(--color-success) 45%, var(--color-surface));
    }
    .fecha-vacia:hover,
    .fecha-vacia:focus-visible {
      color: var(--color-text);
      border-style: solid;
    }
  `,
})
export class CampoFechaComponent {
  readonly valor = input<string | null>(null);
  readonly min = input<string | null>(null);
  readonly max = input<string | null>(null);
  readonly etiqueta = input('fecha');
  // Columnas de lo real (verde) en vez del plan (azul).
  readonly real = input(false);
  readonly cambio = output<string>();

  protected readonly abierto = signal(false);
  private readonly campo = viewChild<ElementRef<HTMLInputElement>>('campo');

  protected abrir(): void {
    this.abierto.set(true);
    // Cuando el campo ya está en pantalla: foco y calendario abierto, sin cargarle ninguna fecha.
    setTimeout(() => {
      const el = this.campo()?.nativeElement;
      if (!el) return;
      el.focus();
      try {
        el.showPicker();
      } catch {
        // Navegadores sin showPicker: queda el campo con foco y se elige con el teclado o el ícono.
      }
    });
  }

  protected cerrarSiVacio(el: HTMLInputElement): void {
    if (!el.value) this.abierto.set(false);
  }
}
