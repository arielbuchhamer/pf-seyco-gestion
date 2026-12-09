import { httpResource } from '@angular/common/http';
import { Component, computed, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { PuedeDirective } from '../../core/directives/puede.directive';
import { NodoPresupuesto, PresupuestoDetalle } from '../../core/models/presupuesto.model';
import { Tarea, TareaInput } from '../../core/models/tarea.model';
import { Usuario, nombreCompleto } from '../../core/models/usuario.model';
import { AuthService } from '../../core/services/auth.service';
import { TareaService } from '../../core/services/tarea.service';
import { fechaCorta, hoy, pesos } from '../../core/utils/formato';
import { extraerMensajeError } from '../../core/utils/http-error';
import { ConfirmarDialogComponent } from '../../shared/confirmar/confirmar-dialog.component';
import { SnackbarService } from '../../shared/snackbar/snackbar.service';
import { ESTADO_TAREA_LABEL } from '../../core/models/tarea.model';

interface FilaTarea {
  tarea: Tarea;
  subtarea: boolean;
  hijos: number;
  completadas: number;
  abierta: boolean;
  monto: number | null;
}

// Solapa Tareas: el árbol tarea › subtarea. El avance de una tarea es cuántas de sus subtareas están
// completadas (el estado sale del % de avance que se carga en Carga de fechas). Las tareas vienen
// del Excel; se puede agregar una tarea principal o una subtarea, y editar o eliminar cualquiera
// (eliminar pide confirmación y no se permite si la tarea ya tiene avance).
@Component({
  selector: 'app-proyecto-tareas',
  standalone: true,
  imports: [ReactiveFormsModule, PuedeDirective, ConfirmarDialogComponent],
  templateUrl: './proyecto-tareas.component.html',
  styleUrl: './proyecto-tareas.component.css',
})
export class ProyectoTareasComponent {
  private readonly tareaService = inject(TareaService);
  private readonly fb = inject(FormBuilder);
  private readonly auth = inject(AuthService);
  private readonly snackbar = inject(SnackbarService);
  protected readonly estadoLabel = ESTADO_TAREA_LABEL;

  readonly proyectoId = input.required<number>();
  readonly tareas = input.required<Tarea[]>();
  readonly presupuesto = input<PresupuestoDetalle | null>(null);
  // Con la línea base fijada, el plan de una tarea que ya empezó no se edita.
  readonly lineaBase = input(false);
  // Número de capítulo/grupo a abrir en la solapa Presupuesto (clic en el monto).
  readonly verPresupuesto = output<string[]>();
  readonly cambio = output<void>();

  protected readonly pesos = pesos;
  protected readonly fechaCorta = fechaCorta;
  protected readonly nombreCompleto = nombreCompleto;

  protected readonly cerradas = signal<Set<number>>(new Set());

  private readonly hijosPorPadre = computed(() => {
    const mapa = new Map<number, Tarea[]>();
    for (const t of this.tareas()) {
      if (t.padreId != null) mapa.set(t.padreId, [...(mapa.get(t.padreId) ?? []), t]);
    }
    mapa.forEach((hijas) => hijas.sort(ordenar));
    return mapa;
  });

  // Nodo del presupuesto de cada tarea (capítulo o grupo) y el camino de números para abrirlo.
  private readonly presupuestoPorTarea = computed(() => {
    const mapa = new Map<number, { total: number; camino: string[] }>();
    const recorrer = (nodo: NodoPresupuesto, camino: string[]): void => {
      const propio = [...camino, nodo.numero];
      if (nodo.tareaId != null) mapa.set(nodo.tareaId, { total: nodo.total, camino: propio });
      nodo.hijos.forEach((h) => recorrer(h, propio));
    };
    this.presupuesto()?.items.forEach((n) => recorrer(n, []));
    return mapa;
  });

  protected readonly filas = computed<FilaTarea[]>(() => {
    const hijos = this.hijosPorPadre();
    const cerradas = this.cerradas();
    const montos = this.presupuestoPorTarea();
    const filas: FilaTarea[] = [];
    const raices = this.tareas().filter((t) => t.padreId == null).sort(ordenar);
    for (const tarea of raices) {
      const subtareas = hijos.get(tarea.id) ?? [];
      const abierta = !cerradas.has(tarea.id);
      filas.push({
        tarea,
        subtarea: false,
        hijos: subtareas.length,
        completadas: subtareas.filter((s) => s.estado === 'COMPLETADA').length,
        abierta,
        monto: montos.get(tarea.id)?.total ?? null,
      });
      if (abierta) {
        for (const sub of subtareas) {
          filas.push({ tarea: sub, subtarea: true, hijos: 0, completadas: 0, abierta: false, monto: montos.get(sub.id)?.total ?? null });
        }
      }
    }
    return filas;
  });

  alternar(tareaId: number): void {
    this.cerradas.update((actual) => {
      const nuevo = new Set(actual);
      if (nuevo.has(tareaId)) nuevo.delete(tareaId);
      else nuevo.add(tareaId);
      return nuevo;
    });
  }

  expandirTodo(): void {
    this.cerradas.set(new Set());
  }

  contraerTodo(): void {
    this.cerradas.set(new Set(this.tareas().filter((t) => this.hijosPorPadre().has(t.id)).map((t) => t.id)));
  }

  irAlPresupuesto(tareaId: number): void {
    const nodo = this.presupuestoPorTarea().get(tareaId);
    if (nodo) this.verPresupuesto.emit(nodo.camino);
  }

  // ── Nueva tarea / editar tarea ──
  protected readonly usuariosResource = httpResource<Usuario[]>(
    () => (this.auth.puede('usuarios', 'leer') ? '/api/usuarios' : undefined),
    { defaultValue: [] },
  );
  protected readonly mostrarForm = signal(false);
  protected readonly guardando = signal(false);
  protected readonly errorForm = signal<string | null>(null);
  // null = alta; una tarea = edición de esa tarea.
  protected readonly editando = signal<Tarea | null>(null);
  protected readonly hoy = hoy();
  // Tareas principales: opciones de "¿Dónde va?" (subtarea de cuál).
  protected readonly principales = computed(() => this.tareas().filter((t) => t.padreId == null).sort(ordenar));

  protected readonly form = this.fb.nonNullable.group({
    padreId: [''],
    nombre: ['', [Validators.required, Validators.maxLength(150)]],
    descripcion: ['', [Validators.maxLength(1000)]],
    fechaInicio: [''],
    fechaFin: [''],
    prioridad: ['MEDIA'],
    responsableId: [''],
  });

  // Las fechas plan de una tarea con subtareas salen de ellas, y con la línea base fijada no se
  // mueve el plan de una tarea que ya empezó: en esos casos las fechas no se editan acá.
  protected readonly fechasBloqueadas = computed(() => {
    const t = this.editando();
    if (!t) return null;
    if (this.hijosPorPadre().has(t.id)) return 'Las fechas salen de sus subtareas.';
    if (this.lineaBase() && (t.fechaInicioReal || t.fechaFinReal || t.avance != null)) return 'Ya empezó: su plan no se cambia.';
    return null;
  });

  abrirNuevaTarea(padreId: number | null = null): void {
    this.editando.set(null);
    this.form.reset({ padreId: padreId ? String(padreId) : '', nombre: '', descripcion: '', fechaInicio: '', fechaFin: '', prioridad: 'MEDIA', responsableId: '' });
    this.errorForm.set(null);
    this.mostrarForm.set(true);
  }

  abrirEditar(tarea: Tarea): void {
    this.editando.set(tarea);
    this.form.reset({
      padreId: tarea.padreId ? String(tarea.padreId) : '',
      nombre: tarea.nombre,
      descripcion: tarea.descripcion ?? '',
      fechaInicio: tarea.fechaInicio ?? '',
      fechaFin: tarea.fechaFin ?? '',
      prioridad: tarea.prioridad ?? 'MEDIA',
      responsableId: tarea.responsable ? String(tarea.responsable.id) : '',
    });
    this.errorForm.set(null);
    this.mostrarForm.set(true);
  }

  // Mismas reglas que el back, para avisar antes de enviar.
  private validar(): string | null {
    const c = this.form.controls;
    if (c.nombre.hasError('required') || !c.nombre.value.trim()) return 'El nombre es obligatorio.';
    if (c.nombre.hasError('maxlength')) return 'El nombre puede tener hasta 150 caracteres.';
    if (c.descripcion.hasError('maxlength')) return 'La descripción puede tener hasta 1000 caracteres.';
    if (this.fechasBloqueadas()) return null;
    const actual = this.editando();
    const { fechaInicio, fechaFin } = this.form.getRawValue();
    if (fechaInicio && fechaInicio !== (actual?.fechaInicio ?? '') && fechaInicio < this.hoy) return 'El inicio plan no puede ser anterior a hoy.';
    if (fechaFin && fechaFin !== (actual?.fechaFin ?? '') && fechaFin < this.hoy) return 'El fin plan no puede ser anterior a hoy.';
    if (fechaInicio && fechaFin && fechaFin < fechaInicio) return 'El fin plan no puede ser anterior al inicio.';
    if (this.lineaBase() && (!fechaInicio || !fechaFin) && !(actual && this.hijosPorPadre().has(actual.id)))
      return 'Con la línea base fijada, cargá el inicio y el fin plan.';
    return null;
  }

  guardarTarea(): void {
    this.form.markAllAsTouched();
    const error = this.validar();
    if (error) {
      this.errorForm.set(error);
      return;
    }
    const actual = this.editando();
    const { padreId, nombre, descripcion, fechaInicio, fechaFin, prioridad, responsableId } = this.form.getRawValue();
    const payload: TareaInput = {
      nombre: nombre.trim(),
      descripcion: descripcion || undefined,
      // Si las fechas no se editan acá, van las que tiene (el back sólo controla las que cambian).
      fechaInicio: (this.fechasBloqueadas() ? actual?.fechaInicio : fechaInicio) || undefined,
      fechaFin: (this.fechasBloqueadas() ? actual?.fechaFin : fechaFin) || undefined,
      prioridad: (prioridad || undefined) as TareaInput['prioridad'],
      proyecto: { id: this.proyectoId() },
      responsable: responsableId ? { id: Number(responsableId) } : undefined,
    };
    this.guardando.set(true);
    this.errorForm.set(null);
    const pedido = actual ? this.tareaService.actualizar(actual.id, payload) : this.tareaService.crear(payload, padreId ? Number(padreId) : null);
    pedido.subscribe({
      next: () => {
        this.guardando.set(false);
        this.mostrarForm.set(false);
        this.snackbar.mostrar(actual ? 'Tarea guardada.' : 'Tarea creada.');
        this.cambio.emit();
      },
      error: (err) => {
        this.guardando.set(false);
        this.errorForm.set(extraerMensajeError(err, actual ? 'No se pudo guardar la tarea.' : 'No se pudo crear la tarea.'));
      },
    });
  }

  // ── Eliminar tarea (con confirmación) ──
  protected readonly eliminando = signal<Tarea | null>(null);

  textoEliminar(t: Tarea): string {
    const subtareas = this.hijosPorPadre().get(t.id)?.length ?? 0;
    return subtareas ? `${t.nombre} y sus ${subtareas} subtareas` : t.nombre;
  }

  eliminar(t: Tarea): void {
    this.guardando.set(true);
    this.tareaService.eliminar(t.id).subscribe({
      next: () => {
        this.guardando.set(false);
        this.eliminando.set(null);
        this.snackbar.mostrar('Tarea eliminada.');
        this.cambio.emit();
      },
      error: (err) => {
        this.guardando.set(false);
        this.eliminando.set(null);
        this.snackbar.mostrar(extraerMensajeError(err, 'No se pudo eliminar la tarea.'), 'error');
      },
    });
  }
}

// Orden del Excel (orden entre hermanas); las tareas cargadas a mano van al final, por id.
function ordenar(a: Tarea, b: Tarea): number {
  return (a.orden ?? Number.MAX_SAFE_INTEGER) - (b.orden ?? Number.MAX_SAFE_INTEGER) || a.id - b.id;
}
