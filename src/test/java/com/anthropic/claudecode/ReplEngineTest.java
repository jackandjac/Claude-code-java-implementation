package com.anthropic.claudecode;

import com.anthropic.claudecode.tools.repl.ReplEngine;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ReplEngineTest {

    @Test void evaluatesArithmeticAndReturnsValue() {
        try (ReplEngine e = new ReplEngine()) {
            String out = e.eval("1 + 1");
            assertTrue(out.contains("=> 2"), "value should appear as => 2; was: " + out);
        }
    }

    @Test void persistsStateAcrossCalls() {
        try (ReplEngine e = new ReplEngine()) {
            e.eval("int x = 41;");
            String out = e.eval("x + 1");
            assertTrue(out.contains("=> 42"), "x must persist; got: " + out);
        }
    }

    @Test void capturesStdout() {
        try (ReplEngine e = new ReplEngine()) {
            String out = e.eval("System.out.println(\"hello\");");
            assertTrue(out.contains("hello"), "stdout must be captured; got: " + out);
        }
    }

    @Test void surfaceErrorOnInvalidSyntax() {
        try (ReplEngine e = new ReplEngine()) {
            String out = e.eval("this is not java");
            // JShell either rejects or treats as error; either way, no => N value should appear.
            assertFalse(out.contains("=> "), "invalid input should not produce a value: " + out);
        }
    }
}
