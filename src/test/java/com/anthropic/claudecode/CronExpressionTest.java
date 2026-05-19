package com.anthropic.claudecode;

import com.cronutils.model.CronType;
import com.cronutils.model.definition.CronDefinitionBuilder;
import com.cronutils.model.time.ExecutionTime;
import com.cronutils.parser.CronParser;
import org.junit.jupiter.api.Test;

import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that the Quartz cron expressions claude-code-java accepts produce sane next-run
 * times. This guards against the cron-utils API surface changing under us — the scheduler
 * itself depends on these methods returning a non-empty Optional.
 */
class CronExpressionTest {

    private final CronParser parser =
            new CronParser(CronDefinitionBuilder.instanceDefinitionFor(CronType.QUARTZ));

    @Test void everyFiveMinutesIsParseable() {
        var cron = parser.parse("0 0/5 * * * ?").validate();
        var next = ExecutionTime.forCron(cron).nextExecution(ZonedDateTime.now());
        assertTrue(next.isPresent(), "next execution must be computable");
    }

    @Test void weekdayMorningIsParseable() {
        var cron = parser.parse("0 0 9 ? * MON-FRI").validate();
        var next = ExecutionTime.forCron(cron).nextExecution(ZonedDateTime.now());
        assertTrue(next.isPresent());
    }

    @Test void malformedExpressionThrows() {
        assertThrows(RuntimeException.class, () -> parser.parse("not a cron").validate());
    }
}
