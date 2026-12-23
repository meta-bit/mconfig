package org.metabit.platform.support.config.tool;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.ConfigEventList;
import org.metabit.platform.support.config.spi.ConfigEventBuilder;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OutputFormatterTest
{
    @Test
    void testYamlOutputContainsKey()
        {
        Map<String, Object> data = OutputFormatter.newLinkedMap();
        data.put("alpha", "value");

        String yaml = OutputFormatter.toYaml(data);
        assertTrue(yaml.contains("alpha"));
        assertTrue(yaml.contains("value"));
        }

    @Test
    void testTomlOutputContainsKey()
        {
        Map<String, Object> data = OutputFormatter.newLinkedMap();
        data.put("alpha", "value");

        String toml = OutputFormatter.toToml(data);
        assertTrue(toml.contains("alpha"));
        assertTrue(toml.contains("value"));
        }

    private static ConfigEventList eventsWithDeniedSearchPath()
        {
        ConfigEventList events = new ConfigEventList(10);
        events.add(ConfigEventBuilder.create()
                .severity(ConfigEvent.Severity.WARNING)
                .domain(ConfigEvent.Domain.DISCOVERY)
                .kind(ConfigEvent.Kind.SKIPPED_PERMISSION_DENIED)
                .message("search path not readable (permission denied)")
                .build());
        return events;
        }

    /* MLIB-194: an unreadable search path turns success into "incomplete", but never hides a failure */
    @Test
    void unreadableSearchPathGivesIncompleteExitCodeAndWarning()
        {
        PrintStream originalErr = System.err;
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        System.setErr(new PrintStream(err, true, StandardCharsets.UTF_8));
        try
            {
            assertEquals(OutputFormatter.EXIT_INCOMPLETE, OutputFormatter.reportIncompleteness(eventsWithDeniedSearchPath(), Main.OutputFormat.JSON, false, 0));
            assertEquals(1, OutputFormatter.reportIncompleteness(eventsWithDeniedSearchPath(), Main.OutputFormat.HUMAN, false, 1), "a failure stays a failure");
            assertEquals(0, OutputFormatter.reportIncompleteness(new ConfigEventList(10), Main.OutputFormat.HUMAN, false, 0));
            }
        finally
            {
            System.setErr(originalErr);
            }
        String text = err.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("Warning: search path not readable (permission denied)"), text);
        assertTrue(text.contains("may be incomplete"), text);
        }
}
