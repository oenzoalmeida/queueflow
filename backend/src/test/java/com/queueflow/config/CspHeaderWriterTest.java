package com.queueflow.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CspHeaderWriterTest {

    private String cspFor(String host) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        if (host != null) req.addHeader("Host", host);
        MockHttpServletResponse res = new MockHttpServletResponse();
        CspHeaderWriter.INSTANCE.writeHeaders(req, res);
        return res.getHeader("Content-Security-Policy");
    }

    @Test
    void usesRequestHostForWebSocketOnly() {
        String csp = cspFor("app.example.test");
        assertNotNull(csp);
        assertTrue(csp.contains("connect-src 'self' ws://app.example.test wss://app.example.test;"));
        assertTrue(csp.contains("script-src 'self';"));
        assertFalse(csp.contains("unsafe-eval"));
    }

    @Test
    void maliciousHostIsNeverReflected() {
        for (String bad : new String[] {"evil.test; script-src *", "a b", "x.test\r\nSet-Cookie: a=b", "h/ost", ""}) {
            String csp = cspFor(bad);
            assertTrue(csp.contains("connect-src 'self';"), bad);
            assertFalse(csp.contains("evil.test"));
            assertFalse(csp.contains("script-src *"));
        }
    }

    @Test
    void missingHostFallsBackToSelf() {
        assertTrue(cspFor(null).contains("connect-src 'self';"));
    }
}
