package com.sobolarent.platform.support;

import com.sobolarent.platform.time.BusinessClock;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Makes references such as {@code PAY-2026-000001} from Postgres sequences. The year is the Kampala
 * year; the counter does not restart each year, so references stay unique and increasing.
 *
 * <p>{@code nextval()} never blocks and is not rolled back: a failed transaction leaves a gap in
 * the numbers. That is fine: references are unique and increasing, never gapless.
 */
@Component
public class SequenceGenerator {

    private final JdbcClient jdbc;
    private final BusinessClock clock;

    SequenceGenerator(JdbcClient jdbc, BusinessClock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public String next(SequenceSpec spec) {
        long value = jdbc.sql("SELECT nextval(?::regclass)")
                .param(spec.sequenceName())
                .query(Long.class)
                .single();
        String format = "%s-%d-%0" + spec.digitWidth() + "d";
        return String.format(format, spec.prefix(), clock.today().getYear(), value);
    }
}
