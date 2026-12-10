package pe.idat.ferreteria.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import pe.idat.ferreteria.dto.VentaRequest;
import pe.idat.ferreteria.dto.VentaResponse;
import pe.idat.ferreteria.exception.RecursoNoEncontradoException;
import pe.idat.ferreteria.exception.ReglaNegocioException;
import pe.idat.ferreteria.model.Cliente;
import pe.idat.ferreteria.model.Correlativo;
import pe.idat.ferreteria.model.DetalleVenta;
import pe.idat.ferreteria.model.MetodoPago;
import pe.idat.ferreteria.model.Producto;
import pe.idat.ferreteria.model.TipoComprobante;
import pe.idat.ferreteria.model.TipoMovimiento;
import pe.idat.ferreteria.model.TurnoCaja;
import pe.idat.ferreteria.model.Usuario;
import pe.idat.ferreteria.model.Venta;
import pe.idat.ferreteria.repository.CorrelativoRepository;
import pe.idat.ferreteria.repository.TurnoCajaRepository;
import pe.idat.ferreteria.repository.VentaRepository;
import pe.idat.ferreteria.service.pago.Cargo;
import pe.idat.ferreteria.service.pago.PasarelaPago;

/**
 * Registra ventas con su boleta o factura y las anula. La venta, sus líneas y las salidas
 * del kardex se guardan en una sola transacción: si una regla falla, no se guarda nada.
 */
@Service
public class VentaService {

    /** SUNAT exige identificar al cliente en boletas que superan este monto. */
    static final BigDecimal TOPE_BOLETA_SIN_DNI = new BigDecimal("700");

    private final VentaRepository ventaRepository;
    private final TurnoCajaRepository turnoRepository;
    private final ProductoService productoService;
    private final KardexService kardexService;
    private final ClienteService clienteService;
    private final UsuarioService usuarioService;
    private final PasarelaPago pasarela;
    private final CorrelativoRepository correlativoRepository;

    public VentaService(VentaRepository ventaRepository, TurnoCajaRepository turnoRepository,
                        ProductoService productoService, KardexService kardexService,
                        ClienteService clienteService, UsuarioService usuarioService, PasarelaPago pasarela,
                        CorrelativoRepository correlativoRepository) {
        this.ventaRepository = ventaRepository;
        this.turnoRepository = turnoRepository;
        this.productoService = productoService;
        this.kardexService = kardexService;
        this.clienteService = clienteService;
        this.usuarioService = usuarioService;
        this.pasarela = pasarela;
        this.correlativoRepository = correlativoRepository;
    }

    @Transactional
    public VentaResponse registrar(VentaRequest request, String usuarioActual) {
        Usuario vendedor = usuarioService.buscarActivo(usuarioActual);
        // Toda venta pertenece a un turno: sin él quedaría fuera del arqueo de caja (CU08 y CU11).
        TurnoCaja turno = turnoRepository.findByUsuarioUsuarioAndAbiertoTrue(usuarioActual)
                .orElseThrow(() -> new ReglaNegocioException("Abra su turno de caja antes de vender"));
        String documento = limpiar(request.clienteDocumento());
        String nombre = limpiar(request.clienteNombre());
        validarCliente(request.tipoComprobante(), documento, nombre);
        String tokenPago = limpiar(request.tokenPago());
        validarPago(request.metodoPago(), tokenPago);

        Cliente cliente = documento == null ? null : clienteService.buscarOCrear(documento, nombre);
        TipoComprobante tipo = request.tipoComprobante();
        int numero = siguienteNumero(tipo.serie());
        Venta venta = new Venta(tipo, numero, cliente, vendedor, turno, request.metodoPago());

        for (VentaRequest.Linea linea : request.lineas()) {
            Producto producto = productoService.buscarEntidad(linea.productoId());
            if (!producto.isActivo()) {
                throw new ReglaNegocioException("El producto " + producto.getCodigo() + " está desactivado");
            }
            venta.agregar(producto, linea.cantidad());
            kardexService.registrarPorVenta(producto, TipoMovimiento.SALIDA, linea.cantidad(),
                    "Venta " + venta.getComprobante());
        }
        if (tipo == TipoComprobante.BOLETA && documento == null
                && venta.getTotal().compareTo(TOPE_BOLETA_SIN_DNI) > 0) {
            throw new ReglaNegocioException("Para una boleta de más de S/ 700 se debe ingresar el DNI del cliente");
        }
        Venta guardada = ventaRepository.save(venta);
        if (request.metodoPago() == MetodoPago.PASARELA) {
            cobrar(guardada, tokenPago);
        }
        return VentaResponse.de(guardada);
    }

    /**
     * Se cobra al final, cuando la venta ya pasó todas las reglas y está escrita en la base: el flush
     * hace aparecer aquí cualquier choque (número repetido, stock modificado por otra venta) antes de
     * tocar la tarjeta. Si la pasarela rechaza el cobro, la excepción revierte la transacción completa:
     * no queda venta ni stock descontado. Si lo aprueba, solo falta guardar los datos del cobro.
     */
    private void cobrar(Venta venta, String tokenPago) {
        ventaRepository.flush();
        Cargo cargo = pasarela.cobrar(tokenPago, venta.getTotal(), "Ferretería " + venta.getComprobante());
        venta.registrarCobro(cargo.id(), cargo.codigoAutorizacion(), cargo.tarjeta());
    }

    /**
     * Toma el número bajo bloqueo de la fila de la serie: las ventas simultáneas de la misma serie esperan
     * su turno en lugar de chocar. El bloqueo dura hasta que la venta se confirma o se revierte; si se
     * revierte, el número no avanza. La primera venta de una serie crea su fila a partir de las ventas que ya
     * existen; si dos la crean a la vez, una falla y el reintento de VentaController la repite.
     */
    private int siguienteNumero(String serie) {
        Correlativo correlativo = correlativoRepository.bloquear(serie)
                .orElseGet(() -> correlativoRepository.saveAndFlush(
                        new Correlativo(serie, ventaRepository.ultimoNumero(serie))));
        return correlativo.siguiente();
    }

    /** El token solo tiene sentido con la pasarela: en efectivo, POS o Yape no se envía. */
    static void validarPago(MetodoPago metodo, String tokenPago) {
        if (metodo == MetodoPago.PASARELA && tokenPago == null) {
            throw new ReglaNegocioException("Para cobrar con la pasarela ingrese los datos de la tarjeta");
        }
        if (metodo != MetodoPago.PASARELA && tokenPago != null) {
            throw new ReglaNegocioException("El token de pago solo se usa con la pasarela");
        }
    }

    /** Reglas del comprobante: factura con RUC y razón social; boleta con DNI opcional. */
    static void validarCliente(TipoComprobante tipo, String documento, String nombre) {
        if (tipo == TipoComprobante.FACTURA) {
            if (documento == null || !documento.matches("(10|20)\\d{9}")) {
                throw new ReglaNegocioException(
                        "La factura necesita un RUC válido de 11 dígitos (empieza con 10 o 20)");
            }
            if (nombre == null) {
                throw new ReglaNegocioException("La factura necesita la razón social del cliente");
            }
        } else if (documento != null && !documento.matches("\\d{8}")) {
            throw new ReglaNegocioException("En la boleta, el documento del cliente debe ser un DNI de 8 dígitos");
        }
    }

    /** La venta no se borra: queda anulada y cada producto vuelve al stock con una devolución en el kardex. */
    @Transactional
    public VentaResponse anular(Long id, String motivo) {
        Venta venta = buscarEntidad(id);
        if (venta.isAnulada()) {
            throw new ReglaNegocioException("La venta " + venta.getComprobante() + " ya está anulada");
        }
        for (DetalleVenta detalle : venta.getDetalles()) {
            kardexService.registrarPorVenta(detalle.getProducto(), TipoMovimiento.DEVOLUCION, detalle.getCantidad(),
                    "Anulación de " + venta.getComprobante());
        }
        venta.anular(motivo.trim());
        // Si la devolución falla, la anulación se revierte: no puede quedar anulada una venta cobrada.
        if (venta.getPagoIdCargo() != null) {
            pasarela.devolver(venta.getPagoIdCargo(), venta.getTotal());
        }
        return VentaResponse.de(venta);
    }

    @Transactional(readOnly = true)
    public VentaResponse obtener(Long id) {
        return VentaResponse.de(buscarEntidad(id));
    }

    /** Ventas entre dos fechas, incluidas ambas, de la más reciente a la más antigua. */
    @Transactional(readOnly = true)
    public List<VentaResponse> listar(LocalDate desde, LocalDate hasta) {
        return buscarEntre(desde, hasta).stream().map(VentaResponse::de).toList();
    }

    List<Venta> buscarEntre(LocalDate desde, LocalDate hasta) {
        if (hasta.isBefore(desde)) {
            throw new ReglaNegocioException("La fecha final no puede ser anterior a la inicial");
        }
        return ventaRepository.findByFechaGreaterThanEqualAndFechaLessThanOrderByFechaDesc(
                desde.atStartOfDay(), hasta.plusDays(1).atStartOfDay());
    }

    private Venta buscarEntidad(Long id) {
        return ventaRepository.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la venta " + id));
    }

    private static String limpiar(String texto) {
        return texto == null || texto.isBlank() ? null : texto.trim();
    }
}
