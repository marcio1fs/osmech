package com.osmech.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RateLimitFilterTest {

    private InMemoryRateLimiter limiter(boolean trustProxy) {
        InMemoryRateLimiter limiter = new InMemoryRateLimiter();
        ReflectionTestUtils.setField(limiter, "trustProxy", trustProxy);
        return limiter;
    }

    @Test
    void usaRemoteAddrQuandoNaoConfiaNoProxy() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("9.9.9.9");
        request.addHeader("X-Real-IP", "1.2.3.4");
        request.addHeader("X-Forwarded-For", "6.6.6.6");

        assertEquals("9.9.9.9", limiter(false).getClientIP(request));
    }

    @Test
    void usaXRealIpQuandoConfiaNoProxy() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("172.18.0.5");
        request.addHeader("X-Real-IP", "1.2.3.4");
        request.addHeader("X-Forwarded-For", "6.6.6.6");

        assertEquals("1.2.3.4", limiter(true).getClientIP(request));
    }

    @Test
    void usaUltimoXForwardedForQuandoNaoHaXRealIp() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("172.18.0.5");
        request.addHeader("X-Forwarded-For", "6.6.6.6, 7.7.7.7");

        assertEquals("7.7.7.7", limiter(true).getClientIP(request));
    }

    @Test
    void ignoraHeaderForjadoInvalido() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("172.18.0.5");
        request.addHeader("X-Real-IP", "não-é-ip; DROP TABLE");

        assertEquals("172.18.0.5", limiter(true).getClientIP(request));
    }
}
