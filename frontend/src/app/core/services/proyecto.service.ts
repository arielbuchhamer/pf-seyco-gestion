import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  EstadoProyecto,
  Progreso,
  Proyecto,
  ProyectoInput,
} from '../models/proyecto.model';

@Injectable({ providedIn: 'root' })
export class ProyectoService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = '/api/proyectos';

  listar(nombre?: string, estado?: EstadoProyecto | ''): Observable<Proyecto[]> {
    const params: Record<string, string> = {};
    if (nombre) params['nombre'] = nombre;
    if (estado) params['estado'] = estado;
    return this.http.get<Proyecto[]>(this.baseUrl, { params });
  }

  buscarPorId(id: number): Observable<Proyecto> {
    return this.http.get<Proyecto>(`${this.baseUrl}/${id}`);
  }

  actualizar(id: number, cambios: ProyectoInput): Observable<Proyecto> {
    return this.http.put<Proyecto>(`${this.baseUrl}/${id}`, cambios);
  }

  eliminar(id: number): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/${id}`);
  }

  // Cierra la planificación: fija la línea base y habilita cargar el avance.
  fijarLineaBase(id: number): Observable<Proyecto> {
    return this.http.post<Proyecto>(`${this.baseUrl}/${id}/linea-base`, null);
  }

  // Sólo mientras ninguna tarea tiene avance: el proyecto vuelve a planificación.
  deshacerLineaBase(id: number): Observable<Proyecto> {
    return this.http.delete<Proyecto>(`${this.baseUrl}/${id}/linea-base`);
  }

  // Seguimiento: conteo de tareas por estado + % de avance.
  progreso(id: number): Observable<Progreso> {
    return this.http.get<Progreso>(`${this.baseUrl}/${id}/progreso`);
  }
}
