package com.osmech.config;

import jakarta.validation.ConstraintViolationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import org.springframework.core.env.Environment;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Handler global de exceções REST.
 * Padroniza as respostas de erro da API com códigos HTTP corretos.
 */
@RestControllerAdvice
@RequiredArgsConstructor
@Slf4j
public class GlobalExceptionHandler {

    private final Environment environment;

    private boolean isDevProfile() {
        String[] profiles = environment != null ? environment.getActiveProfiles() : new String[0];
        return Arrays.stream(profiles).anyMatch(profile -> "dev".equalsIgnoreCase(profile));
    }

    /**
     * Trata recurso não encontrado — 404.
     */
    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<Map<String, String>> handleNotFound(ResourceNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("error", ex.getMessage()));
    }

    /**
     * Trata rota/recurso estático inexistente — 404.
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, String>> handleNoResource(NoResourceFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("error", "Recurso não encontrado"));
    }

    /**
     * Trata erros de validação (campos inválidos) — 400.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new HashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            errors.put(error.getField(), error.getDefaultMessage());
        }

        Map<String, Object> body = new HashMap<>();
        body.put("error", "Erro de validação");
        body.put("fields", errors);

        return ResponseEntity.badRequest().body(body);
    }

    /**
     * Credenciais inválidas no login — 401.
     * Sem este handler, BadCredentialsException cairia no catch-all de
     * RuntimeException e viraria 500 (mascarando erro de senha como falha do
     * servidor e confundindo o frontend).
     */
    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<Map<String, String>> handleBadCredentials(BadCredentialsException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("error", "E-mail ou senha incorretos."));
    }

    /**
     * Trata erros de argumento inválido — 400.
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleIllegalArgument(IllegalArgumentException ex) {
        return ResponseEntity.badRequest()
                .body(Map.of("error", ex.getMessage()));
    }

    /**
     * Trata estado inválido (ex: config não definida) — 503.
     */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> handleIllegalState(IllegalStateException ex) {
        // A mensagem de IllegalStateException costuma conter detalhes de
        // configuração (host, credencial ausente, etc.). Em produção ela fica
        // apenas no log; o cliente recebe uma mensagem genérica.
        log.error("Estado inválido (detalhe não exposto ao cliente): {}", ex.getMessage());
        String message = isDevProfile()
                ? ex.getMessage()
                : "Serviço temporariamente indisponível. Tente novamente em instantes.";
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", message));
    }

    /**
     * Trata falhas de comunicação com serviços externos via RestTemplate — 502.
     * Ex: API do Mercado Pago ou WhatsApp está fora do ar.
     */
    @ExceptionHandler(RestClientException.class)
    public ResponseEntity<Map<String, String>> handleRestClient(RestClientException ex) {
        log.error("Erro de comunicação com serviço externo: ", ex);
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(Map.of("error", "Falha de comunicação com um serviço externo. Tente novamente mais tarde."));
    }

    /**
     * Trata RuntimeException genérica (ex: bug inesperado) — 500.
     * Este é um "catch-all" para erros de programação não previstos.
     * Em produção, NÃO expõe detail/type (info disclosure). Apenas em dev.
     */
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Map<String, Object>> handleRuntime(RuntimeException ex) {
        log.error("Erro de execução não esperado: ", ex);
        Map<String, Object> body = new HashMap<>();
        body.put("error", "Ocorreu um erro inesperado no servidor.");
        if (isDevProfile()) {
            body.put("detail", ex.getMessage());
            body.put("type", ex.getClass().getSimpleName());
        }
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }

    /**
     * Trata erros de acesso negado — 403.
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, String>> handleAccessDenied(AccessDeniedException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("error", "Acesso negado"));
    }

    /**
     * Trata violação de integridade (duplicata, FK) — 409.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, String>> handleDataIntegrity(DataIntegrityViolationException ex) {
        log.warn("Violação de integridade: {}", ex.getMostSpecificCause().getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("error", "Registro duplicado ou violação de integridade"));
    }

    /**
     * Trata @Validated em path/query params — 400.
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Map<String, String>> handleConstraintViolation(ConstraintViolationException ex) {
        return ResponseEntity.badRequest()
                .body(Map.of("error", ex.getMessage()));
    }

    /**
     * Trata parâmetro obrigatório ausente — 400.
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Map<String, String>> handleMissingParam(MissingServletRequestParameterException ex) {
        return ResponseEntity.badRequest()
                .body(Map.of("error", "Parâmetro obrigatório ausente: " + ex.getParameterName()));
    }

    /**
     * Trata tipo de parâmetro inválido (ex: /api/os/abc para Long) — 400.
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, String>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return ResponseEntity.badRequest()
                .body(Map.of("error", "Parâmetro inválido: " + ex.getName()));
    }

    /**
     * Trata JSON malformado — 400.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> handleMalformedJson(HttpMessageNotReadableException ex) {
        return ResponseEntity.badRequest()
                .body(Map.of("error", "JSON inválido ou malformado"));
    }

    /**
     * Trata método HTTP não suportado — 405.
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Map<String, String>> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(Map.of("error", "Método " + ex.getMethod() + " não suportado"));
    }

    /**
     * Trata Content-Type não suportado — 415.
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Map<String, String>> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex) {
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .body(Map.of("error", "Content-Type não suportado: " + ex.getContentType()));
    }

    /**
     * Trata exceções genéricas não previstas — 500.
     * Em perfil dev, inclui a mensagem da exceção para facilitar debug.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleGeneric(Exception ex) {
        log.error("Erro interno não tratado: ", ex);
        Map<String, Object> body = new HashMap<>();
        body.put("error", "Erro interno do servidor");
        if (isDevProfile()) {
            body.put("detail", ex.getMessage());
            body.put("type", ex.getClass().getSimpleName());
        }
        return ResponseEntity.internalServerError().body(body);
    }
}
