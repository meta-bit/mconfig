package org.metabit.testing.platform.support.config.test.formats;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The merge rule documented in "2.3 Priorities and Hierarchies": a list from a higher-priority layer replaces the
 * whole list of lower layers (no appending, no merge directives); sections merge key by key. Realistic input: files
 * as a person writes them, one in HOST and one in USER.
 */
class ListOverrideAcrossLayersTest
{
    @TempDir
    Path hostDir;
    @TempDir
    Path userDir;

    private ConfigFactory factory() throws ConfigCheckedException
        {
        return ConfigFactoryBuilder.create("metabit", "ListOverrideIT")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.HOST, List.of(hostDir.toAbsolutePath().toString()))
                .setTestConfigPaths(ConfigScope.USER, List.of(userDir.toAbsolutePath().toString()))
                .build();
        }

    private void write(Path dir, String fileName, String... lines) throws Exception
        { Files.write(dir.resolve(fileName), List.of(lines), StandardCharsets.UTF_8); }

    @Test
    void yamlListIsReplacedWholeWhileSectionMergesPerKey() throws Exception
        {
        write(hostDir, "svc.yaml",
                "servers:",
                "  - a.example.org",
                "  - b.example.org",
                "server:",
                "  host: localhost",
                "  port: 8080");
        write(userDir, "svc.yaml",
                "servers:",
                "  - c.example.org",
                "server:",
                "  port: 9090");
        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("svc");
            assertEquals(List.of("c.example.org"), cfg.getListOfStrings("servers"));
            assertEquals(9090, cfg.getInteger("server/port"));
            assertEquals("localhost", cfg.getString("server/host"), "sections merge key by key");
            }
        }

    @Test
    void emptyYamlListClearsTheLowerList() throws Exception
        {
        write(hostDir, "empty.yaml",
                "servers:",
                "  - a.example.org",
                "  - b.example.org");
        write(userDir, "empty.yaml",
                "servers: []");
        try (ConfigFactory factory = factory())
            {
            assertEquals(List.of(), factory.getConfig("empty").getListOfStrings("servers"));
            }
        }

    @Test
    void propertiesListIsReplacedWhole() throws Exception
        {
        write(hostDir, "props.properties", "servers=a.example.org, b.example.org");
        write(userDir, "props.properties", "servers=c.example.org");
        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("props");
            assertEquals(List.of("c.example.org"), cfg.getListOfStrings("servers"));
            }
        }

    @Test
    void emptyPropertiesValueClearsTheLowerList() throws Exception
        {
        write(hostDir, "clear.properties", "servers=a.example.org, b.example.org");
        write(userDir, "clear.properties", "servers=");
        try (ConfigFactory factory = factory())
            {
            assertEquals(List.of(), factory.getConfig("clear").getListOfStrings("servers"));
            }
        }

    @Test
    void propertiesCommaSeparatedValueIsSplitAndTrimmed() throws Exception
        {
        write(hostDir, "split.properties", "servers=a.example.org, b.example.org,,");
        try (ConfigFactory factory = factory())
            {
            assertEquals(List.of("a.example.org", "b.example.org"), factory.getConfig("split").getListOfStrings("servers"));
            }
        }
}
//___EOF___
