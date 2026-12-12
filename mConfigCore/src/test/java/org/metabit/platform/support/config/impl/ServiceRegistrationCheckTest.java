package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-156: core's own service registration replaced by another module's (fat JAR with unmerged META-INF/services).
 * Since 0.9.0 (MLIB-169) the only registration is the module service file; per-kind files are no longer read and
 * get a warning when no module file sits next to them.
 */
class ServiceRegistrationCheckTest
{
    private static final String MODULE_IF   = "org.metabit.platform.support.config.interfaces.ConfigModuleInterface";
    private static final String STORAGE_IF  = "org.metabit.platform.support.config.interfaces.ConfigStorageInterface";
    private static final String CORE_MODULE = "org.metabit.platform.support.config.impl.CoreModule";
    private static final String FS_MODULE   = "org.metabit.platform.support.config.impl.source.filesystem.FilesystemModule";

    @TempDir
    Path tmp;

    @Test
    void coreRegistrationsPresentPass() throws IOException
        {
        writeCoreServiceFiles(tmp);
        try (URLClassLoader cl = isolatedLoader(tmp))
            {
            assertNull(ServiceRegistrationCheck.findMissingRegistrations(cl));
            }
        }

    @Test
    void separateJarsPass() throws IOException
        {
        // regular classpath: one service file per module, all visible
        Path core = Files.createDirectory(tmp.resolve("core"));
        Path fs = Files.createDirectory(tmp.resolve("fs"));
        writeCoreServiceFiles(core);
        writeServiceFile(fs, MODULE_IF, FS_MODULE);
        try (URLClassLoader cl = new URLClassLoader(new URL[]{core.toUri().toURL(), fs.toUri().toURL()}, null))
            {
            assertNull(ServiceRegistrationCheck.findMissingRegistrations(cl));
            }
        }

    @Test
    void currentClasspathPasses()
        {
        assertNull(ServiceRegistrationCheck.findMissingRegistrations(getClass().getClassLoader()));
        }

    @Test
    void replacedCoreFileIsReported() throws IOException
        {
        writeServiceFile(tmp, MODULE_IF, FS_MODULE); // the filesystem module's file replaced core's
        try (URLClassLoader cl = isolatedLoader(tmp))
            {
            String report = ServiceRegistrationCheck.findMissingRegistrations(cl);
            assertNotNull(report);
            assertTrue(report.startsWith("mConfig did not find all of its components, likely due to faulty JAR packaging"), report);
            assertTrue(report.contains(ServiceRegistrationCheck.DOCUMENTATION), report);
            assertTrue(report.contains("META-INF/services/"+MODULE_IF+" lacks "+CORE_MODULE), report);
            assertTrue(report.contains(tmp.toUri().toURL()+"META-INF/services/"+MODULE_IF), "names the surviving file: "+report);
            }
        }

    @Test
    void survivingCoreFileMissingOtherModuleIsReported() throws IOException
        {
        writeCoreServiceFiles(tmp);
        Path cls = tmp.resolve("org/metabit/platform/support/config/impl/source/filesystem/FilesystemModule.class");
        Files.createDirectories(cls.getParent());
        Files.write(cls, new byte[]{0});
        try (URLClassLoader cl = isolatedLoader(tmp))
            {
            String report = ServiceRegistrationCheck.findMissingRegistrations(cl);
            assertNotNull(report);
            assertTrue(report.startsWith("mConfig did not find all of its components, likely due to faulty JAR packaging"), report);
            assertTrue(report.contains("FilesystemModule"), report);
            }
        }

    /** a lost module registration is found by the module's class on the class path (MLIB-168). */
    @Test
    void lostModuleRegistrationIsReported() throws IOException
        {
        writeCoreServiceFiles(tmp);
        Path cls = tmp.resolve("org/metabit/platform/support/config/source/vault/VaultModule.class");
        Files.createDirectories(cls.getParent());
        Files.write(cls, new byte[]{0});
        try (URLClassLoader cl = isolatedLoader(tmp))
            {
            String report = ServiceRegistrationCheck.findMissingRegistrations(cl);
            assertNotNull(report);
            assertTrue(report.contains("ConfigModuleInterface lacks org.metabit.platform.support.config.source.vault.VaultModule"), report);
            }
        writeServiceFile(tmp, MODULE_IF, CORE_MODULE, "org.metabit.platform.support.config.source.vault.VaultModule");
        try (URLClassLoader cl = isolatedLoader(tmp))
            {
            assertNull(ServiceRegistrationCheck.findMissingRegistrations(cl));
            }
        }

    @Test
    void commentsAndBlankLinesAreIgnored() throws IOException
        {
        writeServiceFile(tmp, MODULE_IF, "# comment", "", CORE_MODULE+"  # trailing");
        try (URLClassLoader cl = isolatedLoader(tmp))
            {
            assertNull(ServiceRegistrationCheck.findMissingRegistrations(cl));
            }
        }

    /** MLIB-169: a module written for 0.8.x, with per-kind files only, is named in one warning. */
    @Test
    void lonePerKindServiceFileIsReported() throws IOException
        {
        Path core = Files.createDirectory(tmp.resolve("core"));
        Path old = Files.createDirectory(tmp.resolve("old"));
        writeCoreServiceFiles(core);
        writeServiceFile(old, STORAGE_IF, "com.example.OldStorage");
        try (URLClassLoader cl = new URLClassLoader(new URL[]{core.toUri().toURL(), old.toUri().toURL()}, null))
            {
            String warning = ServiceRegistrationCheck.findLonePerKindServiceFiles(cl);
            assertNotNull(warning);
            assertTrue(warning.contains(old.toUri().toURL()+"META-INF/services/"+STORAGE_IF), warning);
            assertTrue(warning.contains(ServiceRegistrationCheck.MIGRATION_PAGE), warning);
            assertFalse(warning.contains(core.toUri().toURL().toString()), "core has no per-kind file: "+warning);
            }
        }

    /** a per-kind file next to a module file is a harmless leftover; a merged single JAR has both in one place. */
    @Test
    void perKindFileNextToAModuleFileIsNotReported() throws IOException
        {
        writeCoreServiceFiles(tmp);
        writeServiceFile(tmp, STORAGE_IF, "com.example.LeftoverStorage");
        try (URLClassLoader cl = isolatedLoader(tmp))
            {
            assertNull(ServiceRegistrationCheck.findLonePerKindServiceFiles(cl));
            }
        }

    @Test
    void currentClasspathHasNoLonePerKindFiles()
        {
        assertNull(ServiceRegistrationCheck.findLonePerKindServiceFiles(getClass().getClassLoader()));
        }

    /** MLIB-169: first-party modules register their descriptor only; a per-kind file in the tree would be dead. */
    @Test
    void reactorModulesShipOnlyTheModuleServiceFile() throws IOException
        {
        Path repoRoot = Paths.get("..").toAbsolutePath().normalize();
        Assumptions.assumeTrue(Files.isDirectory(repoRoot.resolve("mConfigCore/src/main/resources/META-INF/services")),
                "not run inside the mConfig source tree");
        List<String> perKind = new ArrayList<>();
        try (DirectoryStream<Path> modules = Files.newDirectoryStream(repoRoot))
            {
            for (Path module : modules)
                {
                Path dir = module.resolve("src/main/resources/"+ServiceRegistrationCheck.SERVICES_PREFIX);
                if (!Files.isDirectory(dir))
                    { continue; }
                try (DirectoryStream<Path> files = Files.newDirectoryStream(dir))
                    {
                    for (Path f : files)
                        {
                        if (ServiceRegistrationCheck.PER_KIND_SERVICES.contains(f.getFileName().toString()))
                            { perKind.add(repoRoot.relativize(f).toString()); }
                        }
                    }
                }
            }
        assertEquals(Collections.emptyList(), perKind);
        }

    @Test
    void checkFailsByDefault() throws IOException
        {
        try (URLClassLoader cl = isolatedLoader(tmp))
            {
            List<String> warnings = new ArrayList<>();
            ConfigException e = assertThrows(ConfigException.class,
                    ()->ServiceRegistrationCheck.check(cl, new ConfigFactorySettings(), capturingLogger(warnings)));
            assertEquals(ConfigException.ConfigExceptionReason.JAVA_SERVICE_CONFIGURATION_ERROR, e.getReason());
            assertTrue(e.getMessage().contains("faulty JAR packaging"), e.getMessage());
            assertTrue(warnings.isEmpty());
            }
        }

    @Test
    void checkWarnsWhenAllowed() throws IOException
        {
        try (URLClassLoader cl = isolatedLoader(tmp))
            {
            ConfigFactorySettings settings = new ConfigFactorySettings();
            settings.setBoolean(ConfigFeature.ALLOW_INCOMPLETE_SERVICE_REGISTRATION, true);
            List<String> warnings = new ArrayList<>();
            assertDoesNotThrow(()->ServiceRegistrationCheck.check(cl, settings, capturingLogger(warnings)));
            assertEquals(1, warnings.size());
            assertTrue(warnings.get(0).contains("faulty JAR packaging"), warnings.get(0));
            }
        }

    // ---------------------------------------------------------------------------------------------------------

    private static URLClassLoader isolatedLoader(Path root) throws IOException
        {
        return new URLClassLoader(new URL[]{root.toUri().toURL()}, null); // bootstrap parent: sees none of the real service files
        }

    /**
     * the provider names in KNOWN_PROVIDERS are strings; a wrong one is never checked and fails silently.
     * This compares them, both ways, with the service files the reactor's modules ship.
     */
    @Test
    void knownProvidersMatchTheModulesServiceFiles() throws IOException
        {
        Path repoRoot = Paths.get("..").toAbsolutePath().normalize();
        Assumptions.assumeTrue(Files.isDirectory(repoRoot.resolve("mConfigCore/src/main/resources/META-INF/services")),
                "not run inside the mConfig source tree");
        for (Map.Entry<Class<?>, List<String>> entry : ServiceRegistrationCheck.KNOWN_PROVIDERS.entrySet())
            {
            String serviceFile = "src/main/resources/"+ServiceRegistrationCheck.SERVICES_PREFIX+entry.getKey().getName();
            Set<String> shipped = new TreeSet<>();
            try (DirectoryStream<Path> modules = Files.newDirectoryStream(repoRoot))
                {
                for (Path module : modules)
                    {
                    Path file = module.resolve(serviceFile);
                    if (Files.isRegularFile(file))
                        {
                        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8))
                            {
                            String name = line.replaceAll("#.*", "").trim();
                            if (!name.isEmpty())
                                {
                                shipped.add(name);
                                }
                            }
                        }
                    }
                }
            // core's own module is in CORE_PROVIDERS, not in KNOWN_PROVIDERS
            for (Class<?> core : ServiceRegistrationCheck.CORE_PROVIDERS.getOrDefault(entry.getKey(), Collections.<Class<?>>emptyList()))
                {
                shipped.remove(core.getName());
                }
            assertEquals(shipped, new TreeSet<>(entry.getValue()), "KNOWN_PROVIDERS for "+entry.getKey().getSimpleName());
            }
        }

    private static void writeCoreServiceFiles(Path root) throws IOException
        {
        for (Map.Entry<Class<?>, List<Class<?>>> e : ServiceRegistrationCheck.CORE_PROVIDERS.entrySet())
            {
            List<String> names = new ArrayList<>();
            e.getValue().forEach(c->names.add(c.getName()));
            writeServiceFile(root, e.getKey().getName(), names.toArray(new String[0]));
            }
        }

    private static void writeServiceFile(Path root, String iface, String... lines) throws IOException
        {
        Path file = root.resolve(ServiceRegistrationCheck.SERVICES_PREFIX+iface);
        Files.createDirectories(file.getParent());
        Files.write(file, Arrays.asList(lines), StandardCharsets.UTF_8);
        }

    private static ConfigLoggingInterface capturingLogger(List<String> warnings)
        {
        return (ConfigLoggingInterface) Proxy.newProxyInstance(ConfigLoggingInterface.class.getClassLoader(),
                new Class<?>[]{ConfigLoggingInterface.class}, (proxy, method, args)->
                    {
                    if (method.getName().equals("warn") && args != null && args.length == 1)
                        {
                        warnings.add((String) args[0]);
                        }
                    Class<?> rt = method.getReturnType();
                    if (rt == boolean.class) return Boolean.FALSE;
                    if (rt == int.class) return 0;
                    return null;
                    });
        }
}
//___EOF___
