package com.urbancart.auth.service;

import com.urbancart.common.exception.RateLimitException;
import com.urbancart.config.AppProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginAttemptServiceTest {

    private AppProperties properties;
    private LoginAttemptService service;

    @BeforeEach
    void setUp() {
        properties = new AppProperties();
        properties.getSecurity().setLoginMaxAttempts(3);
        properties.getSecurity().setLoginWindow(Duration.ofMinutes(15));
        service = new LoginAttemptService(properties);
    }

    @Test
    void unknownKeyIsAllowed() {
        assertThatCode(() -> service.checkAllowed("nobody|127.0.0.1")).doesNotThrowAnyException();
    }

    @Test
    void keyIsBlockedOnceMaxAttemptsRecorded() {
        service.recordFailure("a|ip");
        service.recordFailure("a|ip");
        assertThatCode(() -> service.checkAllowed("a|ip")).doesNotThrowAnyException();

        service.recordFailure("a|ip");
        assertThatThrownBy(() -> service.checkAllowed("a|ip"))
                .isInstanceOf(RateLimitException.class)
                .hasMessageContaining("Too many sign-in attempts");
    }

    @Test
    void attemptsAreScopedPerKey() {
        service.recordFailure("a|ip");
        service.recordFailure("a|ip");
        service.recordFailure("a|ip");

        assertThatCode(() -> service.checkAllowed("a|other-ip")).doesNotThrowAnyException();
        assertThatCode(() -> service.checkAllowed("b|ip")).doesNotThrowAnyException();
    }

    @Test
    void resetClearsRecordedFailures() {
        service.recordFailure("a|ip");
        service.recordFailure("a|ip");
        service.recordFailure("a|ip");

        service.reset("a|ip");

        assertThatCode(() -> service.checkAllowed("a|ip")).doesNotThrowAnyException();
        service.recordFailure("a|ip");
        service.recordFailure("a|ip");
        assertThatCode(() -> service.checkAllowed("a|ip")).doesNotThrowAnyException();
    }

    @Test
    void failuresOutsideWindowArePruned() throws InterruptedException {
        properties.getSecurity().setLoginWindow(Duration.ofMillis(5));
        service.recordFailure("a|ip");
        service.recordFailure("a|ip");
        Thread.sleep(25);

        assertThatCode(() -> service.checkAllowed("a|ip")).doesNotThrowAnyException();
        service.recordFailure("a|ip");
        service.recordFailure("a|ip");
        assertThatCode(() -> service.checkAllowed("a|ip")).doesNotThrowAnyException();
    }

    @Test
    void zeroWindowPrunesImmediately() {
        properties.getSecurity().setLoginWindow(Duration.ZERO);
        service.recordFailure("a|ip");
        service.recordFailure("a|ip");
        service.recordFailure("a|ip");

        assertThatCode(() -> service.checkAllowed("a|ip")).doesNotThrowAnyException();
    }
}
