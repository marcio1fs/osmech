package com.osmech.config;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GlobalExceptionHandlerTest {

    private GlobalExceptionHandler handler(String profile) {
        Environment environment = mock(Environment.class);
        when(environment.getActiveProfiles()).thenReturn(new String[]{profile});
        return new GlobalExceptionHandler(environment);
    }

    @Test
    void naoVazaMensagemDeIllegalStateEmProducao() {
        ResponseEntity<Map<String, String>> response =
                handler("prod").handleIllegalState(new IllegalStateException("SPRING_MAIL_PASSWORD=abc123"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        String error = response.getBody().get("error");
        assertFalse(error.contains("abc123"), "mensagem de config não pode ir ao cliente");
    }

    @Test
    void mostraMensagemDeIllegalStateEmDev() {
        ResponseEntity<Map<String, String>> response =
                handler("dev").handleIllegalState(new IllegalStateException("detalhe de debug"));

        assertEquals("detalhe de debug", response.getBody().get("error"));
    }

    @Test
    void credenciaisInvalidasRetornam401ENao500() {
        ResponseEntity<Map<String, String>> response =
                handler("prod").handleBadCredentials(new BadCredentialsException("E-mail ou senha incorretos."));

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertEquals("E-mail ou senha incorretos.", response.getBody().get("error"));
    }

    @Test
    void naoVazaStackEmErroGenericoDeProducao() {
        ResponseEntity<Map<String, Object>> response =
                handler("prod").handleGeneric(new RuntimeException("SQL: select * from usuarios"));

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertFalse(response.getBody().containsKey("detail"));
        assertTrue(response.getBody().get("error").toString().contains("Erro interno"));
    }
}
