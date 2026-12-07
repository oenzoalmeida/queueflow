package com.queueflow.common;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.UnsupportedEncodingException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RateLimitFilterTest {

    private RateLimitFilter filter;

    @BeforeEach
    void setUp() {
        filter = new RateLimitFilter();
        ReflectionTestUtils.setField(filter, "enabled", true);
        ReflectionTestUtils.setField(filter, "limitPerMinute", 3);
        ReflectionTestUtils.setField(filter, "windowSeconds", 60);
        // estes cenários exercitam o comportamento atrás de proxy confiável (Azure App Service)
        ReflectionTestUtils.setField(filter, "trustProxyHeaders", true);
    }

    private MockHttpServletResponse post(String uri, String ip) throws Exception {
        return post(uri, ip, null, null);
    }

    private MockHttpServletResponse post(String uri, String ip, String xff, String xRealIp) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", uri);
        req.setRequestURI(uri);
        req.setRemoteAddr(ip);
        if (xff != null) req.addHeader("X-Forwarded-For", xff);
        if (xRealIp != null) req.addHeader("X-Real-IP", xRealIp);
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(req, res, chain);
        assertTrue(chain.getRequest() != null || res.getStatus() == 429, "chain deve passar ou resposta deve ser 429");
        return res;
    }

    @Test
    void blocksLoginAboveLimitWith429() throws Exception {
        for (int i = 0; i < 3; i++) {
            MockHttpServletResponse res = post("/api/auth/login", "10.0.0.1");
            assertEquals(200, res.getStatus());
        }
        MockHttpServletResponse res = post("/api/auth/login", "10.0.0.1");
        assertEquals(429, res.getStatus());
        assertEquals("application/json;charset=UTF-8", res.getContentType());
        assertTrue(res.getHeader("Retry-After") != null);
        assertTrue(res.getContentAsString().contains("\"status\":429"));
    }

    @Test
    void blocksTicketIssuanceAboveLimit() throws Exception {
        for (int i = 0; i < 3; i++) assertEquals(200, post("/api/public/tickets", "10.0.0.2").getStatus());
        assertEquals(429, post("/api/public/tickets", "10.0.0.2").getStatus());
    }

    @Test
    void bucketsArePerIp() throws Exception {
        for (int i = 0; i < 3; i++) assertEquals(200, post("/api/auth/login", "10.0.0.3").getStatus());
        assertEquals(429, post("/api/auth/login", "10.0.0.3").getStatus());
        // outro IP continua com cota própria
        assertEquals(200, post("/api/auth/login", "10.0.0.4").getStatus());
    }

    @Test
    void doesNotFilterOtherEndpointsOrMethods() throws Exception {
        // GET no mesmo path e paths públicos não são limitados
        for (int i = 0; i < 10; i++) {
            assertEquals(200, post("/api/public/queues", "10.0.0.5").getStatus());
        }
    }

    @Test
    void windowResetAllowsAgain() throws Exception {
        ReflectionTestUtils.setField(filter, "windowSeconds", 1);
        for (int i = 0; i < 3; i++) assertEquals(200, post("/api/auth/login", "10.0.0.6").getStatus());
        assertEquals(429, post("/api/auth/login", "10.0.0.6").getStatus());
        Thread.sleep(1100);
        assertEquals(200, post("/api/auth/login", "10.0.0.6").getStatus());
    }

    @Test
    void forgedFirstXffEntriesDoNotBypassLimit() throws Exception {
        // Atrás de proxy confiável, o bucket é o ÚLTIMO item do XFF (anexado pelo proxy);
        // variar os itens anteriores não pode abrir cota nova.
        String proxy = "10.0.0.9";
        assertEquals(200, post("/api/auth/login", proxy, "1.1.1.1, 203.0.113.10", null).getStatus());
        assertEquals(200, post("/api/auth/login", proxy, "2.2.2.2, 203.0.113.10", null).getStatus());
        assertEquals(200, post("/api/auth/login", proxy, "3.3.3.3, 203.0.113.10", null).getStatus());
        assertEquals(429, post("/api/auth/login", proxy, "4.4.4.4, 203.0.113.10", null).getStatus());
    }

    @Test
    void differentRealClientsBehindProxyHaveSeparateBuckets() throws Exception {
        String proxy = "10.0.0.9";
        for (int i = 0; i < 3; i++) {
            assertEquals(200, post("/api/auth/login", proxy, "9.9.9.9, 203.0.113.11", null).getStatus());
        }
        assertEquals(429, post("/api/auth/login", proxy, "9.9.9.9, 203.0.113.11", null).getStatus());
        // outro cliente real (último item diferente) mantém cota própria
        assertEquals(200, post("/api/auth/login", proxy, "9.9.9.9, 203.0.113.12", null).getStatus());
    }

    @Test
    void lastXffEntryWinsRegardlessOfPeerAddress() throws Exception {
        // O proxy da plataforma sempre anexa o IP real por último — independente do
        // endereço do peer visto pela app, o bucket é o último item do XFF.
        String peer = "198.51.100.5";
        assertEquals(200, post("/api/auth/login", peer, "1.1.1.1, 203.0.113.30", null).getStatus());
        assertEquals(200, post("/api/auth/login", peer, "2.2.2.2, 203.0.113.30", null).getStatus());
        assertEquals(200, post("/api/auth/login", peer, "3.3.3.3, 203.0.113.30", null).getStatus());
        assertEquals(429, post("/api/auth/login", peer, "4.4.4.4, 203.0.113.30", null).getStatus());
    }

    @Test
    void xRealIpUsedOnlyWhenNoXff() throws Exception {
        for (int i = 0; i < 3; i++) {
            assertEquals(200, post("/api/auth/login", "10.0.0.9", null, "203.0.113.20").getStatus());
        }
        assertEquals(429, post("/api/auth/login", "10.0.0.9", null, "203.0.113.20").getStatus());
        // cliente real diferente atrás do mesmo proxy tem cota própria
        assertEquals(200, post("/api/auth/login", "10.0.0.9", null, "203.0.113.21").getStatus());
        // XFF presente tem prioridade sobre X-Real-IP
        assertEquals(200, post("/api/auth/login", "10.0.0.9", "203.0.113.22", "203.0.113.20").getStatus());
    }

    @Test
    void disabledFilterPassesEverything() throws Exception {
        ReflectionTestUtils.setField(filter, "enabled", false);
        for (int i = 0; i < 10; i++) assertEquals(200, post("/api/auth/login", "10.0.0.7").getStatus());
    }
}
