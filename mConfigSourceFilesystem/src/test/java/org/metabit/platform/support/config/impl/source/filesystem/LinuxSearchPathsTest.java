package org.metabit.platform.support.config.impl.source.filesystem;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigLoggers;
import org.metabit.platform.support.config.spi.ConfigToolContexts;
import org.metabit.platform.support.config.interfaces.ConfigFileFormatInterface;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

public class LinuxSearchPathsTest
    {
    @Test
    public void testEtcNotPoluted() throws Exception
        {
        Path tempDir = Files.createTempDirectory("mconfig_test_etc");
        try
            {
            // Create a dummy /etc structure
            Path etc = tempDir.resolve("etc");
            Files.createDirectories(etc);
            
            // Unrelated directory with .d (which FileConfigStorage picks up)
            Path unrelatedDir = etc.resolve("unrelated.d");
            Files.createDirectories(unrelatedDir);
            
            // Unrelated file with extension that matches our mock format
            Path unrelatedFile = etc.resolve("someconfig.properties");
            Files.createFile(unrelatedFile);

            FileConfigStorage storage = new FileConfigStorage();
            
            // Mock format
            ConfigFileFormatInterface mockFormat = new ConfigFileFormatInterface() {
                @Override public List<String> getFilenameExtensions() { return Collections.singletonList("properties"); }
                @Override public ConfigLayerInterface readStream(InputStream inputStream, ConfigStorageLocation location) { return null; }
                @Override public ConfigLayerInterface createFile(Path fileWithFullPath, ConfigStorageLocation location) { return null; }
                @Override public void writeFile(ConfigLayerInterface layer) {}
                @Override public String getFormatID() { return "PROPERTIES"; }
                @Override public boolean testComponent(org.metabit.platform.support.config.interfaces.FactorySettings configFactorySettings, ConfigLoggingInterface logger) { return true; }
            };

            
            Map<String, org.metabit.platform.support.config.interfaces.ConfigFormatInterface> formats = new HashMap<>();
            formats.put("PROPERTIES", mockFormat);
            
            ConfigFactoryContext ctx = ConfigToolContexts.builder().settings(FactorySettings.of(Map.of())).logger(ConfigLoggers.none()).formats(formats).build();
            storage.init(ctx);
            
            LinuxSearchPaths lsp = new LinuxSearchPaths();
            SearchLocationList searchList = new SearchLocationList();
            
            // This tests that our change works:
            // Instead of manually adding etc.toAbsolutePath().toString() which simulated the bug,
            // we now use LinuxSearchPaths to populate the searchList and verify our temp etc is NOT in there
            // or if it is, it's with the subdirectories.
            
            // We need to pass a "real" company and app name to lsp.initSearchPaths
            String company = "ACME";
            String app = "RoadRunner";
            
            // However, LinuxSearchPaths has hardcoded /etc. We cannot easily redirect it to our temp etc
            // unless we use a mock storage that we can monitor, or we just trust that by removing the 
            // calls to addPathToSearchList with just "/etc/", the problem is solved.
            
            // Let's refine the test to use the real LinuxSearchPaths and check what it ADDS.
            SearchLocationList realSearchList = new SearchLocationList();
            lsp.initSearchPaths(realSearchList, company, app, null, storage);
            
            for (ConfigStorageLocation loc : realSearchList.getEntries())
                {
                String locStr = loc.toLocationString();
                // It should NOT be exactly /etc/ or /etc or /etc/opt/ or /etc/opt
                // It should always have the app name or company name at the end (or both)
                assertFalse(locStr.equals("file:/etc/"), "Should not have plain /etc/ in search list: " + locStr);
                assertFalse(locStr.equals("file:/etc"), "Should not have plain /etc in search list: " + locStr);
                assertFalse(locStr.equals("file:/etc/opt/"), "Should not have plain /etc/opt/ in search list: " + locStr);
                assertFalse(locStr.equals("file:/etc/opt"), "Should not have plain /etc/opt in search list: " + locStr);
                }
            }
        finally
            {
            // cleanup
            deleteDirectory(tempDir.toFile());
            }
        }

    /**
     * the traditional /etc/&lt;app&gt;/ (read in 0.8.0-0.8.9, lost in 0.8.12) is searched again, as the lowest HOST
     * location: the newer conventions override it. A later entry in a scope's section ranks higher.
     */
    @Test
    public void traditionalEtcAppDirectoryIsLowestInHost()
        {
        List<String> host = hostLocations(new LinuxSearchPaths(), "ACME", "roadrunner");
        assertTrue(host.contains("/etc/roadrunner"), host.toString());
        assertEquals("/etc/roadrunner", host.get(0), "lowest in HOST: " + host);
        assertTrue(host.indexOf("/etc/roadrunner") < host.indexOf("/etc/opt/roadrunner"), host.toString());
        assertTrue(host.indexOf("/etc/roadrunner") < host.indexOf("/etc/opt/ACME/roadrunner"), host.toString());
        }

    @Test
    public void noPlainEtcForBlankApplicationName()
        {
        List<String> host = hostLocations(new LinuxSearchPaths(), "ACME", " ");
        assertFalse(host.contains("/etc"), host.toString());
        }

    /** a subdirectory applies to every location, the XDG_CONFIG_DIRS ones included (they lacked it before 0.9.1) */
    @Test
    public void subdirectoryAppliesToEveryHostLocation()
        {
        List<String> host = hostLocations(new LinuxSearchPaths(), "ACME", "roadrunner", "db");
        assertFalse(host.isEmpty());
        for (String location : host)
            { assertTrue(location.endsWith("/roadrunner/db"), "without the subdirectory: "+location+" in "+host); }
        }

    /** XDG spec: the first XDG_CONFIG_DIRS entry is the most important, so it must rank highest (registered last). */
    @Test
    public void firstXdgConfigDirRanksHighest()
        {
        // as an Ubuntu desktop session sets it
        LinuxSearchPaths lsp = new LinuxSearchPaths(name->"XDG_CONFIG_DIRS".equals(name) ? "/etc/xdg/xdg-ubuntu:/etc/xdg" : null);
        List<String> host = hostLocations(lsp, "ACME", "roadrunner");
        int ubuntu = host.indexOf("/etc/xdg/xdg-ubuntu/roadrunner");
        int plain = host.indexOf("/etc/xdg/roadrunner");
        assertTrue(ubuntu >= 0 && plain >= 0, host.toString());
        assertTrue(ubuntu > plain, "the first entry must be registered later, ranking higher: "+host);
        }

    /** the HOST locations the initializer registers, lowest first, as paths. */
    private static List<String> hostLocations(LinuxSearchPaths lsp, String company, String app)
        {
        return hostLocations(lsp, company, app, null);
        }

    private static List<String> hostLocations(LinuxSearchPaths lsp, String company, String app, String subDir)
        {
        FileConfigStorage storage = new FileConfigStorage();
        storage.init(ConfigToolContexts.builder().settings(FactorySettings.of(Map.of())).logger(ConfigLoggers.none()).formats(new HashMap<>()).build());
        SearchLocationList list = new SearchLocationList();
        lsp.initSearchPaths(list, company, app, subDir, storage);
        List<String> host = new ArrayList<>();
        for (ConfigStorageLocation loc : list.getEntries())
            {
            if (loc.getScope() == org.metabit.platform.support.config.ConfigScope.HOST)
                { host.add(String.valueOf(loc.getHandle())); }
            }
        return host;
        }

    private void deleteDirectory(File directory)
        {
        File[] allContents = directory.listFiles();
        if (allContents != null)
            {
            for (File file : allContents)
                {
                deleteDirectory(file);
                }
            }
        directory.delete();
        }
    }
