package com.queueflow.auth;

import com.queueflow.config.JwtAuthFilter;
import com.queueflow.config.JwtService;
import com.queueflow.config.SecurityConfig;
import com.queueflow.config.SessionRevocationService;
import com.queueflow.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Verifica o roteamento e a cadeia de segurança reais sem banco ou servidor externo. */
@SpringJUnitWebConfig(RegistrationDisabledTest.Config.class)
@TestPropertySource(properties = "app.cors.allowed-origins=http://localhost:5173")
class RegistrationDisabledTest {
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired RequestMappingHandlerMapping mappings;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void publicRegistrationDoesNotHaveAControllerHandler() {
        assertFalse(mappings.getHandlerMethods().keySet().stream()
                .anyMatch(mapping -> mapping.getPatternValues().contains("/api/auth/register")));
    }

    @Test
    void oldRouteDeniedWithoutContactingPersistenceOrIssuingSession() throws Exception {
        mvc.perform(post("/api/auth/register"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Set-Cookie"));
        mvc.perform(post("/api/auth/register").with(user("admin").roles("ADMIN")))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Set-Cookie"));
        verifyNoInteractions(users);
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import({SecurityConfig.class, AuthController.class, JwtAuthFilter.class})
    static class Config {
        @Bean UserRepository users() { return mock(UserRepository.class); }
        @Bean JwtService jwt() { return mock(JwtService.class); }
        @Bean SessionRevocationService revocations() { return mock(SessionRevocationService.class); }
        @Bean LoginAttemptLimiter loginLimiter() { return mock(LoginAttemptLimiter.class); }
    }
}
