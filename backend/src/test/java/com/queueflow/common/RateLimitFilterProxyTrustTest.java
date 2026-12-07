package com.queueflow.common;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Confiança em cabeçalhos encaminhados: com trust-proxy-headers=false o X-Forwarded-For
 * é ignorado (endereço da conexão manda); com true vale o ÚLTIMO item do XFF.
 */
class RateLimitFilterProxyTrustTest {

    private RateLimitFilter filter(boolean trustProxyHeaders) {
        RateLimitFilter f = new RateLimitFilter();
        ReflectionTestUtils.setField(f, "enabled", true);
        ReflectionTestUtils.setField(f, "limitPerMinute", 2);
        ReflectionTestUtils.setField(f, "windowSeconds", 60L);
        ReflectionTestUtils.setField(f, "trustProxyHeaders", trustProxyHeaders);
        return f;
    }

    private MockHttpServletRequest loginRequest(String remoteAddr, String xff) {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/auth/login");
        req.setRemoteAddr(remoteAddr);
        if (xff != null) req.addHeader("X-Forwarded-For", xff);
        return req;
    }

    @Test
    void ignoresXffWhenProxyHeadersNotTrusted() throws Exception {
        RateLimitFilter f = filter(false);
        // IPs "diferentes" via XFF compartilham o bucket da conexão real: 3ª tentativa estoura
        for (int i = 1; i <= 2; i++) {
            var res = new MockHttpServletResponse();
            f.doFilter(loginRequest("198.51.100.9", "203.0.113." + i), res, new MockFilterChain());
            assertEquals(200, res.getStatus());
        }
        var res = new MockHttpServletResponse();
        f.doFilter(loginRequest("198.51.100.9", "203.0.113.99"), res, new MockFilterChain());
        assertEquals(429, res.getStatus());
    }

    @Test
    void usesLastXffEntryWhenProxyHeadersTrusted() throws Exception {
        RateLimitFilter f = filter(true);
        // mesmos último item = mesmo bucket, mesmo com prefixos forjados diferentes
        for (int i = 1; i <= 2; i++) {
            var res = new MockHttpServletResponse();
            f.doFilter(loginRequest("198.51.100.9", "10.1.1." + i + ", 203.0.113.77"), res, new MockFilterChain());
            assertEquals(200, res.getStatus());
        }
        var res = new MockHttpServletResponse();
        f.doFilter(loginRequest("198.51.100.9", "10.9.9.9, 203.0.113.77"), res, new MockFilterChain());
        assertEquals(429, res.getStatus());
        // último item diferente = bucket novo, não limitado
        var other = new MockHttpServletResponse();
        f.doFilter(loginRequest("198.51.100.9", "203.0.113.78"), other, new MockFilterChain());
        assertEquals(200, other.getStatus());
    }
}
