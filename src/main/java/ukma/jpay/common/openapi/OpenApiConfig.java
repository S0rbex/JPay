package ukma.jpay.common.openapi;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI description of the REST API, shown in Swagger UI at {@code /swagger-ui.html} (after logging in).
 * The API is authenticated with a bearer token from {@code POST /api/v1/auth/login}: paste it under "Authorize".
 */
@Configuration
class OpenApiConfig {

    private static final String BEARER = "bearer-jwt";

    @Bean
    OpenAPI jpayOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("JPay API")
                        .version("v1")
                        .description("Payment orchestration API. Get a token with POST /api/v1/auth/login and use "
                                + "the Authorize button to send it with every request."))
                .components(new Components().addSecuritySchemes(BEARER, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }
}
