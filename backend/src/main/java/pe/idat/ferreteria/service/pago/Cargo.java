package pe.idat.ferreteria.service.pago;

/**
 * Cobro aprobado por la pasarela.
 *
 * @param id                 identificador del cobro en la pasarela; sirve para devolverlo
 * @param codigoAutorizacion código que el banco entrega al aprobar el cobro
 * @param tarjeta            marca y últimos 4 dígitos (por ejemplo «VISA ****1111»); nunca el número completo
 */
public record Cargo(String id, String codigoAutorizacion, String tarjeta) {
}
