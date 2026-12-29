package org.metabit.platform.support.config.tool;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * unknown options and surplus arguments end the CLI with exit code 2 and a message (since 0.9.2); before, they were
 * ignored, so {@code -o JSON} left the output human-readable without a word.
 */
class UnknownOptionTest
{
    private PrintStream           oldOut;
    private PrintStream           oldErr;
    private ByteArrayOutputStream out;
    private ByteArrayOutputStream err;

    @BeforeEach
    void setUp()
        {
        oldOut = System.out;
        oldErr = System.err;
        out = new ByteArrayOutputStream();
        err = new ByteArrayOutputStream();
        System.setOut(new PrintStream(out, true));
        System.setErr(new PrintStream(err, true));
        }

    @AfterEach
    void tearDown()
        {
        System.setOut(oldOut);
        System.setErr(oldErr);
        }

    private String errText()
        { return new String(err.toByteArray(), StandardCharsets.UTF_8); }

    @Test
    void unknownOptionAfterTheCommandIsReported()
        {
        assertEquals(2, Main.run("show", "metabit:unknownOptionTest:conf", "-o", "JSON"));
        assertTrue(errText().contains("-o"), errText());
        assertEquals(0, out.size(), "nothing may be shown when the command line is refused");
        }

    @Test
    void unknownOptionBeforeTheCommandIsReported()
        {
        assertEquals(2, Main.run("--output=JSON", "show", "metabit:unknownOptionTest:conf"));
        assertTrue(errText().contains("--output"), errText());
        }

    @Test
    void unknownOptionWithTheVectorFirstIsReported()
        {
        assertEquals(2, Main.run("metabit:unknownOptionTest:conf", "show", "--bogus"));
        assertTrue(errText().contains("--bogus"), errText());
        }

    @Test
    void surplusArgumentIsReported()
        {
        assertEquals(2, Main.run("search-paths", "metabit:unknownOptionTest", "surplus"));
        assertTrue(errText().contains("surplus"), errText());
        }

    @Test
    void theFormatOptionStillWorks()
        {
        assertNotEquals(2, Main.run("search-paths", "metabit:unknownOptionTest", "-f", "JSON"));
        assertNotEquals(2, Main.run("search-paths", "metabit:unknownOptionTest", "--format=json"));
        }
}
//___EOF___
