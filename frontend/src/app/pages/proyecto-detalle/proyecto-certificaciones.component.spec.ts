import { signal } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AuthService } from '../../core/services/auth.service';
import { SnackbarService } from '../../shared/snackbar/snackbar.service';
import { ProyectoCertificacionesComponent } from './proyecto-certificaciones.component';

describe('ProyectoCertificacionesComponent: descargas', () => {
  let http: HttpTestingController;

  // httpResource deja pedidos pendientes, así que whenStable() nunca termina: se espera un ciclo.
  async function pausa(fixture: ComponentFixture<ProyectoCertificacionesComponent>): Promise<void> {
    await new Promise((resolver) => setTimeout(resolver));
    fixture.detectChanges();
  }

  async function crear(): Promise<ComponentFixture<ProyectoCertificacionesComponent>> {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { puede: () => true, currentUser: signal({ id: 1 }) } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(ProyectoCertificacionesComponent);
    fixture.componentRef.setInput('proyectoId', 7);
    fixture.componentRef.setInput('nombreProyecto', 'Obra Uno');
    fixture.detectChanges();
    await pausa(fixture);
    http.expectOne('/api/proyectos/7/certificaciones').flush([]);
    http.expectOne('/api/proyectos/7/certificaciones/resumen').flush({
      montoContrato: 1000,
      certificado: 0,
      cobrado: 0,
      pendienteCobro: 0,
      saldoPorCertificar: 1000,
      saldoPorCobrar: 1000,
      porcentajeCertificado: 0,
      porcentajeCobrado: 0,
      ultimaCertificacion: null,
      diasDesdeUltima: null,
    });
    http.expectOne('/api/proyectos/7/certificaciones/actualizacion-cac').flush({
      disponible: false,
      motivo: 'Sin índice',
      certificaciones: [],
      series: [],
    });
    await pausa(fixture);
    return fixture;
  }

  function boton(
    fixture: ComponentFixture<ProyectoCertificacionesComponent>,
    texto: string,
  ): HTMLButtonElement {
    const botones = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('.btn-chico'),
    );
    return botones.find((b) => b.textContent?.includes(texto))!;
  }

  beforeEach(() => {
    URL.createObjectURL = vi.fn(() => 'blob:prueba');
    URL.revokeObjectURL = vi.fn();
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
  });

  afterEach(() => vi.restoreAllMocks());

  it('muestra "Descargar Excel" y "PDF" habilitados', async () => {
    const fixture = await crear();
    expect(boton(fixture, 'Descargar Excel').disabled).toBe(false);
    expect(boton(fixture, 'PDF').disabled).toBe(false);
  });

  it('el PDF pide las certificaciones de la obra y muestra "Descargando…" sin bloquear al Excel', async () => {
    const fixture = await crear();

    boton(fixture, 'PDF').click();
    fixture.detectChanges();

    const pedido = http.expectOne('/api/proyectos/7/certificaciones/pdf');
    expect(boton(fixture, 'Descargando…').disabled).toBe(true);
    expect(boton(fixture, 'Descargar Excel').disabled).toBe(false);

    pedido.flush(new Blob(['%PDF']));
    fixture.detectChanges();
    expect(boton(fixture, 'PDF').disabled).toBe(false);
  });

  it('el Excel descargando no bloquea al PDF', async () => {
    const fixture = await crear();

    boton(fixture, 'Descargar Excel').click();
    fixture.detectChanges();

    const pedido = http.expectOne('/api/proyectos/7/certificaciones/excel');
    expect(boton(fixture, 'PDF').disabled).toBe(false);
    pedido.flush(new Blob(['x']));
  });

  it('si falla, avisa "No se pudo descargar el PDF." y vuelve a habilitar el botón', async () => {
    const fixture = await crear();

    boton(fixture, 'PDF').click();
    http
      .expectOne('/api/proyectos/7/certificaciones/pdf')
      .error(new ProgressEvent('error'), { status: 500, statusText: 'Error' });
    fixture.detectChanges();

    expect(TestBed.inject(SnackbarService).aviso()).toEqual({
      mensaje: 'No se pudo descargar el PDF.',
      tipo: 'error',
    });
    expect(boton(fixture, 'PDF').disabled).toBe(false);
  });
});
