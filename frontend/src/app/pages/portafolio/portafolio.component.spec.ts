import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { SnackbarService } from '../../shared/snackbar/snackbar.service';
import { PortafolioComponent } from './portafolio.component';

const CERTIFICACION = {
  montoContrato: 1000,
  certificado: 500,
  cobrado: 300,
  pendienteCobro: 200,
  saldoPorCertificar: 500,
  saldoPorCobrar: 700,
  porcentajeCertificado: 50,
  porcentajeCobrado: 30,
  ultimaCertificacion: null,
  diasDesdeUltima: null,
};

function obra(id: number) {
  return {
    id,
    nombre: 'Obra ' + id,
    cliente: 'Cliente',
    tipoCliente: 'EPE',
    tipoObra: 'ZANJEO',
    estado: 'EN_CURSO',
    fechaInicio: '2026-01-05',
    fechaFin: '2026-06-30',
    presupuesto: 1000,
    costoReal: 400,
    avancePlan: 40,
    avanceReal: 35,
    spi: 0.9,
    cpi: 1,
    desvioDias: 3,
    certificacion: CERTIFICACION,
    alertas: [],
  };
}

function portafolio(proyectos: unknown[]) {
  return {
    totales: {
      proyectos: proyectos.length,
      enCurso: proyectos.length,
      presupuesto: 2000,
      costoReal: 800,
      certificado: 1000,
      cobrado: 600,
      pendienteCobro: 400,
      saldoPorCertificar: 1000,
      saldoPorCobrar: 1400,
      conAlertasCriticas: 0,
      spiPromedio: 0.9,
    },
    proyectos,
    anios: [2026],
    aprendizaje: [],
  };
}

describe('PortafolioComponent: descargas', () => {
  let http: HttpTestingController;

  // httpResource deja pedidos pendientes, así que whenStable() nunca termina: se espera un ciclo.
  async function pausa(fixture: ComponentFixture<PortafolioComponent>): Promise<void> {
    await new Promise((resolver) => setTimeout(resolver));
    fixture.detectChanges();
  }

  async function crear(proyectos: unknown[]): Promise<ComponentFixture<PortafolioComponent>> {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(PortafolioComponent);
    fixture.detectChanges();
    await pausa(fixture);
    http.expectOne((r) => r.url === '/api/portafolio').flush(portafolio(proyectos));
    await pausa(fixture);
    return fixture;
  }

  function boton(fixture: ComponentFixture<PortafolioComponent>, texto: string): HTMLButtonElement {
    const botones = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('.boton-cabecera'),
    );
    return botones.find((b) => b.textContent?.includes(texto))!;
  }

  function elegirAnio(fixture: ComponentFixture<PortafolioComponent>): void {
    const select = (fixture.nativeElement as HTMLElement).querySelector<HTMLSelectElement>(
      'select[aria-label="Año"]',
    )!;
    select.value = '2026';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
  }

  beforeEach(() => {
    URL.createObjectURL = vi.fn(() => 'blob:prueba');
    URL.revokeObjectURL = vi.fn();
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('los botones Excel y PDF están habilitados cuando hay obras', async () => {
    const fixture = await crear([obra(1), obra(2)]);
    expect(boton(fixture, 'Excel').disabled).toBe(false);
    expect(boton(fixture, 'PDF').disabled).toBe(false);
  });

  it('sin obras los dos botones están deshabilitados', async () => {
    const fixture = await crear([]);
    expect(boton(fixture, 'Excel').disabled).toBe(true);
    expect(boton(fixture, 'PDF').disabled).toBe(true);
  });

  it('el PDF se pide con los mismos filtros que el Excel', async () => {
    const fixture = await crear([obra(1), obra(2)]);
    elegirAnio(fixture);
    http
      .match((r) => r.url === '/api/portafolio')
      .forEach((r) => r.flush(portafolio([obra(1), obra(2)])));
    await pausa(fixture);

    boton(fixture, 'Excel').click();
    const excel = http.expectOne((r) => r.url === '/api/portafolio/excel');
    boton(fixture, 'PDF').click();
    const pdf = http.expectOne((r) => r.url === '/api/portafolio/pdf');

    expect(pdf.request.params.get('anio')).toBe('2026');
    expect(pdf.request.params.keys().sort()).toEqual(excel.request.params.keys().sort());
    excel.flush(new Blob(['x']));
    pdf.flush(new Blob(['%PDF']));
  });

  it('PDF muestra "Descargando…" mientras baja, sin bloquear al Excel', async () => {
    const fixture = await crear([obra(1), obra(2)]);

    boton(fixture, 'PDF').click();
    fixture.detectChanges();

    const pedido = http.expectOne((r) => r.url === '/api/portafolio/pdf');
    expect(boton(fixture, 'Descargando…').disabled).toBe(true);
    expect(boton(fixture, 'Excel').disabled).toBe(false);
    expect(boton(fixture, 'Excel').textContent).not.toContain('Descargando');

    pedido.flush(new Blob(['%PDF']));
    fixture.detectChanges();
    expect(boton(fixture, 'PDF').disabled).toBe(false);
  });

  it('si falla, avisa "No se pudo descargar el PDF." y vuelve a habilitar el botón', async () => {
    const fixture = await crear([obra(1), obra(2)]);

    boton(fixture, 'PDF').click();
    http
      .expectOne((r) => r.url === '/api/portafolio/pdf')
      .error(new ProgressEvent('error'), { status: 500, statusText: 'Error' });
    fixture.detectChanges();

    expect(TestBed.inject(SnackbarService).aviso()).toEqual({
      mensaje: 'No se pudo descargar el PDF.',
      tipo: 'error',
    });
    expect(boton(fixture, 'PDF').disabled).toBe(false);
  });
});
