package com.osmech.config;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Validação de configuração de produção executada no boot.
 *
 * Motivação (auditoria 2026-12-04): o app subia com placeholders
 * ("GERE_UM_SECRET", "SENHA_FORTE_AQUI"), sem SMTP e sem senha de admin.
 * Em produção isso significa banco inseguro, recuperação de senha quebrada e
 * admin inacessível — mas o container aparecia "healthy".
 *
 * Este validador falha o startup com uma mensagem agregada e sem vazar valores
 * de segredo. Para desativar (não recomendado), defina
 * PRODUCTION_STRICT_MODE=false.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ProductionConfigValidator {

    private static final int MIN_JWT_SECRET_BYTES = 32;
    private static final int MIN_WEBHOOK_SECRET_LENGTH = 16;
    private static final int MIN_DB_PASSWORD_LENGTH = 16;
    private static final int MIN_ADMIN_PASSWORD_LENGTH = 12;
    private static final long MAX_RECOMMENDED_JWT_EXPIRATION_MS = 12L * 60 * 60 * 1000;

    private static final List<String> PLACEHOLDER_MARKERS = List.of(
            "SENHA_FORTE_AQUI", "GERE_UM", "GERE_UMA", "TROQUE", "CHANGE_ME", "CHANGEME",
            "PLACEHOLDER", "SEUDOMINIO", "SEU_DOMINIO", "YOUR_", "SUA_CHAVE", "COLOQUE_AQUI"
    );

    private final Environment environment;

    @Value("${app.production.strict-mode:false}")
    private boolean strictMode;

    @Value("${app.jwt.secret:}")
    private String jwtSecret;

    @Value("${app.jwt.expiration-ms:0}")
    private long jwtExpirationMs;

    @Value("${cors.allowed-origins:}")
    private String corsOrigins;

    @Value("${app.frontend.url:}")
    private String frontendUrl;

    @Value("${mercadopago.access-token:}")
    private String mercadoPagoAccessToken;

    @Value("${mercadopago.webhook-secret:}")
    private String webhookSecret;

    @Value("${ADMIN_EMAIL:}")
    private String adminEmail;

    @Value("${ADMIN_INITIAL_PASSWORD:}")
    private String adminInitialPassword;

    @Value("${notification.email.enabled:false}")
    private boolean emailEnabled;

    @Value("${spring.mail.host:}")
    private String mailHost;

    @Value("${spring.mail.username:}")
    private String mailUsername;

    @PostConstruct
    public void validate() {
        if (!isProductionProfile()) {
            log.debug("ProductionConfigValidator inativo fora do perfil prod.");
            return;
        }

        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        validateJwt(errors, warnings);
        validateCors(errors);
        validateMercadoPago(errors);
        validateDatabase(errors);
        validateAdmin(errors, warnings);
        validateEmail(errors);
        validateFrontendUrl(errors);

        if (!errors.isEmpty()) {
            String report = String.join("\n - ", errors);
            log.error("================================================================");
            log.error("CONFIGURAÇÃO DE PRODUÇÃO INVÁLIDA ({} problema(s)):", errors.size());
            errors.forEach(error -> log.error(" - {}", error));
            log.error("================================================================");
            if (strictMode) {
                throw new IllegalStateException(
                        "Configuração de produção inválida (defina PRODUCTION_STRICT_MODE=false "
                                + "apenas para diagnóstico temporário):\n - " + report);
            }
        }

        warnings.forEach(warning -> log.warn("[produção] {}", warning));

        if (errors.isEmpty() && warnings.isEmpty()) {
            log.info("ProductionConfigValidator: configuração de produção validada com sucesso.");
        }
    }

    private boolean isProductionProfile() {
        String[] profiles = environment.getActiveProfiles();
        if (profiles == null) {
            return false;
        }
        return Arrays.stream(profiles)
                .anyMatch(profile -> "prod".equalsIgnoreCase(profile) || "production".equalsIgnoreCase(profile));
    }

    private void validateJwt(List<String> errors, List<String> warnings) {
        if (isBlank(jwtSecret)) {
            errors.add("JWT_SECRET ausente.");
        } else {
            int length = jwtSecret.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            if (length < MIN_JWT_SECRET_BYTES) {
                errors.add("JWT_SECRET tem menos de " + MIN_JWT_SECRET_BYTES + " bytes.");
            }
            if (isPlaceholder(jwtSecret) || jwtSecret.toLowerCase(Locale.ROOT).contains("dev-only")) {
                errors.add("JWT_SECRET parece um valor de exemplo/dev. Gere um novo com 'openssl rand -base64 64'.");
            }
        }
        if (jwtExpirationMs > MAX_RECOMMENDED_JWT_EXPIRATION_MS) {
            warnings.add("JWT_EXPIRATION acima de 12h (" + jwtExpirationMs
                    + " ms). Prefira 8h e use troca de senha para revogar sessões.");
        }
    }

    private void validateCors(List<String> errors) {
        if (isBlank(corsOrigins)) {
            errors.add("CORS_ORIGINS ausente (ex.: https://www.osmech.com.br,https://app.osmech.com.br).");
            return;
        }
        for (String rawOrigin : corsOrigins.split(",")) {
            String origin = rawOrigin.trim();
            if (origin.isEmpty()) {
                continue;
            }
            if (origin.contains("*")) {
                errors.add("CORS_ORIGINS não pode conter curinga (*): " + origin);
            } else if (!origin.startsWith("https://")) {
                errors.add("CORS_ORIGINS exige https:// em produção: " + origin);
            } else if (origin.contains("localhost") || origin.contains("127.0.0.1") || isPlaceholder(origin)) {
                errors.add("CORS_ORIGINS contém domínio local/exemplo: " + origin);
            }
        }
    }

    private void validateMercadoPago(List<String> errors) {
        if (isBlank(mercadoPagoAccessToken) || mercadoPagoAccessToken.length() < 20
                || isPlaceholder(mercadoPagoAccessToken) || mercadoPagoAccessToken.contains("...")) {
            errors.add("MERCADOPAGO_ACCESS_TOKEN ausente ou ainda é placeholder.");
        }
        if (isBlank(webhookSecret) || webhookSecret.length() < MIN_WEBHOOK_SECRET_LENGTH
                || isPlaceholder(webhookSecret)) {
            errors.add("MERCADOPAGO_WEBHOOK_SECRET ausente/curto (mínimo "
                    + MIN_WEBHOOK_SECRET_LENGTH + " caracteres). Sem ele o webhook fica sem HMAC.");
        }
    }

    private void validateDatabase(List<String> errors) {
        String dbPassword = environment.getProperty("DB_PASSWORD");
        if (isBlank(dbPassword)) {
            // Pode chegar via spring.datasource.password (Vault); nesse caso não falha.
            String datasourcePassword = environment.getProperty("spring.datasource.password");
            if (isBlank(datasourcePassword)) {
                errors.add("DB_PASSWORD ausente.");
            }
            return;
        }
        if (dbPassword.length() < MIN_DB_PASSWORD_LENGTH || isPlaceholder(dbPassword)
                || "postgres".equalsIgnoreCase(dbPassword)) {
            errors.add("DB_PASSWORD fraca/placeholder (mínimo " + MIN_DB_PASSWORD_LENGTH + " caracteres).");
        }
    }

    private void validateAdmin(List<String> errors, List<String> warnings) {
        if (isBlank(adminEmail)) {
            errors.add("ADMIN_EMAIL ausente: não há como criar/garantir o administrador em produção.");
        } else if (!adminEmail.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            errors.add("ADMIN_EMAIL inválido.");
        }

        if (isBlank(adminInitialPassword)) {
            warnings.add("ADMIN_INITIAL_PASSWORD vazio: a senha do admin NÃO será alterada neste boot. "
                    + "Defina-a no primeiro deploy (ou use ADMIN_FORCE_PASSWORD_RESET=true para redefinir).");
        } else if (adminInitialPassword.length() < MIN_ADMIN_PASSWORD_LENGTH || isPlaceholder(adminInitialPassword)) {
            errors.add("ADMIN_INITIAL_PASSWORD fraca/placeholder (mínimo "
                    + MIN_ADMIN_PASSWORD_LENGTH + " caracteres).");
        }
    }

    private void validateEmail(List<String> errors) {
        if (!emailEnabled) {
            errors.add("NOTIFICATION_EMAIL_ENABLED=false: recuperação de senha e verificação de e-mail "
                    + "não funcionam em produção.");
            return;
        }
        if (isBlank(mailHost)) {
            errors.add("SMTP não configurado: defina SPRING_MAIL_HOST (e porta/usuário/senha).");
        }
        if (isBlank(mailUsername)) {
            errors.add("SPRING_MAIL_USERNAME ausente (remetente/autenticação SMTP).");
        }
    }

    private void validateFrontendUrl(List<String> errors) {
        if (isBlank(frontendUrl)) {
            errors.add("APP_FRONTEND_URL ausente (links de e-mail apontariam para o localhost).");
        } else if (!frontendUrl.startsWith("https://")) {
            errors.add("APP_FRONTEND_URL deve usar https:// em produção.");
        } else if (frontendUrl.contains("localhost") || frontendUrl.contains("127.0.0.1")
                || isPlaceholder(frontendUrl)) {
            errors.add("APP_FRONTEND_URL contém domínio local/exemplo.");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static boolean isPlaceholder(String value) {
        if (value == null) {
            return false;
        }
        String upper = value.toUpperCase(Locale.ROOT);
        return PLACEHOLDER_MARKERS.stream().anyMatch(upper::contains);
    }
}
