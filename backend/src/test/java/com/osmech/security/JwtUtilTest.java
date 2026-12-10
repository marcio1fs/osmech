package com.osmech.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtUtilTest {

    private static final String SECRET =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    @Test
    void geraTokenComVersaoEExtraiClaims() {
        JwtUtil jwtUtil = new JwtUtil(SECRET, 60_000);

        String token = jwtUtil.generateToken("oficina@example.com", "OFICINA", 3);

        assertTrue(jwtUtil.validateToken(token));
        assertEquals("oficina@example.com", jwtUtil.getEmailFromToken(token));
        assertEquals("OFICINA", jwtUtil.getRoleFromToken(token));
        assertEquals(3, jwtUtil.getTokenVersionFromToken(token));
    }

    @Test
    void tokenSemClaimDeVersaoValeZero() {
        JwtUtil jwtUtil = new JwtUtil(SECRET, 60_000);

        String token = jwtUtil.generateToken("admin@example.com", "ADMIN");

        assertEquals(0, jwtUtil.getTokenVersionFromToken(token));
    }

    @Test
    void rejeitaSecretMenorQue32Bytes() {
        assertThrows(IllegalArgumentException.class, () -> new JwtUtil("curto-demais", 60_000));
    }

    @Test
    void rejeitaTokenAdulterado() {
        JwtUtil jwtUtil = new JwtUtil(SECRET, 60_000);
        String token = jwtUtil.generateToken("a@b.com", "OFICINA", 0);

        assertFalse(jwtUtil.validateToken(token + "x"));
    }
}
