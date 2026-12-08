import { Component, inject } from '@angular/core';
import { SnackbarService } from './snackbar.service';

@Component({
  selector: 'app-snackbar',
  standalone: true,
  template: `
    @if (snackbar.aviso(); as aviso) {
      <div class="snackbar" [class.snackbar--error]="aviso.tipo === 'error'" [attr.role]="aviso.tipo === 'error' ? 'alert' : 'status'" aria-live="polite">
        <span class="snackbar__icono" aria-hidden="true">{{ aviso.tipo === 'error' ? '!' : '✓' }}</span>
        <span>{{ aviso.mensaje }}</span>
      </div>
    }
  `,
  styles: `
    /* Tarjeta con los colores del tema (se lee igual en claro y en oscuro) y una franja del color
       del aviso: verde si salió bien, rojo si falló. */
    .snackbar {
      --c: var(--color-success);
      position: fixed;
      left: 50%;
      bottom: 1.5rem;
      transform: translateX(-50%);
      z-index: 20;
      display: flex;
      align-items: center;
      gap: 0.7rem;
      max-width: min(32rem, 92vw);
      padding: 0.8rem 1.2rem 0.8rem 1rem;
      border: 1px solid color-mix(in srgb, var(--c) 35%, var(--color-border));
      border-left: 4px solid var(--c);
      border-radius: var(--radius-sm);
      background: color-mix(in srgb, var(--c) 7%, var(--color-surface));
      color: var(--color-ink);
      font-size: var(--texto-cuerpo);
      font-weight: 500;
      line-height: 1.35;
      box-shadow: 0 10px 30px rgba(0, 0, 0, 0.25);
      animation: entrar 0.2s ease-out;
    }
    .snackbar--error {
      --c: var(--color-danger);
    }
    .snackbar__icono {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      width: 1.4rem;
      height: 1.4rem;
      border-radius: 999px;
      background: var(--c);
      color: #fff;
      font-weight: 800;
      font-size: var(--texto-chico);
      flex-shrink: 0;
    }
    @keyframes entrar {
      from {
        opacity: 0;
        transform: translate(-50%, 0.5rem);
      }
    }
  `,
})
export class SnackbarComponent {
  protected readonly snackbar = inject(SnackbarService);
}
