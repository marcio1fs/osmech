package com.osmech.config;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;

import java.io.IOException;
import java.util.regex.Pattern;

/**
 * Rate Limiter abstrato que define a interface para implementacoes.
 * Duas implementacoes disponiveis:
 * - InMemoryRateLimiter: modo em memoria (default) - instância única
 * - RedisRateLimiter: modo Redis - para producao multi-instancia
 *
 * Configure o modo via propriedade: rate-limit.mode=memory | redis
 *
 * Sobre IP do cliente: só confie em X-Real-IP/X-Forwarded-For quando
 * app.security.trust-proxy=true E o nginx sobrescrever esses headers
 * (ver nginx/nginx.conf). Caso contrário, um cliente forjaria o header e
 * escaparia do limite.
 */
@Slf4j
public abstract class RateLimitFilter implements Filter {

    // Configuracoes de limite
    protected static final int MAX_REQUESTS_PER_MINUTE = 60;
    protected static final int MAX_LOGIN_ATTEMPTS_PER_MINUTE = 5;
    protected static final int MAX_LOGIN_ATTEMPTS_PER_15_MINUTES = 15;
    protected static final int MAX_WEBHOOK_REQUESTS_PER_MINUTE = 120;
    protected static final long ENTRY_EXPIRE_MILLIS = 120000; // 2 minutes

    private static final Pattern IP_PATTERN = Pattern.compile("^[0-9a-fA-F:.]{2,45}$");

    @Value("${app.security.trust-proxy:false}")
    protected boolean trustProxy;

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {

        HttpServletRequest httpRequest = (HttpServletRequest) request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;

        String clientIp = getClientIP(httpRequest);
        String path = httpRequest.getRequestURI();

        // Webhook: assinado (HMAC) e com limite próprio. Não pode ficar sem
        // limite nenhum, senão vira superfície de flood/força bruta no segredo.
        if (path.contains("/mercadopago/webhook")) {
            if (!checkWebhookRateLimit(clientIp, httpResponse)) {
                return;
            }
            chain.doFilter(request, response);
            return;
        }

        // Verifica rate limiting para endpoints sensíveis de autenticação
        if (isAuthenticationEndpoint(path)) {
            if (!checkLoginRateLimit(clientIp, httpResponse)) {
                return;
            }
        }

        // Verifica rate limiting geral
        if (!checkRateLimit(clientIp, httpResponse)) {
            return;
        }

        chain.doFilter(request, response);
    }

    private boolean isAuthenticationEndpoint(String path) {
        return path.contains("/auth/login")
                || path.contains("/auth/register")
                || path.contains("/auth/forgot-password")
                || path.contains("/auth/reset-password");
    }

    protected boolean checkLoginRateLimit(String clientIp, HttpServletResponse response) throws IOException {
        throw new UnsupportedOperationException("Implement checkLoginRateLimit in subclass");
    }

    protected boolean checkRateLimit(String clientIp, HttpServletResponse response) throws IOException {
        throw new UnsupportedOperationException("Implement checkRateLimit in subclass");
    }

    /**
     * Limite dedicado a webhooks. Implementações podem sobrescrever para usar
     * um contador próprio; o default reaproveita o balde geral (os webhooks
     * não passam pelo checkRateLimit no doFilter).
     */
    protected boolean checkWebhookRateLimit(String clientIp, HttpServletResponse response) throws IOException {
        return checkRateLimit(clientIp, response);
    }

    protected void sendTooManyRequests(HttpServletResponse response, String message) throws IOException {
        response.setStatus(429);
        response.setContentType("application/json");
        response.setHeader("Retry-After", "60");
        response.getWriter().write("{\"error\":\"" + message + "\"}");
    }

    /**
     * Resolve o IP do cliente.
     *
     * Com trust-proxy=true, prefere X-Real-IP (o nginx o define a partir do
     * $remote_addr já resolvido pelo módulo realip). Se ausente, usa o último
     * valor de X-Forwarded-For (o mais próximo do proxy), nunca o primeiro —
     * que é controlado pelo cliente.
     */
    protected String getClientIP(HttpServletRequest request) {
        if (trustProxy) {
            String realIp = normalizeIp(request.getHeader("X-Real-IP"));
            if (realIp != null) {
                return realIp;
            }

            String xForwardedFor = request.getHeader("X-Forwarded-For");
            if (xForwardedFor != null && !xForwardedFor.isBlank()) {
                String[] parts = xForwardedFor.split(",");
                for (int i = parts.length - 1; i >= 0; i--) {
                    String candidate = normalizeIp(parts[i]);
                    if (candidate != null) {
                        return candidate;
                    }
                }
            }
        }
        return request.getRemoteAddr();
    }

    private String normalizeIp(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.isEmpty() || "unknown".equalsIgnoreCase(value)) {
            return null;
        }
        // Remove porta de IPv4 (1.2.3.4:5678) e colchetes de IPv6 ([::1])
        int colon = value.lastIndexOf(':');
        if (colon > 0 && value.indexOf(':') == colon && value.contains(".")) {
            value = value.substring(0, colon);
        }
        if (value.startsWith("[") && value.endsWith("]")) {
            value = value.substring(1, value.length() - 1);
        }
        if (!IP_PATTERN.matcher(value).matches()) {
            return null;
        }
        return value;
    }
}
