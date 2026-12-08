package com.queueflow.it;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.*;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;

/** Interface servida pela mesma origem da API (login funciona no Safari, sem cookie de terceiros). */
@AutoConfigureTestRestTemplate
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class SameOriginWebIT {

    @Autowired TestRestTemplate rest;
    @LocalServerPort int port;

    @Test
    void rootAndClientRoutesServeIndexWithoutLogin() {
        for (String path : new String[] {"/", "/login", "/totem", "/admin/queues"}) {
            var r = rest.getForEntity(path, String.class);
            assertEquals(HttpStatus.OK, r.getStatusCode(), path);
            assertTrue(r.getBody().contains("queueflow-test-index"), path);
        }
    }

    @Test
    void apiAndWsNeverFallBackToIndex() {
        var api = rest.getForEntity("/api/auth/me", String.class);
        assertEquals(HttpStatus.UNAUTHORIZED, api.getStatusCode());
        var missingAsset = rest.getForEntity("/assets/nao-existe.js", String.class);
        assertEquals(HttpStatus.NOT_FOUND, missingAsset.getStatusCode());
    }

    @Test
    void cookieMutationFromForeignOriginIsRejectedButOwnOriginPasses() {
        HttpHeaders foreign = new HttpHeaders();
        foreign.add(HttpHeaders.COOKIE, "qf_session=x");
        foreign.add(HttpHeaders.ORIGIN, "https://evil.example");
        var denied = rest.exchange("/api/auth/logout", HttpMethod.POST, new HttpEntity<>(foreign), String.class);
        assertEquals(HttpStatus.FORBIDDEN, denied.getStatusCode());

        HttpHeaders own = new HttpHeaders();
        own.add(HttpHeaders.COOKIE, "qf_session=x");
        own.add(HttpHeaders.ORIGIN, "http://localhost:" + port);
        var ok = rest.exchange("/api/auth/logout", HttpMethod.POST, new HttpEntity<>(own), String.class);
        assertEquals(HttpStatus.NO_CONTENT, ok.getStatusCode());
    }

    @Test
    void cspIsSentOnPagesAndApiAndAllowsOnlyWhatTheUiUses() {
        HttpHeaders h = new HttpHeaders();
        h.add(HttpHeaders.HOST, "app.example.test");
        for (String path : new String[] {"/", "/login", "/api/auth/me", "/api/public/health"}) {
            var r = rest.exchange(path, HttpMethod.GET, new HttpEntity<>(h), String.class);
            String csp = r.getHeaders().getFirst("Content-Security-Policy");
            assertNotNull(csp, path);
            assertTrue(csp.contains("default-src 'self'"), path);
            assertTrue(csp.contains("script-src 'self';"), "sem unsafe-inline em script: " + path);
            assertFalse(csp.contains("script-src 'self' 'unsafe"), path);
            assertTrue(csp.contains("frame-ancestors 'none'"), path);
            assertTrue(csp.contains("object-src 'none'"), path);
            assertTrue(csp.contains("connect-src 'self' ws://app.example.test wss://app.example.test"), path);
            assertTrue(csp.contains("https://fonts.googleapis.com") && csp.contains("https://fonts.gstatic.com"), path);
        }
    }

    @Test
    void cspDoesNotReflectAMaliciousHostHeader() {
        HttpHeaders h = new HttpHeaders();
        h.add(HttpHeaders.HOST, "evil.test; script-src *");
        var r = rest.exchange("/api/auth/me", HttpMethod.GET, new HttpEntity<>(h), String.class);
        String csp = r.getHeaders().getFirst("Content-Security-Policy");
        if (csp != null) {
            assertFalse(csp.contains("evil.test"));
            assertFalse(csp.contains("script-src *"));
        }
    }
}
