package pe.idat.ferreteria.controller;

import java.time.LocalDate;
import java.util.List;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import pe.idat.ferreteria.dto.AnulacionRequest;
import pe.idat.ferreteria.dto.VentaRequest;
import pe.idat.ferreteria.dto.VentaResponse;
import pe.idat.ferreteria.service.VentaService;

@RestController
@RequestMapping("/api/ventas")
public class VentaController {

    private final VentaService ventaService;

    public VentaController(VentaService ventaService) {
        this.ventaService = ventaService;
    }

    /**
     * El vendedor sale del token, no del cuerpo de la petición.
     * Si dos vendedores registran a la vez, pueden tomar el mismo número correlativo (la base lo rechaza por
     * la restricción única de serie y número) o descontar el mismo producto (lo rechaza el control de versión).
     * Como cada intento es una transacción completa que se revierte, se puede repetir sin riesgo.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public VentaResponse registrar(@Valid @RequestBody VentaRequest request, Authentication auth) {
        for (int intento = 1; ; intento++) {
            try {
                return ventaService.registrar(request, auth.getName());
            } catch (DataIntegrityViolationException | ObjectOptimisticLockingFailureException ex) {
                if (intento == INTENTOS_POR_CONCURRENCIA) {
                    throw ex;
                }
            }
        }
    }

    static final int INTENTOS_POR_CONCURRENCIA = 3;

    /** Sin fechas, devuelve las ventas de hoy. */
    @GetMapping
    public List<VentaResponse> listar(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        LocalDate hoy = LocalDate.now();
        return ventaService.listar(desde != null ? desde : hoy, hasta != null ? hasta : hoy);
    }

    @GetMapping("/{id}")
    public VentaResponse obtener(@PathVariable Long id) {
        return ventaService.obtener(id);
    }

    @PatchMapping("/{id}/anular")
    public VentaResponse anular(@PathVariable Long id, @Valid @RequestBody AnulacionRequest request) {
        return ventaService.anular(id, request.motivo());
    }
}
