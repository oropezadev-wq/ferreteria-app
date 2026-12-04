package pe.idat.ferreteria.service.pago;

import java.math.BigDecimal;

/**
 * Puerto de la pasarela de pago (patrón Adaptador): la capa de negocio depende de esta interfaz y no
 * de un proveedor. Cambiar de proveedor (Culqi, Izipay, Mercado Pago) es escribir otra implementación.
 *
 * Los datos de la tarjeta nunca llegan al servidor: el formulario de pago los convierte en un token en
 * el navegador y la API solo recibe ese token, que sirve para un único cobro.
 */
public interface PasarelaPago {

    /**
     * Cobra el monto con el token de la tarjeta.
     *
     * @throws PagoRechazadoException si el token no es válido, ya se usó o el banco rechaza el cobro
     */
    Cargo cobrar(String tokenPago, BigDecimal monto, String descripcion);

    /** Devuelve al cliente el monto de un cobro aprobado, por ejemplo al anular la venta. */
    void devolver(String idCargo, BigDecimal monto);
}
