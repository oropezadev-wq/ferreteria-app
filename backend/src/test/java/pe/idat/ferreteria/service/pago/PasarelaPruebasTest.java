package pe.idat.ferreteria.service.pago;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

/** Pruebas unitarias de la pasarela en modo de pruebas. */
class PasarelaPruebasTest {

    private final PasarelaPruebas pasarela = new PasarelaPruebas();
    private final BigDecimal monto = new BigDecimal("59.80");

    @Test
    void tarjetaDePruebaValidaSeApruebaYSoloGuardaLosUltimos4Digitos() {
        Cargo cargo = pasarela.cobrar("tkn_test_VISA_1111_a1b2c3d4e5", monto, "Ferretería B001-1");

        assertTrue(cargo.id().startsWith("chr_test_"));
        assertTrue(cargo.codigoAutorizacion().matches("\\d{6}"));
        assertEquals("VISA ****1111", cargo.tarjeta());
    }

    @Test
    void tarjetaSinFondosSeRechaza() {
        PagoRechazadoException ex = assertThrows(PagoRechazadoException.class,
                () -> pasarela.cobrar("tkn_test_VISA_0002_a1b2c3d4e5", monto, "Ferretería B001-1"));

        assertEquals("Pago rechazado: la tarjeta no tiene fondos suficientes", ex.getMessage());
    }

    @Test
    void tokenMalFormadoSeRechaza() {
        assertThrows(PagoRechazadoException.class,
                () -> pasarela.cobrar("4111111111111111", monto, "Ferretería B001-1"));
    }

    @Test
    void cadaTokenSirveParaUnSoloCobro() {
        pasarela.cobrar("tkn_test_MASTERCARD_4444_a1b2c3d4e5", monto, "Ferretería B001-1");

        PagoRechazadoException ex = assertThrows(PagoRechazadoException.class,
                () -> pasarela.cobrar("tkn_test_MASTERCARD_4444_a1b2c3d4e5", monto, "Ferretería B001-2"));
        assertEquals("Ese token de pago ya se usó. Vuelva a ingresar la tarjeta", ex.getMessage());
    }

    @Test
    void soloSeDevuelvenCobrosDeLaPasarela() {
        Cargo cargo = pasarela.cobrar("tkn_test_VISA_1111_z9y8x7w6v5", monto, "Ferretería B001-1");

        assertDoesNotThrow(() -> pasarela.devolver(cargo.id(), monto));
        assertThrows(PagoRechazadoException.class, () -> pasarela.devolver("otro-cobro", monto));
    }
}
