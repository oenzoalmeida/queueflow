package com.queueflow.auth;

import com.queueflow.common.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.*;

class LoginAttemptLimiterTest {

    @Test
    void blocksAfterLimitWithinWindow() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(true, 3, 60);
        for (int i = 0; i < 3; i++) limiter.check("user@test.io");
        ApiException ex = assertThrows(ApiException.class, () -> limiter.check("user@test.io"));
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, ex.getStatus());
    }

    @Test
    void separateAccountsHaveSeparateQuotas() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(true, 2, 60);
        limiter.check("a@test.io");
        limiter.check("a@test.io");
        assertThrows(ApiException.class, () -> limiter.check("a@test.io"));
        assertDoesNotThrow(() -> limiter.check("b@test.io"));
    }

    @Test
    void disabledLimiterNeverBlocks() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(false, 1, 60);
        for (int i = 0; i < 50; i++) limiter.check("user@test.io");
    }

    @Test
    void windowResetsAfterExpiry() throws Exception {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(true, 1, 1);
        limiter.check("user@test.io");
        assertThrows(ApiException.class, () -> limiter.check("user@test.io"));
        Thread.sleep(1_100);
        assertDoesNotThrow(() -> limiter.check("user@test.io"));
    }
}
