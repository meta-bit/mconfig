package org.metabit.testing.platform.support.config.test.agreement;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * agreement test (MLIB-160): mConfig's own schema format judges a value twice, when it is written ({@code put()}) and
 * when it is read from a file. Both must give the same verdict: a value {@code put()} accepts must be readable again,
 * and a value the read path rejects must not be writable. Before, only each path was tested on its own.
 * <p>
 * Schema: {@code src/test/resources/.config/agreement/schema/checked.mconfig-schema.json}. Values are the text a user
 * types into a file or passes as a string; no leading or trailing spaces ({@code TRIM_TEXTVALUE_SPACES} trims those on
 * read only, by design).
 */
class SchemaReadWriteAgreementTest
{
    private static final String CONFIG = "checked";

    @TempDir
    Path dir;

    static Map<String, List<String>> candidates()
        {
        Map<String, List<String>> c = new LinkedHashMap<>();
        c.put("port",    List.of("8080", "1024", "65535", "1023", "65536", "80", "-1", "0x1F90", "8080.0", "8e3", "+8080", "abc", ""));
        c.put("small",   List.of("0", "255", "256", "-1", "12.5"));
        c.put("ratio",   List.of("0.75", "1", "-3", "1e-3", "NaN", "Infinity", "1,5", "x"));
        c.put("level",   List.of("INFO", "info", "TRACE", "INFO|WARN", ""));
        c.put("levels",  List.of("INFO", "INFO,WARN", "INFO, WARN", "INFO,TRACE", ""));
        c.put("flag",    List.of("true", "false", "TRUE", "yes", "no", "on", "1", "0", "maybe", ""));
        c.put("name",    List.of("app", "my-app2", "App", "2app", "a_b", ""));
        c.put("url",     List.of("https://example.org/x?y=1", "mailto:a@b.c", "relative/path", "http://exa mple.org", "::", ""));
        c.put("timeout", List.of("PT5S", "PT0.5S", "P1D", "5s", "5", "-PT1S", ""));
        c.put("day",     List.of("2026-12-05", "2026-02-30", "05.12.2026", "2026-12-05T10:00:00", ""));
        c.put("hosts",   List.of("a", "a,b", "a,b,c", ""));
        return c;
        }

    @Test
    void writeAndReadGiveTheSameVerdict() throws Exception
        {
        List<String> disagreements = new ArrayList<>();
        int checked = 0;
        for (Map.Entry<String, List<String>> e : candidates().entrySet())
            {
            for (String value : e.getValue())
                {
                boolean writeAccepts = writeAccepts(e.getKey(), value);
                boolean readAccepts = readAccepts(e.getKey(), value);
                checked++;
                if (writeAccepts != readAccepts)
                    { disagreements.add(e.getKey() + "=\"" + value + "\": put() " + verdict(writeAccepts) + ", read " + verdict(readAccepts)); }
                }
            }
        assertTrue(checked > 60, "too few values checked: " + checked);
        assertTrue(disagreements.isEmpty(), disagreements.size() + " disagreements:\n  " + String.join("\n  ", disagreements));
        }

    /** the schema is loaded at all: a clearly invalid value is refused on both paths (else the test proves nothing). */
    @Test
    void schemaIsInEffect() throws Exception
        {
        assertTrue(!writeAccepts("port", "abc") && !readAccepts("port", "abc"), "schema not applied");
        assertTrue(writeAccepts("port", "8080") && readAccepts("port", "8080"), "valid value refused");
        }

    private static String verdict(boolean accepted)
        { return accepted ? "accepts" : "rejects"; }

    private boolean writeAccepts(String key, String value) throws Exception
        {
        Path target = Files.createTempDirectory(dir, "write");
        try (ConfigFactory factory = builder(target).build())
            {
            Configuration cfg = factory.getConfig(CONFIG);
            try
                {
                cfg.put(key, value, ConfigScope.USER);
                return true;
                }
            catch (ConfigException ex)
                { return false; }
            }
        }

    private boolean readAccepts(String key, String value) throws Exception
        {
        Path source = Files.createTempDirectory(dir, "read");
        Properties p = new Properties();
        p.setProperty(key, value);
        try (OutputStream out = Files.newOutputStream(source.resolve(CONFIG + ".properties")))
            { p.store(out, null); }
        try (ConfigFactory factory = builder(source).build())
            {
            Configuration cfg = factory.getConfig(CONFIG);
            return cfg.getConfigEntryFromFullKey(key, EnumSet.of(ConfigScope.USER)) != null;
            }
        }

    private static ConfigFactoryBuilder builder(Path userDir) throws ConfigCheckedException
        {
        return ConfigFactoryBuilder.create("agreement", "schema")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(userDir.toString()))
                // both Kubernetes modules are on this class path; neither is needed here
                .setFeature(ConfigFeature.DISABLED_MODULE_IDS, List.of(KubernetesModulesAgreementTest.NATIVE_MODULE, KubernetesModulesAgreementTest.FABRIC8_MODULE))
                .setFeature(ConfigFeature.EXCEPTION_ON_MISSING_ENTRY, false);
        }
}
//___EOF___
