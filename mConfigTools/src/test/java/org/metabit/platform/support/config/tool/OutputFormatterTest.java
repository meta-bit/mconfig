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

    /* YAML output reads back with the types written: numbers as numbers without tags, strings that look like
       other types stay strings, long values on one line, enums as their names */
    @Test
    void yamlOutputReadsBackWithItsTypes()
        {
        String longValue = "/very/long/path/"+"segment/".repeat(20)+"end";
        Map<String, Object> nested = OutputFormatter.newLinkedMap();
        nested.put("port", new java.math.BigDecimal("8080"));
        nested.put("pi", new java.math.BigDecimal("3.14"));
        nested.put("huge", new java.math.BigDecimal("123456789012345678901234567890"));
        nested.put("tiny", new java.math.BigDecimal("1E-7"));
        nested.put("enabled", Boolean.TRUE);
        Map<String, Object> data = OutputFormatter.newLinkedMap();
        data.put("server", nested);
        data.put("secret", org.metabit.platform.support.config.spi.SecretRedaction.REDACTED);
        data.put("portText", "8080");
        data.put("yesText", "yes");
        data.put("scope", org.metabit.platform.support.config.ConfigScope.USER);
        data.put("list", java.util.Arrays.asList("a", "b: c", null));
        data.put("long", longValue);

        String yaml = OutputFormatter.toYaml(data);
        assertTrue(yaml.startsWith("---"), yaml);
        assertTrue(!yaml.contains("!!"), "no type tags in the output: "+yaml);
        assertTrue(yaml.contains(longValue), "long values stay on one line: "+yaml);

        Map<?, ?> read = new org.yaml.snakeyaml.Yaml(new org.yaml.snakeyaml.constructor.SafeConstructor(new org.yaml.snakeyaml.LoaderOptions())).load(yaml);
        Map<?, ?> server = (Map<?, ?>) read.get("server");
        assertEquals(8080, server.get("port"));
        assertEquals(3.14, server.get("pi"));
        assertEquals(new java.math.BigInteger("123456789012345678901234567890"), server.get("huge"));
        assertEquals(1.0E-7, server.get("tiny"));
        assertEquals(Boolean.TRUE, server.get("enabled"));
        assertEquals(org.metabit.platform.support.config.spi.SecretRedaction.REDACTED, read.get("secret"));
        assertEquals("8080", read.get("portText"));
        assertEquals("yes", read.get("yesText"));
        assertEquals("USER", read.get("scope"));
        assertEquals(java.util.Arrays.asList("a", "b: c", null), read.get("list"));
        assertEquals(longValue, read.get("long"));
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
