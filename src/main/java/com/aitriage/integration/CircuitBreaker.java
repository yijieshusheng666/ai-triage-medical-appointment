package com.aitriage.integration;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * 轻量熔断器：连续失败达到阈值后打开，打开期间请求直接走降级，
 * 冷却结束后放行一次半开探测，成功则闭合，失败则重新打开。
 */
public class CircuitBreaker {

    private enum State {CLOSED, OPEN, HALF_OPEN}

    private final int failureThreshold;
    private final Duration openDuration;
    private final Clock clock;

    private State state = State.CLOSED;
    private int failures;
    private Instant openedAt;

    public CircuitBreaker(int failureThreshold, Duration openDuration, Clock clock) {
        this.failureThreshold = failureThreshold;
        this.openDuration = openDuration;
        this.clock = clock;
    }

    public synchronized boolean allowRequest() {
        if (state == State.CLOSED) {
            return true;
        }
        if (state == State.OPEN && openedAt != null
                && !Instant.now(clock).isBefore(openedAt.plus(openDuration))) {
            state = State.HALF_OPEN;
            return true;
        }
        return false;
    }

    public synchronized void recordSuccess() {
        state = State.CLOSED;
        failures = 0;
        openedAt = null;
    }

    public synchronized void recordFailure() {
        failures++;
        if (state == State.HALF_OPEN || failures >= failureThreshold) {
            state = State.OPEN;
            openedAt = Instant.now(clock);
        }
    }

    public synchronized boolean isOpen() {
        return state != State.CLOSED;
    }

    public synchronized int failureCount() {
        return failures;
    }

    public synchronized void reset() {
        state = State.CLOSED;
        failures = 0;
        openedAt = null;
    }
}
