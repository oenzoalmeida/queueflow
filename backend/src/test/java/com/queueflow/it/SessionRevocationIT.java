package com.queueflow.it;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.*;
import org.springframework.messaging.simp.stomp.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import org.springframework.web.socket.sockjs.client.SockJsClient;
import org.springframework.web.socket.sockjs.client.WebSocketTransport;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Revogação de sessões HTTP e WebSocket (auditoria v4):
 * logout passa a revogar o token apresentado; CONNECT do WebSocket confere a lista de
 * revogação e o token_version; sessão WS aberta para de receber após "revogar sessões".
 */
@AutoConfigureTestRestTemplate
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SessionRevocationIT {

    @LocalServerPort int port;
    @Autowired TestRestTemplate rest;
    final ObjectMapper mapper = new ObjectMapper();

    static String adminSession;

    ResponseEntity<JsonNode> post(String path, Object body, String session) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        if (session != null) h.add(HttpHeaders.COOKIE, session);
        return rest.exchange(path, HttpMethod.POST, new HttpEntity<>(body, h), JsonNode.class);
    }

    ResponseEntity<JsonNode> get(String path, String session) {
        HttpHeaders h = new HttpHeaders();
        if (session != null) h.add(HttpHeaders.COOKIE, session);
        return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(null, h), JsonNode.class);
    }

    String sessionCookie(ResponseEntity<?> response) {
        String setCookie = response.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertNotNull(setCookie, "resposta de autenticação deve definir o cookie de sessão");
        return setCookie.split(";", 2)[0];
    }

    /** Cria usuário via admin e devolve sessão já com senha definitiva. */
    String freshUserSession(String email, String finalPassword) {
        var mk = post("/api/users",
                Map.of("name", "Usuario Rev", "email", email, "password", "Temp1!2345678"), adminSession);
        assertEquals(HttpStatus.OK, mk.getStatusCode(), "criação do usuário falhou: " + mk.getBody());
        var login = post("/api/auth/login", Map.of("email", email, "password", "Temp1!2345678"), null);
        assertEquals(HttpStatus.OK, login.getStatusCode());
        String session = sessionCookie(login);
        var changed = post("/api/auth/change-password",
                Map.of("currentPassword", "Temp1!2345678", "newPassword", finalPassword), session);
        assertEquals(HttpStatus.OK, changed.getStatusCode());
        return sessionCookie(changed);
    }

    long userIdByEmail(String email) {
        var list = get("/api/users", adminSession);
        for (JsonNode u : list.getBody()) if (email.equals(u.path("email").asText())) return u.path("id").asLong();
        fail("usuário não encontrado: " + email);
        return -1;
    }

    WebSocketStompClient newClient() {
        return new WebSocketStompClient(new SockJsClient(
                List.of(new WebSocketTransport(new StandardWebSocketClient()))));
    }

    static class RecordingHandler implements StompFrameHandler {
        final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        @Override public Type getPayloadType(StompHeaders headers) { return byte[].class; }
        @Override public void handleFrame(StompHeaders headers, Object payload) {
            messages.add(new String((byte[]) payload, StandardCharsets.UTF_8));
        }
    }

    static class FailureWatch extends StompSessionHandlerAdapter {
        final CountDownLatch failed = new CountDownLatch(1);
        @Override public void handleException(StompSession session, StompCommand command,
                                              StompHeaders headers, byte[] payload, Throwable ex) { failed.countDown(); }
        @Override public void handleTransportError(StompSession session, Throwable ex) { failed.countDown(); }
    }

    @Test
    @Order(0)
    void setup_admin() {
        var adminLogin = post("/api/auth/login", Map.of("email", "admin@test.io", "password", "Secret1!23456"), null);
        if (adminLogin.getStatusCode() == HttpStatus.OK) {
            adminSession = sessionCookie(adminLogin);
        } else {
            var reg = post("/api/auth/register",
                    Map.of("name", "Admin", "email", "admin@test.io", "password", "Secret1!23456"), null);
            assertEquals(HttpStatus.OK, reg.getStatusCode());
            adminSession = sessionCookie(reg);
        }
    }

    @Test
    @Order(1)
    void logoutRevokesPresentedToken() {
        String session = freshUserSession("rev-http@test.io", "Definitiva1!");
        assertEquals(HttpStatus.OK, get("/api/auth/me", session).getStatusCode());

        assertEquals(HttpStatus.NO_CONTENT, post("/api/auth/logout", null, session).getStatusCode());

        // o token revogado não autentica mais, mesmo dentro da validade de 24h
        assertEquals(HttpStatus.UNAUTHORIZED, get("/api/auth/me", session).getStatusCode(),
                "token de logout deve ser revogado imediatamente");

        // a conta segue utilizável: novo login emite token novo
        var again = post("/api/auth/login", Map.of("email", "rev-http@test.io", "password", "Definitiva1!"), null);
        assertEquals(HttpStatus.OK, again.getStatusCode());
        assertEquals(HttpStatus.OK, get("/api/auth/me", sessionCookie(again)).getStatusCode());
    }

    @Test
    @Order(2)
    void revokedTokenCannotSubscribeOnWebSocket() throws Exception {
        String session = freshUserSession("rev-ws-logout@test.io", "Definitiva2!");
        post("/api/auth/logout", null, session);

        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.add(HttpHeaders.COOKIE, session);
        var watch = new FailureWatch();
        var stomp = newClient().connectAsync("http://localhost:" + port + "/ws",
                headers, new StompHeaders(), watch).get(10, TimeUnit.SECONDS);
        stomp.subscribe("/topic/attendant", new RecordingHandler());
        assertTrue(watch.failed.await(10, TimeUnit.SECONDS),
                "token revogado no logout não pode assinar /topic/attendant");
        if (stomp.isConnected()) stomp.disconnect(); // o servidor pode já ter encerrado após o ERROR
    }

    @Test
    @Order(3)
    void staleTokenVersionRejectedOnWebSocketConnect() throws Exception {
        String session = freshUserSession("rev-tv@test.io", "Definitiva3!");
        // administrador revoga todas as sessões do usuário (token_version++)
        post("/api/users/" + userIdByEmail("rev-tv@test.io") + "/revoke-sessions", null, adminSession);

        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.add(HttpHeaders.COOKIE, session);
        var watch = new FailureWatch();
        var stomp = newClient().connectAsync("http://localhost:" + port + "/ws",
                headers, new StompHeaders(), watch).get(10, TimeUnit.SECONDS);
        stomp.subscribe("/topic/attendant", new RecordingHandler());
        assertTrue(watch.failed.await(10, TimeUnit.SECONDS),
                "token com token_version antigo não pode assinar /topic/attendant");
        if (stomp.isConnected()) stomp.disconnect(); // o servidor pode já ter encerrado após o ERROR
    }

    @Test
    @Order(4)
    void openSessionStopsReceivingAfterRevokeSessions() throws Exception {
        String session = freshUserSession("rev-drop@test.io", "Definitiva4!");

        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.add(HttpHeaders.COOKIE, session);
        var stomp = newClient().connectAsync("http://localhost:" + port + "/ws",
                headers, new StompHeaders(), new FailureWatch()).get(10, TimeUnit.SECONDS);
        var rec = new RecordingHandler();
        stomp.subscribe("/topic/display", rec);
        // sessão de controle (anônima): deve continuar recebendo normalmente
        var anon = newClient().connectAsync("http://localhost:" + port + "/ws",
                new WebSocketHttpHeaders(), new StompHeaders(), new FailureWatch()).get(10, TimeUnit.SECONDS);
        var anonRec = new RecordingHandler();
        anon.subscribe("/topic/display", anonRec);
        Thread.sleep(300);

        // revoga as sessões do usuário e emite uma senha (evento público de display)
        post("/api/users/" + userIdByEmail("rev-drop@test.io") + "/revoke-sessions", null, adminSession);
        var queues = get("/api/public/queues", null);
        long queueId = queues.getBody().get(0).path("id").asLong();
        var issued = post("/api/public/tickets", Map.of("queueId", queueId, "priorityType", "NORMAL"), null);
        assertEquals(HttpStatus.OK, issued.getStatusCode());

        String revokedFrame = rec.messages.poll(3, TimeUnit.SECONDS);
        assertNull(revokedFrame, "sessão revogada não pode continuar recebendo broadcasts");

        String anonFrame = anonRec.messages.poll(10, TimeUnit.SECONDS);
        assertNotNull(anonFrame, "cliente anônimo deve seguir recebendo /topic/display");
        stomp.disconnect();
        anon.disconnect();
    }
}
