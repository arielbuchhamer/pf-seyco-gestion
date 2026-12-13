import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { SeguimientoService } from './seguimiento.service';

describe('SeguimientoService: descargas', () => {
  let servicio: SeguimientoService;
  let http: HttpTestingController;
  let enlaces: HTMLAnchorElement[];

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    servicio = TestBed.inject(SeguimientoService);
    http = TestBed.inject(HttpTestingController);
    enlaces = [];
    URL.createObjectURL = vi.fn(() => 'blob:prueba');
    URL.revokeObjectURL = vi.fn();
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (
      this: HTMLAnchorElement,
    ) {
      enlaces.push(this);
    });
  });

  afterEach(() => {
    http.verify();
    vi.restoreAllMocks();
  });

  function pdf(disposicion?: string): { body: Blob; headers: Record<string, string> } {
    return {
      body: new Blob(['%PDF'], { type: 'application/pdf' }),
      headers: disposicion ? { 'Content-Disposition': disposicion } : {},
    };
  }

  function responder(
    pedido: ReturnType<HttpTestingController['expectOne']>,
    disposicion?: string,
  ): void {
    const { body, headers } = pdf(disposicion);
    pedido.flush(body, { headers });
  }

  it('el PDF del portafolio va con los mismos filtros que el Excel', () => {
    const filtros = { anio: '2026', tipoCliente: ['EPE', 'VIALIDAD'], estado: ['EN_CURSO'] };
    let terminó = false;

    servicio.descargarPortafolioPdf(filtros).subscribe(() => (terminó = true));
    const pedido = http.expectOne((r) => r.url === '/api/portafolio/pdf');

    expect(pedido.request.method).toBe('GET');
    expect(pedido.request.responseType).toBe('blob');
    expect(pedido.request.params.get('anio')).toBe('2026');
    expect(pedido.request.params.getAll('tipoCliente')).toEqual(['EPE', 'VIALIDAD']);
    expect(pedido.request.params.getAll('estado')).toEqual(['EN_CURSO']);
    responder(pedido);

    expect(terminó).toBe(true);
    expect(enlaces.length).toBe(1);
    expect(enlaces[0].download).toBe('Portafolio.pdf');
  });

  it('el Excel del portafolio sigue pidiendo lo mismo', () => {
    servicio.descargarPortafolio({ anio: '2026' }).subscribe();
    const pedido = http.expectOne((r) => r.url === '/api/portafolio/excel');
    expect(pedido.request.params.get('anio')).toBe('2026');
    responder(pedido);
    expect(enlaces[0].download).toBe('Portafolio.xlsx');
  });

  it('el PDF de cobranzas pide /api/cobranzas/pdf', () => {
    servicio.descargarCobranzasPdf().subscribe();
    const pedido = http.expectOne('/api/cobranzas/pdf');
    responder(pedido);
    expect(enlaces[0].download).toBe('Cobranzas.pdf');
  });

  it('el PDF de certificaciones pide la obra y se llama como ella', () => {
    servicio.descargarCertificacionesPdf(7, 'Obra Uno').subscribe();
    const pedido = http.expectOne('/api/proyectos/7/certificaciones/pdf');
    responder(pedido);
    expect(enlaces[0].download).toBe('Certificaciones Obra Uno.pdf');
  });

  it('usa el nombre que manda el backend en Content-Disposition', () => {
    servicio.descargarCobranzasPdf().subscribe();
    responder(
      http.expectOne('/api/cobranzas/pdf'),
      "attachment; filename*=UTF-8''Cobranzas%202026-12-13.pdf",
    );
    expect(enlaces[0].download).toBe('Cobranzas 2026-12-13.pdf');
  });

  it('un error del servidor llega al que se suscribe y no descarga nada', () => {
    let fallo = false;
    servicio.descargarCobranzasPdf().subscribe({ error: () => (fallo = true) });
    http
      .expectOne('/api/cobranzas/pdf')
      .error(new ProgressEvent('error'), { status: 500, statusText: 'Error' });

    expect(fallo).toBe(true);
    expect(enlaces.length).toBe(0);
  });
});
