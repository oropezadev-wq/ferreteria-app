package pe.idat.ferreteria.controller;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.core.Authentication;

import pe.idat.ferreteria.dto.VentaRequest;
import pe.idat.ferreteria.dto.VentaResponse;
import pe.idat.ferreteria.exception.ReglaNegocioException;
import pe.idat.ferreteria.model.MetodoPago;
import pe.idat.ferreteria.model.Producto;
import pe.idat.ferreteria.model.TipoComprobante;
import pe.idat.ferreteria.service.VentaService;

/**
 * Pruebas unitarias del reintento por concurrencia al registrar una venta: si dos vendedores
 * chocan, la venta se repite en una transacción nueva en lugar de devolver un error.
 */
class VentaControllerTest {

    private VentaService ventaService;
    private VentaController controlador;
    private Authentication auth;
    private final VentaRequest request = new VentaRequest(TipoComprobante.BOLETA, MetodoPago.EFECTIVO, null, null,
            List.of(new VentaRequest.Linea(1L, 1)));
    private final VentaResponse respuesta = new VentaResponse(1L, "B001-1", TipoComprobante.BOLETA, null, null, null,
            "Vendedor", MetodoPago.EFECTIVO, null, null, null, null, "PENDIENTE", null, List.of(), null, null);

    @BeforeEach
    void preparar() {
        ventaService = mock(VentaService.class);
        controlador = new VentaController(ventaService);
        auth = mock(Authentication.class);
        when(auth.getName()).thenReturn("vendedor");
    }

    @Test
    void numeroCorrelativoRepetidoSeReintentaYLaVentaSeRegistra() {
        when(ventaService.registrar(request, "vendedor"))
                .thenThrow(new DataIntegrityViolationException("serie y numero duplicados"))
                .thenReturn(respuesta);

        assertSame(respuesta, controlador.registrar(request, auth));
        verify(ventaService, times(2)).registrar(request, "vendedor");
    }

    @Test
    void choqueDeStockConOtroVendedorSeReintenta() {
        when(ventaService.registrar(request, "vendedor"))
                .thenThrow(new ObjectOptimisticLockingFailureException(Producto.class, 1L))
                .thenReturn(respuesta);

        assertSame(respuesta, controlador.registrar(request, auth));
        verify(ventaService, times(2)).registrar(request, "vendedor");
    }

    @Test
    void despuesDeTresChoquesSeDevuelveElError() {
        when(ventaService.registrar(request, "vendedor"))
                .thenThrow(new DataIntegrityViolationException("serie y numero duplicados"));

        assertThrows(DataIntegrityViolationException.class, () -> controlador.registrar(request, auth));
        verify(ventaService, times(VentaController.INTENTOS_POR_CONCURRENCIA)).registrar(request, "vendedor");
    }

    @Test
    void unaReglaDelNegocioNoSeReintenta() {
        when(ventaService.registrar(request, "vendedor"))
                .thenThrow(new ReglaNegocioException("Stock insuficiente"));

        assertThrows(ReglaNegocioException.class, () -> controlador.registrar(request, auth));
        verify(ventaService, times(1)).registrar(request, "vendedor");
    }
}
