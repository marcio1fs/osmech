package com.osmech.security;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * Utilitário para geração e validação de tokens JWT.
 */
@Component
public class JwtUtil {

    private static final String TOKEN_VERSION_CLAIM = "tv";

    private final SecretKey key;
    private final long expirationMs;

    public JwtUtil(
            @Value("${app.jwt.secret}") String secret,
            @Value("${app.jwt.expiration-ms}") long expirationMs) {
        if (secret == null || secret.isBlank() || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException(
                "JWT Secret is not defined or is too short. " +
                "Please set the 'app.jwt.secret' property with a secure key of at least 256 bits (32 bytes)."
            );
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMs = expirationMs;
    }

    /**
     * Gera um token JWT para o usuário informado (compatibilidade).
     */
    public String generateToken(String email, String role) {
        return generateToken(email, role, 0);
    }

    /**
     * Gera um token JWT com a versão de token do usuário.
     *
     * O claim "tv" permite revogar todas as sessões de um usuário sem trocar o
     * JWT_SECRET global: ao alterar/redefinir a senha, o token_version no banco
     * é incrementado e tokens antigos passam a ser rejeitados pelo JwtAuthFilter.
     */
    public String generateToken(String email, String role, Integer tokenVersion) {
        Date now = new Date();
        Date expiry = new Date(now.getTime() + expirationMs);
        int version = tokenVersion == null ? 0 : tokenVersion;

        return Jwts.builder()
                .subject(email)
                .claim("role", role)
                .claim(TOKEN_VERSION_CLAIM, version)
                .issuedAt(now)
                .expiration(expiry)
                .signWith(key)
                .compact();
    }

    /**
     * Extrai o email (subject) do token.
     */
    public String getEmailFromToken(String token) {
        return parseClaims(token).getSubject();
    }

    /**
     * Extrai a role do token.
     */
    public String getRoleFromToken(String token) {
        return parseClaims(token).get("role", String.class);
    }

    /**
     * Extrai a versão de token (claim "tv"); tokens antigos sem o claim valem 0.
     */
    public int getTokenVersionFromToken(String token) {
        Integer version = parseClaims(token).get(TOKEN_VERSION_CLAIM, Integer.class);
        return version == null ? 0 : version;
    }

    /**
     * Valida se o token é válido e não expirou.
     */
    public boolean validateToken(String token) {
        try {
            parseClaims(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    private Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
