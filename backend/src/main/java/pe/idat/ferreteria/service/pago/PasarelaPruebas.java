package pe.idat.ferreteria.service.pago;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/**
 * Pasarela en modo de pruebas: se comporta como el ambiente de pruebas de un proveedor real, pero no
 * mueve dinero ni se conecta a internet. Recibe el token que genera el formulario de pago de la vista
 * (tkn_test_MARCA_ULTIMOS4_aleatorio) y responde según la tarjeta de prueba usada:
 * <ul>
 *   <li>terminada en 0002: rechazada por fondos insuficientes;</li>
 *   <li>terminada en 0069: rechazada por el banco emisor;</li>
 *   <li>cualquier otra tarjeta de prueba válida: aprobada.</li>
 * </ul>
 * Como en un proveedor real, cada token sirve para un solo cobro.
 */
@Component
public class PasarelaPruebas implements PasarelaPago {

    private static final Pattern TOKEN = Pattern.compile("tkn_test_(VISA|MASTERCARD|AMEX|DINERS)_(\\d{4})_[a-z0-9]{8,32}");
    private static final String ALFABETO = "abcdefghijklmnopqrstuvwxyz0123456789";

    private final SecureRandom azar = new SecureRandom();
    private final Set<String> tokensUsados = ConcurrentHashMap.newKeySet();

    @Override
    public Cargo cobrar(String tokenPago, BigDecimal monto, String descripcion) {
        Matcher token = TOKEN.matcher(tokenPago == null ? "" : tokenPago);
        if (!token.matches()) {
            throw new PagoRechazadoException("El token de pago no es válido. Vuelva a ingresar la tarjeta");
        }
        if (monto == null || monto.signum() <= 0) {
            throw new PagoRechazadoException("El monto a cobrar debe ser mayor que cero");
        }
        if (!tokensUsados.add(tokenPago)) {
            throw new PagoRechazadoException("Ese token de pago ya se usó. Vuelva a ingresar la tarjeta");
        }
        String ultimos4 = token.group(2);
        if (ultimos4.equals("0002")) {
            throw new PagoRechazadoException("Pago rechazado: la tarjeta no tiene fondos suficientes");
        }
        if (ultimos4.equals("0069")) {
            throw new PagoRechazadoException("Pago rechazado por el banco emisor. Pida otra tarjeta al cliente");
        }
        return new Cargo("chr_test_" + aleatorio(ALFABETO, 16), aleatorio("0123456789", 6),
                token.group(1) + " ****" + ultimos4);
    }

    @Override
    public void devolver(String idCargo, BigDecimal monto) {
        if (idCargo == null || !idCargo.startsWith("chr_test_")) {
            throw new PagoRechazadoException("La pasarela no reconoce el cobro " + idCargo);
        }
        // En modo de pruebas la devolución siempre se aprueba.
    }

    private String aleatorio(String caracteres, int largo) {
        StringBuilder texto = new StringBuilder(largo);
        for (int i = 0; i < largo; i++) {
            texto.append(caracteres.charAt(azar.nextInt(caracteres.length())));
        }
        return texto.toString();
    }
}
