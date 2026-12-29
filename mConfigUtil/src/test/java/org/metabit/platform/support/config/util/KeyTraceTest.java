package org.metabit.platform.support.config.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.schema.ConfigSchemaEntry;
import org.metabit.platform.support.config.util.impl.PropertiesConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link ConfigUtil#traceKey(Configuration, String)} and {@code getEntryTrace} through the views (MLIB-189): several
 * layers in one scope, a rejected value, a secret, the schema default, a key not in the schema, and each view type.
 */
class KeyTraceTest
{
    @TempDir
    Path tmp;

    private ConfigFactory factory;
    private Configuration cfg;
    private Path          hostDir;

    @BeforeEach
    void setUp() throws IOException, ConfigCheckedException
        {
        Path userA = Files.createDirectory(tmp.resolve("userA"));
        Path userB = Files.createDirectory(tmp.resolve("userB"));
        hostDir = Files.createDirectory(tmp.resolve("host"));
        write(userA.resolve("net.properties"), "port=abc\n");      // rejected: not a number
        write(userB.resolve("net.properties"), "port=8080\n");
        write(hostDir.resolve("net.properties"), "port=9090\npassword=hunter2\nextra=x\n");

        Set<ConfigSchemaEntry> entries = new HashSet<>();
        entries.add(new ConfigSchemaEntry("port", ConfigEntryType.NUMBER).setDefault("80"));
        entries.add(new ConfigSchemaEntry("password", ConfigEntryType.STRING).setSecret(true));
        Map<String, ConfigSchema> schemas = new HashMap<>();
        schemas.put("net", ConfigSchema.fromSchemaEntries(entries));

        factory = ConfigFactoryBuilder.create("ACME", "traceApp")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, Arrays.asList(userA.toString(), userB.toString()))
                .setTestConfigPaths(ConfigScope.HOST, Collections.singletonList(hostDir.toString()))
                .setSchemas(schemas)
                .build();
        cfg = factory.getConfig("net");
        }

    @AfterEach
    void tearDown()
        {
        if (factory != null)
            { factory.close(); }
        }

    private static void write(Path file, String text) throws IOException
        {
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
        }

    private static List<String> lines(String text)
        {
        return Arrays.stream(text.split("\\R")).collect(Collectors.toList());
        }

    private static String lineWith(List<String> lines, String part)
        {
        List<String> found = lines.stream().filter(l->l.contains(part)).collect(Collectors.toList());
        assertEquals(1, found.size(), "exactly one line with "+part+": "+lines);
        return found.get(0);
        }

    @Test
    void everyLayerWithWinnerRejectedValueAndSchemaDefault()
        {
        assertEquals(8080, cfg.getInteger("port"), "precondition: the getters agree with the trace");
        String text = ConfigUtil.traceKey(cfg, "port");
        List<String> lines = lines(text);
        assertEquals(5, lines.size(), "header, two USER layers, HOST, schema default:\n"+text);
        assertTrue(lines.get(0).contains("\"port\"") && lines.get(0).contains("\"net\"") && !lines.get(0).contains("not in the schema"), text);
        assertTrue(lines.get(0).contains("schema type NUMBER"), text);
        assertFalse(text.contains("stored as"), "the stored type is shown by the CLI with -v only:\n"+text);

        assertTrue(lineWith(lines, "\"8080\"").contains("<- in use"), text);
        assertTrue(lineWith(lines, "\"8080\"").contains("USER"), text);
        String rejected = lineWith(lines, "\"abc\"");
        assertTrue(rejected.contains("rejected:") && rejected.contains("USER") && !rejected.contains("in use"), text);
        assertFalse(lineWith(lines, "\"9090\"").contains("in use"), text);
        assertTrue(lineWith(lines, "\"9090\"").contains(hostDir.resolve("net.properties").toUri().toString()), "names the file:\n"+text);
        assertTrue(lineWith(lines, "\"80\"").contains("(schema default)"), text);
        assertEquals(1, lines.stream().filter(l->l.contains("<- in use")).count(), text);
        }

    @Test
    void secretValueRedactedLocationShown()
        {
        String text = ConfigUtil.traceKey(cfg, "password");
        assertFalse(text.contains("hunter2"), text);
        assertTrue(text.contains("[REDACTED]"), text);
        assertTrue(text.contains(hostDir.resolve("net.properties").toUri().toString()), "where it is stored stays visible:\n"+text);
        }

    @Test
    void keyNotInSchemaAndMissingKey()
        {
        assertTrue(lines(ConfigUtil.traceKey(cfg, "extra")).get(0).contains("not in the schema"));
        String missing = ConfigUtil.traceKey(cfg, "nothing/here");
        assertTrue(missing.contains("not set in any layer") && missing.contains("not in the schema"), missing);
        }

    @Test
    void overrideComesFirstAndRejectedOverrideIsShownNotThrown()
        {
        Configuration valid = ConfigUtil.withOverrides(cfg, Collections.singletonMap("port", "7070"));
        List<ConfigEntry> trace = valid.getEntryTrace("port");
        assertEquals(5, trace.size());
        assertNull(trace.get(0).getScope());
        assertNull(trace.get(0).getLocation());
        List<String> lines = lines(ConfigUtil.traceKey(valid, "port"));
        assertTrue(lines.get(1).contains("\"7070\"") && lines.get(1).contains("<- in use") && lines.get(1).contains("set in code"), lines.toString());

        Configuration invalid = ConfigUtil.withOverrides(cfg, Collections.singletonMap("port", "x1"));
        assertFalse(invalid.getEntryTrace("port").get(0).getValidationResult().isValid());
        List<String> invalidLines = lines(ConfigUtil.traceKey(invalid, "port"));
        assertTrue(invalidLines.get(1).contains("rejected:"), invalidLines.toString());
        assertTrue(lineWith(invalidLines, "\"8080\"").contains("<- in use"), invalidLines.toString());

        Configuration secretOverride = ConfigUtil.withOverrides(cfg, Collections.singletonMap("password", "s3cr3t"));
        String secretText = ConfigUtil.traceKey(secretOverride, "password");
        assertFalse(secretText.contains("s3cr3t"), secretText);
        assertTrue(lines(secretText).get(1).contains("[REDACTED]"), secretText);
        }

    @Test
    void remappedViewTracesTheSourceKey()
        {
        Configuration view = ConfigUtil.remapped(cfg, "", "svc/");
        List<ConfigEntry> trace = view.getEntryTrace("svc/port");
        assertEquals(cfg.getEntryTrace("port").size(), trace.size());
        assertEquals("port", trace.get(0).getKey(), "entries report the key they have in the source");
        assertTrue(ConfigUtil.traceKey(view, "svc/port").contains("<- in use"));
        }

    @Test
    void propertiesViewHasOneEntryWithoutScope()
        {
        Properties props = new Properties();
        props.setProperty("a", "1");
        Configuration view = ConfigUtil.fromProperties(props);
        assertEquals(1, view.getEntryTrace("a").size());
        assertTrue(view.getEntryTrace("b").isEmpty());
        List<String> lines = lines(ConfigUtil.traceKey(view, "a"));
        assertEquals(2, lines.size(), lines.toString());
        assertTrue(lines.get(1).contains(" - ") && lines.get(1).contains("<- in use"), lines.toString());
        }

    @Test
    void implementationThatCannotTraceShowsTheValueInUseWithANote()
        {
        Properties props = new Properties();
        props.setProperty("a", "1");
        Configuration noTrace = new PropertiesConfiguration(props)
            {
            @Override
            public List<ConfigEntry> getEntryTrace(String fullKey, EnumSet<ConfigScope> scopes)
                { throw new UnsupportedOperationException("no trace"); }
            };
        String text = ConfigUtil.traceKey(noTrace, "a");
        assertTrue(text.contains("full trace not supported"), text);
        assertTrue(text.contains("\"1\""), text);
        }
}
//___EOF___
