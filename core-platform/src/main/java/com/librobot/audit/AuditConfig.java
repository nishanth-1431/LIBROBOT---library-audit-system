package com.librobot.audit;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the pure, framework-free ClassificationService into Spring's application context
 * without adding Spring annotations to the core classification domain class.
 */
@Configuration
public class AuditConfig {

    @Bean
    public ClassificationService classificationService() {
        return new ClassificationService();
    }
}
