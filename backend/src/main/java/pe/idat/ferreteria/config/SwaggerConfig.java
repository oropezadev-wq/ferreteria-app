package pe.idat.ferreteria.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Configuration;

/**
 * Agrega el botón Authorize a Swagger UI: se pega el token que devuelve POST /api/auth/login
 * y Swagger lo envía en la cabecera Authorization: Bearer para probar los servicios protegidos.
 */
@Configuration
@OpenAPIDefinition(
        info = @Info(title = "API Ferretería", version = "1.0",
                description = "Ventas, inventario y caja. Primero inicie sesión en /api/auth/login y use Authorize."),
        security = @SecurityRequirement(name = "bearerAuth"))
@SecurityScheme(name = "bearerAuth", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
public class SwaggerConfig {
}
