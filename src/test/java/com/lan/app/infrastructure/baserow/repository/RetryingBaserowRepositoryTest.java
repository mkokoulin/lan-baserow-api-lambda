package com.lan.app.infrastructure.baserow.repository;

import com.baserow.exception.BaserowUnavailableException;
import jakarta.ws.rs.ProcessingException;
import org.junit.jupiter.api.Test;

import java.net.SocketTimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Rate-limit (HTTP 429) retry behavior now lives in {@code AbstractBaserowRepository} itself
 * (baserow-java-client 1.0.1+) and is covered by that library's own tests. This class only covers
 * the timeout retry that {@link RetryingBaserowRepository#executeIdempotent} adds on top.
 */
class RetryingBaserowRepositoryTest {

    private final RetryingBaserowRepository repo = new RetryingBaserowRepository() {};

    @Test
    void executeIdempotentRetriesOnceOnTimeoutAndSucceeds() {
        var attempts = new int[]{0};

        var result = repo.executeIdempotent(() -> {
            attempts[0]++;
            if (attempts[0] < 2) {
                throw timeoutException();
            }
            return "ok";
        });

        assertEquals("ok", result);
        assertEquals(2, attempts[0]);
    }

    @Test
    void executeIdempotentGivesUpAfterOneTimeoutRetry() {
        var attempts = new int[]{0};

        assertThrows(BaserowUnavailableException.class, () -> repo.executeIdempotent(() -> {
            attempts[0]++;
            throw timeoutException();
        }));

        // initial attempt + 1 retry
        assertEquals(2, attempts[0]);
    }

    private static ProcessingException timeoutException() {
        return new ProcessingException(new SocketTimeoutException("timeout"));
    }
}
