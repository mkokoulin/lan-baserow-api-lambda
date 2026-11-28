package com.lan.app.infrastructure.baserow.repository;

import com.baserow.repository.AbstractBaserowRepository;
import org.jboss.logging.Logger;

import java.net.SocketTimeoutException;
import java.util.function.Supplier;

/**
 * Base class for Baserow repositories. Rate-limit (HTTP 429) retries are handled natively by
 * {@link AbstractBaserowRepository} as of baserow-java-client 1.0.1, so this class only adds a
 * single retry on request timeout, for calls where that's safe to do blindly.
 */
public abstract class RetryingBaserowRepository extends AbstractBaserowRepository {

    private static final Logger log = Logger.getLogger(RetryingBaserowRepository.class);

    // A timed-out read can be retried blindly too (nothing was written), but unlike a 429 the
    // Baserow call already burned its full read-timeout, so even one retry is expensive against
    // the Lambda's 30s budget. Keep this to a single retry and only use it for idempotent reads
    // (see executeIdempotent) - never for the plain execute()/executeWithEntityNotFound() paths,
    // which writes also go through.
    private static final int MAX_TIMEOUT_RETRIES = 1;

    /**
     * Use for read-only Baserow calls (GET/list), and for writes that set an absolute field value
     * (PATCH/PUT) rather than create a row or apply a delta. Retries once on a request timeout,
     * which is safe here because a re-sent read can't double-create or double-mutate anything, and
     * re-sending the same "set field X to Y" PATCH just re-applies the same value. Never use this
     * for row creation or other calls where a retry could duplicate data.
     */
    protected <T> T executeIdempotent(Supplier<T> action) {
        return withTimeoutRetry(() -> super.execute(action));
    }

    private <T> T withTimeoutRetry(Supplier<T> call) {
        int attempt = 0;
        while (true) {
            try {
                return call.get();
            } catch (RuntimeException e) {
                if (attempt >= MAX_TIMEOUT_RETRIES || !isTimeout(e)) {
                    throw e;
                }
                attempt++;
                log.warnf("Baserow request timed out, retrying (attempt %d/%d)", attempt, MAX_TIMEOUT_RETRIES);
            }
        }
    }

    // Vert.x's io.vertx.core.impl.NoStackTraceTimeoutException (what the Quarkus REST client
    // actually throws on a read timeout) is internal/non-exported, so it's matched by name
    // instead of a compile-time import.
    private boolean isTimeout(Throwable throwable) {
        while (throwable != null) {
            if (throwable instanceof SocketTimeoutException
                || "io.vertx.core.impl.NoStackTraceTimeoutException".equals(throwable.getClass().getName())) {
                return true;
            }
            throwable = throwable.getCause();
        }
        return false;
    }
}
