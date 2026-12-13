import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { SnackbarService } from '../../shared/snackbar/snackbar.service';
import { CobranzasComponent } from './cobranzas.component';

const COBRANZAS = {
  porCobrar: 1000,
  facturadoSinCobrar: 400,
  sinCertificar: 600,
  sinCertificarTerminadas: 0,
  obrasTerminadasConSaldo: 0,
  obras: [],
  facturas: [],
  facturadoSinCobrarCac: null,
};

describe('CobranzasComponent: descargas', () => {
  let http: HttpTestingController;

  async function crear(datos: unknown = COBRANZAS): Promise<ComponentFixture<CobranzasComponent>> {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(CobranzasComponent);
    fixture.detectChanges();
    await pausa(fixture);
    if (datos) {
      http.expectOne('/api/cobranzas').flush(datos);
      await pausa(fixture);
    }
    return fixture;
  }

  // httpResource deja pedidos pendientes, así que whenStable() nunca termina: se espera un ciclo.
  async function pausa(fixture: ComponentFixture<CobranzasComponent>): Promise<void> {
    await new Promise((resolver) => setTimeout(resolver));
    fixture.detectChanges();
  }

  function boton(fixture: ComponentFixture<CobranzasComponent>, texto: string): HTMLButtonElement {
    const botones = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('.boton-cabecera'),
    );
    return botones.find((b) => b.textContent?.includes(texto))!;
  }

  beforeEach(() => {
    URL.createObjectURL = vi.fn(() => 'blob:prueba');
    URL.revokeObjectURL = vi.fn();
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
  });

  afterEach(() => vi.restoreAllMocks());

  it('muestra los botones Excel y PDF habilitados cuando hay datos', async () => {
    const fixture = await crear();
    expect(boton(fixture, 'Excel').disabled).toBe(false);
    expect(boton(fixture, 'PDF').disabled).toBe(false);
  });

  it('el botón PDF está deshabilitado mientras no hay datos, igual que el de Excel', async () => {
    const fixture = await crear(null);
    expect(boton(fixture, 'Excel').disabled).toBe(true);
    expect(boton(fixture, 'PDF').disabled).toBe(true);
  });

  it('PDF muestra "Descargando…" mientras baja, sin bloquear al Excel', async () => {
    const fixture = await crear();

    boton(fixture, 'PDF').click();
    fixture.detectChanges();

    const pedido = http.expectOne('/api/cobranzas/pdf');
    expect(boton(fixture, 'Descargando…').disabled).toBe(true);
    expect(boton(fixture, 'Excel').disabled).toBe(false);
    expect(boton(fixture, 'Excel').textContent).not.toContain('Descargando');

    pedido.flush(new Blob(['%PDF']));
    fixture.detectChanges();
    expect(boton(fixture, 'PDF').disabled).toBe(false);
    expect(boton(fixture, 'PDF').textContent).not.toContain('Descargando');
  });

  it('el Excel descargando no bloquea al PDF', async () => {
    const fixture = await crear();

    boton(fixture, 'Excel').click();
    fixture.detectChanges();

    const pedido = http.expectOne('/api/cobranzas/excel');
    expect(boton(fixture, 'Descargando…').textContent).toContain('Descargando');
    expect(boton(fixture, 'PDF').disabled).toBe(false);
    pedido.flush(new Blob(['x']));
  });

  it('si falla, avisa "No se pudo descargar el PDF." y vuelve a habilitar el botón', async () => {
    const fixture = await crear();

    boton(fixture, 'PDF').click();
    http
      .expectOne('/api/cobranzas/pdf')
      .error(new ProgressEvent('error'), { status: 500, statusText: 'Error' });
    fixture.detectChanges();

    expect(TestBed.inject(SnackbarService).aviso()).toEqual({
      mensaje: 'No se pudo descargar el PDF.',
      tipo: 'error',
    });
    expect(boton(fixture, 'PDF').disabled).toBe(false);
  });
});
