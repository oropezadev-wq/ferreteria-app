package pe.idat.ferreteria.model;

public enum MetodoPago {
    EFECTIVO,
    /** Tarjeta cobrada en el POS físico del banco: el sistema solo registra el método. */
    TARJETA,
    YAPE,
    /** Tarjeta cobrada por la pasarela de pago desde el sistema (ver PasarelaPago). */
    PASARELA
}
