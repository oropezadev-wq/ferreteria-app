package pe.idat.ferreteria.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;

/**
 * Último número emitido de cada serie (B001, F001). La venta bloquea esta fila mientras se registra,
 * así dos vendedores nunca toman el mismo número aunque vendan en el mismo instante.
 */
@Entity
public class Correlativo {

    @Id
    @Column(length = 4)
    private String serie;

    @Column(nullable = false)
    private int ultimo;

    protected Correlativo() {
    }

    public Correlativo(String serie, int ultimo) {
        this.serie = serie;
        this.ultimo = ultimo;
    }

    /** Avanza el contador y devuelve el número que le toca a la venta. */
    public int siguiente() {
        return ++ultimo;
    }

    public String getSerie() {
        return serie;
    }

    public int getUltimo() {
        return ultimo;
    }
}
