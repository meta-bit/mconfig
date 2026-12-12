package org.metabit.platform.support.config.tool;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFactoryDiagnostics;
import org.metabit.platform.support.config.ModuleReport;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor.ContributionKind;
import org.metabit.platform.support.config.interfaces.StorageCategory;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** {@code mconfig modules} (MLIB-170 step 8): content from a real factory, and escaping of reasons in every format. */
class ModulesCommandTest
{
    /** a reason with outside text that tries to forge a second output line, and CSV/JSON syntax */
    private static final String HOSTILE = "boom\nFAKE: core accepted, \"x\"‮";

    private static ModuleReport hostileReport()
        {
        return new ModuleReport(ModuleReport.Status.COMPLETE,
                Collections.singletonList(new ModuleReport.Decision("evil-module", ContributionKind.STORAGE, "evil", false, HOSTILE)),
                Collections.singletonList(new ModuleReport.StorageRank("files", StorageCategory.LOCAL, false)),
                Collections.singletonList(new ModuleReport.StorageInstanceRecord("evil", "evil@"+HOSTILE, false, false, HOSTILE)));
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
    void humanOutputCannotBeForgedByAReason()
        {
        String out = capture(()->ModulesCommand.printHuman(hostileReport(), "acme", "shop"));
        for (String line : out.split("\n"))
            { assertFalse(line.startsWith("FAKE"), "a reason started a line of its own:\n"+out); }
        assertFalse(out.contains("‮"), "bidi control passed through");
        }

    @Test
    void csvKeepsOneRecordPerLineAndQuotes()
        {
        String out = capture(()->ModulesCommand.printCsv(hostileReport()));
        String[] lines = out.split("\n");
        assertEquals(4, lines.length, "header plus one line per record:\n"+out);
        assertTrue(lines[1].startsWith("decision,evil-module,storage,evil,refused,\""), lines[1]);
        assertTrue(lines[1].contains("\"\"x\"\""), "quotes doubled: "+lines[1]);
        }

    @Test
    void jsonEscapesReasons()
        {
        String json = OutputFormatter.toJson(ModulesCommand.toMap(hostileReport()));
        assertTrue(json.contains("boom\\nFAKE"), json);
        assertFalse(json.contains("boom\nFAKE"), json);
        }

    @Test
    void reportOfARealFactoryIsCompleteAndNamesCore() throws Exception
        {
        ConfigFactoryBuilder b = ConfigFactoryBuilder.create("metabit", "modulesCommandTest");
        b.setTestMode(true);
        try (ConfigFactory factory = b.build())
            {
            Map<String, Object> map = ModulesCommand.toMap(ConfigFactoryDiagnostics.of(factory));
            assertEquals("COMPLETE", map.get("status"));
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> decisions = (List<Map<String, Object>>) map.get("decisions");
            assertTrue(decisions.stream().anyMatch(d->"core".equals(d.get("module")) && Boolean.TRUE.equals(d.get("accepted"))), decisions.toString());
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> order = (List<Map<String, Object>>) map.get("storageOrder");
            assertFalse(order.isEmpty(), "storage order");
            String yaml = OutputFormatter.toYaml(map);
            String toml = OutputFormatter.toToml(map);
            assertTrue(yaml.contains("storageInstances") && toml.contains("storageInstances"));
            }
        }
}
//___EOF___
