package org.metabit.platform.support.config.impl.source.kubernetes;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.source.kubernetes.KubernetesFeatures;
import org.metabit.platform.support.config.source.mounted.MountedDirectoryStorage;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * a mounted ConfigMap is read as a configuration directory: only keys named like a configuration file
 * ({@code network.properties}) are read. A plain key ({@code log_level}) is not read, and since 0.9.2 reported: one
 * WARNING and one {@code IGNORED} event (detail code {@code MOUNTED_KEY_IGNORED}) per key, naming it (README "Mounted
 * ConfigMap volumes work differently"). The layout is the kubelet's: each key a symbolic link to {@code ..data/<key>},
 * {@code ..data} a link to a timestamped directory; those entries are not reported.
 */
class MountedPlainKeyTest
{
    @Test
    void plainKeyInMountedConfigMapIsNotReadButReported(@TempDir Path tmp) throws Exception
        {
        Path mount = Files.createDirectory(tmp.resolve("config"));
        Path version = Files.createDirectory(mount.resolve("..2026_12_28_01_00_00.000000001"));
        Files.write(version.resolve("network.properties"), Collections.singletonList("port=8080"), StandardCharsets.UTF_8);
        Files.write(version.resolve("log_level"), "debug".getBytes(StandardCharsets.UTF_8)); // kubelet: no newline added
        Files.createSymbolicLink(mount.resolve("..data"), Paths.get(version.getFileName().toString()));
        Files.createSymbolicLink(mount.resolve("network.properties"), Paths.get("..data", "network.properties"));
        Files.createSymbolicLink(mount.resolve("log_level"), Paths.get("..data", "log_level"));
        assertEquals("debug", new String(Files.readAllBytes(mount.resolve("log_level")), StandardCharsets.UTF_8), "layout check");

        PrintStream oldErr = System.err;
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        List<ConfigEvent> ignored = new ArrayList<>();
        List<String> otherEvents = new ArrayList<>();
        java.util.Set<ConfigDiscoveryInfo> listed;
        System.setErr(new PrintStream(log, true, StandardCharsets.UTF_8.name()));
        try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", "plainKeyApp")
                .setTestMode(true)
                .setFeature(KubernetesFeatures.BYPASS_TEST, true)
                .setFeature(ConfigFeature.LOGGING_REDIRECT_TARGET, "stderr")
                .setFeature(ConfigFeature.LOGLEVEL_NUMBER, 5) // everything, debug included
                .setFeature(ConfigFeature.EVENTS_DETAIL_LEVEL, "FAILURES_ONLY") // the report must pass the strictest level
                .setTestConfigPaths(ConfigScope.USER, Collections.singletonList(
                        MountedVolumesRankTest.bootstrapDir(tmp, mount, tmp.resolve("no-secrets")).toString()))
                .build())
            {
            Configuration network = factory.getConfig("network");
            assertEquals(8080, network.getInteger("port"), "the file key is read");
            ConfigEntry port = network.getConfigEntryFromFullKey("port", null);
            assertTrue(port.getLocation().toLocationString().contains(KubernetesConfigStorage.MOUNTS_STORAGE_ID), port.getLocation().toLocationString());

            assertNull(network.getConfigEntryFromFullKey("log_level", null), "not an entry of the configuration beside it");
            listed = factory.listAvailableConfigurations(); // not a configuration of its own either (checked below)

            for (ConfigEvent e : factory.getEvents())
                {
                if (e.getKind() == ConfigEvent.Kind.IGNORED)
                    { ignored.add(e); }
                else
                    { otherEvents.add(e.getKind()+" "+e.getDetailCode()+" "+e.getMessage()); }
                }
            }
        finally
            { System.setErr(oldErr); }

        String logText = new String(log.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(logText.contains("adding mounted directory"), "the log capture works:\n"+logText);
        for (ConfigDiscoveryInfo info : listed)
            { assertNotEquals("log_level", info.getConfigName(), "not listed as a configuration"); }

        assertEquals(1, ignored.size(), "one event for the one plain key, none for the file key or the kubelet's entries: "+ignored+" / others: "+otherEvents);
        ConfigEvent event = ignored.get(0);
        assertEquals(ConfigEvent.Severity.WARNING, event.getSeverity());
        assertEquals(MountedDirectoryStorage.DETAIL_PLAIN_KEY_IGNORED, event.getDetailCode());
        assertEquals(mount.resolve("log_level").toString(), event.getAttributes().get("resource"));
        assertEquals(ConfigScope.SESSION, event.getScope());
        assertTrue(event.getMessage().contains("log_level"), event.getMessage());
        assertFalse(event.getMessage().contains("debug"), "the key's value is not quoted: "+event.getMessage());
        assertTrue(event.getRemediationMessage().contains("network.properties"), "names the ways out: "+event.getRemediationMessage());
        assertTrue(event.getRemediationMessage().contains("API"), "names the ways out: "+event.getRemediationMessage());

        List<String> reports = new ArrayList<>();
        for (String line : logText.split("\\R"))
            {
            if (line.contains("is not read"))
                { reports.add(line); }
            }
        assertEquals(1, reports.size(), "one report, for the plain key only (not network.properties, ..data, ..<timestamp>):\n"+logText);
        assertTrue(reports.get(0).contains("log_level"), reports.get(0));
        assertTrue(reports.get(0).contains("WARN"), reports.get(0));
        }
}
//___EOF___
