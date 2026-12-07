package com.queueflow.it;

import tools.jackson.databind.JsonNode;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.*;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Permissões de rotas operacionais para ATTENDANT (auditoria v4, item 09):
 * cancelamento de senha e leitura de estado exigem o guichê reivindicado pelo próprio
 * atendente; ADMIN segue com acesso total.
 */
@AutoConfigureTestRestTemplate
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TicketPermissionIT {

    @Autowired TestRestTemplate rest;

    static String adminSession, attASession, attBSession;
    static Long queueId, counterAId, counterBId;

    ResponseEntity<JsonNode> call(HttpMethod method, String path, Object body, String session) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        if (session != null) h.add(HttpHeaders.COOKIE, session);
        return rest.exchange(path, method, new HttpEntity<>(body, h), JsonNode.class);
    }

    String sessionCookie(ResponseEntity<?> response) {
        String setCookie = response.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertNotNull(setCookie, "resposta de autenticação deve definir o cookie de sessão");
        return setCookie.split(";", 2)[0];
    }

    String freshAttendant(String email, String finalPassword) {
        var mk = call(HttpMethod.POST, "/api/users",
                Map.of("name", "Atendente Perm", "email", email, "password", "Temp1!2345678"), adminSession);
        assertEquals(HttpStatus.OK, mk.getStatusCode(), "criação do atendente falhou: " + mk.getBody());
        var login = call(HttpMethod.POST, "/api/auth/login", Map.of("email", email, "password", "Temp1!2345678"), null);
        assertEquals(HttpStatus.OK, login.getStatusCode());
        String session = sessionCookie(login);
        var changed = call(HttpMethod.POST, "/api/auth/change-password",
                Map.of("currentPassword", "Temp1!2345678", "newPassword", finalPassword), session);
        assertEquals(HttpStatus.OK, changed.getStatusCode());
        return sessionCookie(changed);
    }

    @Test
    @Order(0)
    void setup_usersQueueAndCounters() {
        var adminLogin = call(HttpMethod.POST, "/api/auth/login",
                Map.of("email", "admin@test.io", "password", "Secret1!23456"), null);
        if (adminLogin.getStatusCode() == HttpStatus.OK) {
            adminSession = sessionCookie(adminLogin);
        } else {
            var reg = call(HttpMethod.POST, "/api/auth/register",
                    Map.of("name", "Admin", "email", "admin@test.io", "password", "Secret1!23456"), null);
            assertEquals(HttpStatus.OK, reg.getStatusCode());
            adminSession = sessionCookie(reg);
        }
        attASession = freshAttendant("perm-a@test.io", "AtendenteA1!");
        attBSession = freshAttendant("perm-b@test.io", "AtendenteB1!");

        var q = call(HttpMethod.POST, "/api/queues", Map.of("name", "Fila Perm", "prefix", "Q"), adminSession);
        assertEquals(HttpStatus.OK, q.getStatusCode());
        queueId = q.getBody().path("id").asLong();

        var ca = call(HttpMethod.POST, "/api/counters", Map.of("name", "Guichê Perm A"), adminSession);
        assertEquals(HttpStatus.OK, ca.getStatusCode());
        counterAId = ca.getBody().path("id").asLong();
        var cb = call(HttpMethod.POST, "/api/counters", Map.of("name", "Guichê Perm B"), adminSession);
        assertEquals(HttpStatus.OK, cb.getStatusCode());
        counterBId = cb.getBody().path("id").asLong();

        assertEquals(HttpStatus.OK, call(HttpMethod.POST, "/api/counters/" + counterAId + "/claim", null, attASession).getStatusCode());
        assertEquals(HttpStatus.OK, call(HttpMethod.POST, "/api/counters/" + counterBId + "/claim", null, attBSession).getStatusCode());
    }

    @Test
    @Order(1)
    void attendantReadsOnlyOwnCounterState() {
        assertEquals(HttpStatus.OK,
                call(HttpMethod.GET, "/api/tickets/state?counterId=" + counterAId, null, attASession).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN,
                call(HttpMethod.GET, "/api/tickets/state?counterId=" + counterBId, null, attASession).getStatusCode(),
                "atendente não pode consultar estado de guichê de outro");
        assertEquals(HttpStatus.OK,
                call(HttpMethod.GET, "/api/tickets/state?counterId=" + counterBId, null, adminSession).getStatusCode(),
                "administrador consulta qualquer guichê");
    }

    @Test
    @Order(2)
    void cancelRequiresOwnCounterOrAdmin() {
        // senha chamada no guichê A
        var issued = call(HttpMethod.POST, "/api/public/tickets", Map.of("queueId", queueId, "priorityType", "NORMAL"), null);
        assertEquals(HttpStatus.OK, issued.getStatusCode());
        var called = call(HttpMethod.POST, "/api/tickets/call-next", Map.of("counterId", counterAId), attASession);
        assertEquals(HttpStatus.OK, called.getStatusCode(), "call-next: " + called.getBody());
        long ticketId = called.getBody().path("id").asLong();

        // atendente B (outro guichê) não pode cancelar a senha do guichê A
        assertEquals(HttpStatus.FORBIDDEN,
                call(HttpMethod.POST, "/api/tickets/" + ticketId + "/cancel", null, attBSession).getStatusCode());

        // o atendente do próprio guichê pode
        assertEquals(HttpStatus.OK,
                call(HttpMethod.POST, "/api/tickets/" + ticketId + "/cancel", null, attASession).getStatusCode());

        // administrador cancela senha em atendimento no guichê de outro atendente
        var issued2 = call(HttpMethod.POST, "/api/public/tickets", Map.of("queueId", queueId, "priorityType", "NORMAL"), null);
        assertEquals(HttpStatus.OK, issued2.getStatusCode());
        var called2 = call(HttpMethod.POST, "/api/tickets/call-next", Map.of("counterId", counterBId), attBSession);
        assertEquals(HttpStatus.OK, called2.getStatusCode(), "call-next B: " + called2.getBody());
        long ticketBId = called2.getBody().path("id").asLong();
        assertEquals(HttpStatus.OK,
                call(HttpMethod.POST, "/api/tickets/" + ticketBId + "/cancel", null, adminSession).getStatusCode());
    }
}
