package com.osmech.config;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProductionConfigValidatorTest {

    private static final String JWT_OK =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final String MP_TOKEN = "APP_USR-123456789012345678901234567890";
    private static final String WEBHOOK_SECRET = "webhook-secret-com-32-caracteres-ok";

    private ProductionConfigValidator novoValidador(String perfil) {
        Environment environment = mock(Environment.class);
        when(environment.getActiveProfiles()).thenReturn(new String[]{perfil});
        if ("prod".equals(perfil)) {
            when(environment.getProperty("DB_PASSWORD")).thenReturn("SenhaDeBancoForte123456");
        }

        ProductionConfigValidator validator = new ProductionConfigValidator(environment);
        ReflectionTestUtils.setField(validator, "strictMode", true);
        ReflectionTestUtils.setField(validator, "jwtSecret", JWT_OK);
        ReflectionTestUtils.setField(validator, "jwtExpirationMs", 28_800_000L);
        ReflectionTestUtils.setField(validator, "corsOrigins",
                "https://www.osmech.com.br,https://osmech.com.br");
        ReflectionTestUtils.setField(validator, "frontendUrl", "https://www.osmech.com.br/app");
        ReflectionTestUtils.setField(validator, "mercadoPagoAccessToken", MP_TOKEN);
        ReflectionTestUtils.setField(validator, "webhookSecret", WEBHOOK_SECRET);
        ReflectionTestUtils.setField(validator, "adminEmail", "admin@osmech.com.br");
        ReflectionTestUtils.setField(validator, "adminInitialPassword", "SenhaAdminForte123");
        ReflectionTestUtils.setField(validator, "emailEnabled", true);
        ReflectionTestUtils.setField(validator, "mailHost", "smtp.hostinger.com");
        ReflectionTestUtils.setField(validator, "mailUsername", "noreply@osmech.com.br");
        return validator;
    }

    @Test
    void aceitaConfiguracaoCompletaDeProducao() {
        assertDoesNotThrow(() -> novoValidador("prod").validate());
    }

    @Test
    void naoValidaForaDeProducao() {
        ProductionConfigValidator validator = novoValidador("dev");
        ReflectionTestUtils.setField(validator, "jwtSecret", "");
        ReflectionTestUtils.setField(validator, "corsOrigins", "");

        assertDoesNotThrow(validator::validate);
    }

    @Test
    void falhaComJwtPlaceholder() {
        ProductionConfigValidator validator = novoValidador("prod");
        ReflectionTestUtils.setField(validator, "jwtSecret", "GERE_UM_SECRET_FORTE_AQUI_1234567890123456");

        assertThrows(IllegalStateException.class, validator::validate);
    }

    @Test
    void falhaComCorsLocalhost() {
        ProductionConfigValidator validator = novoValidador("prod");
        ReflectionTestUtils.setField(validator, "corsOrigins", "http://localhost:8083");

        assertThrows(IllegalStateException.class, validator::validate);
    }

    @Test
    void falhaSemWebhookSecret() {
        ProductionConfigValidator validator = novoValidador("prod");
        ReflectionTestUtils.setField(validator, "webhookSecret", "");

        assertThrows(IllegalStateException.class, validator::validate);
    }

    @Test
    void falhaComEmailDesabilitado() {
        ProductionConfigValidator validator = novoValidador("prod");
        ReflectionTestUtils.setField(validator, "emailEnabled", false);

        assertThrows(IllegalStateException.class, validator::validate);
    }

    @Test
    void falhaSemSmtp() {
        ProductionConfigValidator validator = novoValidador("prod");
        ReflectionTestUtils.setField(validator, "mailHost", "");

        assertThrows(IllegalStateException.class, validator::validate);
    }

    @Test
    void falhaSemAdminEmail() {
        ProductionConfigValidator validator = novoValidador("prod");
        ReflectionTestUtils.setField(validator, "adminEmail", "");

        assertThrows(IllegalStateException.class, validator::validate);
    }

    @Test
    void falhaComFrontendUrlLocal() {
        ProductionConfigValidator validator = novoValidador("prod");
        ReflectionTestUtils.setField(validator, "frontendUrl", "http://localhost:8083");

        assertThrows(IllegalStateException.class, validator::validate);
    }

    @Test
    void strictModeFalsoApenasLoga() {
        ProductionConfigValidator validator = novoValidador("prod");
        ReflectionTestUtils.setField(validator, "strictMode", false);
        ReflectionTestUtils.setField(validator, "emailEnabled", false);

        assertDoesNotThrow(validator::validate);
    }
}
