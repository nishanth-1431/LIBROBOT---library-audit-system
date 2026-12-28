package com.librobot.common;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configures OpenAPI 3 / Swagger UI metadata for the Libro-Bot Core Platform API.
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI libroBotOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Libro-Bot Core Platform API")
                        .version("3.0.0")
                        .description("REST API for inventory management, Excel/CSV import-export, department-to-shelf mapping, audit sessions, idempotent scan-event ingestion, Word reports, and overview statistics.")
                        .contact(new Contact().name("Libro-Bot Team")));
    }
}
