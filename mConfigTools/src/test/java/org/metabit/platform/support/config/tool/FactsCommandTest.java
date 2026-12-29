package org.metabit.platform.support.config.tool;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFact;
import org.metabit.platform.support.config.ConfigFactKey;
import org.metabit.platform.support.config.ConfigFactKeyInterface;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFacts;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** {@code mconfig facts} (MLIB-158): content from a real factory, and escaping of outside values in every format. */
class FactsCommandTest
{
    /** a value from outside (an environment variable) that tries to forge a second line, and CSV/JSON syntax */
    private static final String HOSTILE = "web01\nFAKE: role=admin, \"x\"‮";

    /** facts as given, for the escaping tests */
    private static ConfigFacts factsOf(ConfigFact... list)
        {
        Map<String, ConfigFact> byKey = new LinkedHashMap<>();
        for (ConfigFact f : list)
            { byKey.put(f.getKey().getKey(), f); }
        return new ConfigFacts()
            {
            @Override public Optional<ConfigFact> get(ConfigFactKeyInterface key) { return Optional.ofNullable(byKey.get(key.getKey())); }
            @Override public Optional<ConfigFact> get(String key) { return Optional.ofNullable(byKey.get(key)); }
            @Override public Set<ConfigFactKeyInterface> keys()
                {
                Set<ConfigFactKeyInterface> keys = new LinkedHashSet<>();
                for (ConfigFact f : byKey.values())
                    { keys.add(f.getKey()); }
                return keys;
                }
            };
        }

    private static ConfigFacts hostile()
        {
        return factsOf(new ConfigFact(ConfigFactKey.HOST, HOSTILE, Collections.emptyList(), ConfigFact.Stability.STABLE,
                        ConfigFact.Level.EXPLICIT, "source-envvar", Collections.emptyList()),
                new ConfigFact(ConfigFactKey.ROLE, "billing", Collections.singletonList("billing"), ConfigFact.Stability.STABLE,
                        ConfigFact.Level.CLOUD, "kubernetes", Collections.singletonList("shipping")));
        }

    private static String capture(Runnable r)
        {
        PrintStream old = System.out;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buf, true, StandardCharsets.UTF_8));
        try
            { r.run(); }
        finally
            { System.setOut(old); }
        return buf.toString(StandardCharsets.UTF_8);
        }

    @Test
    void humanOutputShowsEverythingAndCannotBeForged()
        {
        String out = capture(()->FactsCommand.printHuman(hostile(), "acme", "shop"));
        for (String line : out.split("\n"))
            { assertFalse(line.startsWith("FAKE"), "a value started a line of its own:\n"+out); }
        assertFalse(out.contains("‮"), "bidi control passed through");
        assertTrue(out.contains("EXPLICIT by source-envvar, STABLE, no valid key form"), out);
        assertTrue(out.contains("CONFLICTED with [shipping]"), out);
        }

    @Test
    void csvKeepsOneRecordPerLineAndQuotes()
        {
        String out = capture(()->FactsCommand.printCsv(hostile()));
        String[] lines = out.split("\n");
        assertEquals(3, lines.length, "header plus one line per fact:\n"+out);
        assertTrue(lines[1].startsWith("host,\""), lines[1]);
        assertTrue(lines[1].contains("\"\"x\"\""), "quotes doubled: "+lines[1]);
        assertTrue(lines[2].endsWith(",true,shipping"), lines[2]);
        }

    @Test
    void jsonEscapesValues()
        {
        String json = OutputFormatter.toJson(FactsCommand.toList(hostile()));
        assertTrue(json.contains("web01\\nFAKE"), json);
        assertFalse(json.contains("web01\nFAKE"), json);
        assertTrue(json.contains("\"conflictingValues\""), json);
        }

    @Test
    void realFactoryShowsAssertedAndDetectedFacts() throws Exception
        {
        ConfigFactoryBuilder b = ConfigFactoryBuilder.create("metabit", "factsCommandTest");
        b.setTestMode(true);
        b.setFact(ConfigFactKey.ROLE, "billing");
        try (ConfigFactory factory = b.build())
            {
            List<Map<String, Object>> list = FactsCommand.toList(factory.getFacts());
            Map<String, Object> role = list.stream().filter(m->"role".equals(m.get("key"))).findFirst().orElseThrow(AssertionError::new);
            assertEquals("EXPLICIT", role.get("level"));
            assertEquals(Collections.singletonList("billing"), role.get("keyForms"));
            assertTrue(list.stream().anyMatch(m->"os".equals(m.get("key"))), "detected: "+list);
            String context = FactsCommand.contextLine(factory);
            assertTrue(context.startsWith("Context: host ") && context.endsWith(", test mode on"), context);
            }
        }
}
//___EOF___
