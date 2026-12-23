package org.metabit.platform.support.config.impl.source.filesystem;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.ConfigDiscoveryInfo;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigFileFormatInterface;
import org.metabit.platform.support.config.interfaces.ConfigFormatInterface;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigLoggers;
import org.metabit.platform.support.config.spi.ConfigToolContexts;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * since 0.9.1 (MLIB-197): listing configurations reports a file in a read-only location (macOS Preferences) as not
 * writeable, even where the file permissions would allow writing; what {@code mconfig list} shows agrees with what
 * core will do.
 */
class ReadOnlyLocationDiscoveryTest
{
    @Test
    void fileInReadOnlyLocationIsListedNotWriteable(@TempDir Path tempDir) throws IOException
        {
        ConfigFileFormatInterface format = new ConfigFileFormatInterface()
            {
            @Override public List<String> getFilenameExtensions() { return Collections.singletonList(".properties"); }
            @Override public ConfigLayerInterface readStream(InputStream inputStream, ConfigStorageLocation location) { return null; }
            @Override public ConfigLayerInterface createFile(Path fileWithFullPath, ConfigStorageLocation location) { return null; }
            @Override public void writeFile(ConfigLayerInterface layer) { }
            @Override public String getFormatID() { return "PROPERTIES"; }
            @Override public boolean testComponent(FactorySettings settings, ConfigLoggingInterface logger) { return true; }
            };
        Map<String, ConfigFormatInterface> formats = new HashMap<>();
        formats.put("PROPERTIES", format);
        FileConfigStorage storage = new FileConfigStorage();
        storage.init(ConfigToolContexts.builder().settings(FactorySettings.of(Map.of())).logger(ConfigLoggers.none()).formats(formats).build());

        Path readOnly = tempDir.resolve("ro");
        Path normal = tempDir.resolve("rw");
        assertTrue(readOnly.toFile().mkdirs() && normal.toFile().mkdirs());
        Files.write(readOnly.resolve("svc.properties"), List.of("a=1"));
        Files.write(normal.resolve("svc.properties"), List.of("a=1"));
        assertTrue(readOnly.resolve("svc.properties").toFile().canWrite(), "precondition: the file itself may be written");

        SearchLocationList list = new SearchLocationList();
        storage.addReadOnlyPathToSearchList(list, readOnly.toString(), ConfigScope.USER);
        storage.addPathToSearchList(list, normal.toString(), ConfigScope.USER);

        Set<ConfigDiscoveryInfo> inReadOnly = storage.listAvailableConfigurations(list.getEntries().get(0));
        assertEquals(1, inReadOnly.size(), inReadOnly.toString());
        assertFalse(inReadOnly.iterator().next().isWriteable(), "file in a read-only location: not writeable");

        Set<ConfigDiscoveryInfo> inNormal = storage.listAvailableConfigurations(list.getEntries().get(1));
        assertEquals(1, inNormal.size(), inNormal.toString());
        assertTrue(inNormal.iterator().next().isWriteable(), "control: file in an ordinary location is writeable");
        }
}
//___EOF___
