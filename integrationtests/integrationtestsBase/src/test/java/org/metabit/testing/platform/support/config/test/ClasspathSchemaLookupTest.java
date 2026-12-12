package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.metabit.platform.support.config.ConfigEntry;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.Configuration;

import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Application schemas on the class path (MLIB-184), from real JAR files: found also in a JAR without directory
 * entries, only at the factory's own levels ({@code .config/<company>/<app>/}, {@code .config/<app>/},
 * {@code .config/}), the most specific level winning.
 */
class ClasspathSchemaLookupTest
{
    private static final String SCHEMA = "[ {\"KEY\":\"port\",\"TYPE\":\"NUMBER\"},"
            +" {\"KEY\":\"host\",\"TYPE\":\"STRING\",\"DEFAULT\":\"%s\"},"
            +" {\"KEY\":\"password\",\"TYPE\":\"STRING\",\"SECRET\":true} ]";

    private static String schema(String hostDefault) { return String.format(SCHEMA, hostDefault); }

    /** a JAR with these entries; with or without entries for the directories, as some build tools write them. */
    private static Path jar(Path dir, boolean directoryEntries, Map<String, String> files) throws Exception
        {
        Path jar = dir.resolve(directoryEntries ? "with-dirs.jar" : "no-dirs.jar");
        try (OutputStream out = Files.newOutputStream(jar); ZipOutputStream zip = new ZipOutputStream(out))
            {
            TreeSet<String> dirs = new TreeSet<>();
            for (String name : files.keySet())
                {
                for (int i = name.indexOf('/'); i >= 0; i = name.indexOf('/', i+1))
                    { dirs.add(name.substring(0, i+1)); }
                }
            if (directoryEntries)
                {
                for (String d : dirs)
                    { zip.putNextEntry(new ZipEntry(d)); zip.closeEntry(); }
                }
            for (Map.Entry<String, String> f : files.entrySet())
                {
                zip.putNextEntry(new ZipEntry(f.getKey()));
                zip.write(f.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                }
            }
        return jar;
        }

    /** reads configuration "net" of company:app with the JAR on the class path (through the context class loader). */
    private static <T> T withNet(Path jar, String company, String app, java.util.function.Function<Configuration, T> check) throws Exception
        {
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        try (URLClassLoader loader = new URLClassLoader(new URL[]{jar.toUri().toURL()}, ClasspathSchemaLookupTest.class.getClassLoader()))
            {
            thread.setContextClassLoader(loader);
            try (ConfigFactory factory = ConfigFactoryBuilder.create(company, app)
                    .setTestMode(true)
                    .setFeature(ConfigFeature.USE_CONTEXT_CLASS_LOADER, true)
                    .setFeature(ConfigFeature.EXCEPTION_ON_MISSING_ENTRY, false)
                    .build())
                {
                return check.apply(factory.getConfig("net"));
                }
            }
        finally
            {
            thread.setContextClassLoader(previous);
            }
        }

    @ParameterizedTest(name = "directory entries: {0}")
    @ValueSource(booleans = {true, false})
    void ownSchemaIsFoundWithAndWithoutDirectoryEntries(boolean directoryEntries, @TempDir Path tmp) throws Exception
        {
        Map<String, String> files = new LinkedHashMap<>();
        files.put(".config/acmelookup/probe/net.properties", "port=8080\npassword=hunter2\n");
        files.put(".config/acmelookup/probe/net.mconfig-schema.json", schema("example.org"));
        Path jar = jar(tmp, directoryEntries, files);
        withNet(jar, "acmelookup", "probe", c->
            {
            assertEquals("8080", c.getString("port"), "the file is read");
            assertEquals("example.org", c.getString("host"), "the schema's DEFAULT applies");
            ConfigEntry password = c.getConfigEntryFromFullKey("password", null);
            assertNotNull(password);
            assertTrue(password.isSecret(), "SECRET from the schema: without it the password would be a plain value");
            return null;
            });
        }

    @Test
    void anotherComponentsSchemaDoesNotApply(@TempDir Path tmp) throws Exception
        {
        Map<String, String> files = new LinkedHashMap<>();
        files.put(".config/acmelookup/probe/net.properties", "port=8080\n");
        files.put(".config/othercompany/otherapp/net.mconfig-schema.json", schema("from-another-component"));
        Path jar = jar(tmp, true, files);
        withNet(jar, "acmelookup", "probe", c->
            {
            assertEquals("8080", c.getString("port"));
            assertNull(c.getString("host"), "a schema below another company's directory must not apply");
            assertTrue(c.getConfigSchema().getEntryKeys().isEmpty(), c.getConfigSchema().getEntryKeys().toString());
            return null;
            });
        }

    @ParameterizedTest(name = "directory entries: {0}")
    @ValueSource(booleans = {true, false})
    void mostSpecificLevelWins(boolean directoryEntries, @TempDir Path tmp) throws Exception
        {
        Map<String, String> files = new LinkedHashMap<>();
        files.put(".config/net.mconfig-schema.json", schema("generic"));
        files.put(".config/probe/net.mconfig-schema.json", schema("application"));
        files.put(".config/acmelookup/probe/net.mconfig-schema.json", schema("company-application"));
        Path jar = jar(tmp, directoryEntries, files);
        assertEquals("company-application", withNet(jar, "acmelookup", "probe", c->c.getString("host")));
        // another company with the same application name: the application level, then the generic one
        assertEquals("application", withNet(jar, "acmeother", "probe", c->c.getString("host")));
        assertEquals("generic", withNet(jar, "acmeother", "otherapp", c->c.getString("host")));
        }
}
//___EOF___
