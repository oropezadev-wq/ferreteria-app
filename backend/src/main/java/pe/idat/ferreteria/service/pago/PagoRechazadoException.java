package pe.idat.ferreteria.service.pago;

import pe.idat.ferreteria.exception.ReglaNegocioException;

/** La pasarela no aprobó el cobro: la venta no se registra y el stock no se descuenta. */
public class PagoRechazadoException extends ReglaNegocioException {

    public PagoRechazadoException(String mensaje) {
        super(mensaje);
    }
}
