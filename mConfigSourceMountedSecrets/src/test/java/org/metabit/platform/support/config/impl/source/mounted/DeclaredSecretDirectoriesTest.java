package org.metabit.platform.support.config.impl.source.mounted;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.ConfigFeatureInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.source.mounted.MountPoint;
import org.metabit.platform.support.config.source.mounted.MountedSecretsFeatures;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** MLIB-204 D2, D4, D5: the entry syntax of MOUNTED_SECRETS_DIRECTORIES, and what is refused. */
class DeclaredSecretDirectoriesTest
{
    private static final boolean WINDOWS = java.io.File.separatorChar == '\\';
    private static final String  ROOT    = WINDOWS ? "C:\\" : "/";

    private static final FactorySettings PRODUCTIVE = FactorySettings.of(Collections.emptyMap());

    private static String abs(String unixPath)
        {
        return WINDOWS ? "C:"+unixPath.replace('/', '\\') : unixPath;
        }

    /** collects warnings; the other methods do nothing */
    private static ConfigLoggingInterface warnings(List<String> sink)
        {
        return (ConfigLoggingInterface) java.lang.reflect.Proxy.newProxyInstance(DeclaredSecretDirectoriesTest.class.getClassLoader(),
                new Class<?>[]{ConfigLoggingInterface.class}, (proxy, method, args)->
                    {
                    if ("warn".equals(method.getName()) && (args != null) && (args.length > 0))
                        { sink.add(String.valueOf(args[0])); }
                    Class<?> r = method.getReturnType();
                    if (r == boolean.class) return false;
                    if (r == int.class) return 0;
                    if (r == String.class) return "test";
                    return null;
                    });
        }

    private static MountPoint parse(String entry)
        {
        return DeclaredSecretDirectories.parse(entry, PRODUCTIVE, null);
        }

    @Test
    void perConfigDirectoryDefaultsToSession()
        {
        MountPoint mp = parse(abs("/run/app-secrets"));
        assertNotNull(mp);
        assertEquals(Paths.get(abs("/run/app-secrets")), mp.getDirectory());
        assertEquals(ConfigScope.SESSION, mp.getScope());
        assertFalse(mp.isFlat());
        assertNull(mp.getNamePrefix());
        assertTrue(mp.isDeclared());
        }

    @Test
    void scopePrefixAndFlatBinding()
        {
        MountPoint mp = parse("HOST:admin="+abs("/run/secrets"));
        assertNotNull(mp);
        assertEquals(ConfigScope.HOST, mp.getScope());
        assertEquals("admin", mp.getBoundConfig());
        assertEquals(Paths.get(abs("/run/secrets")), mp.getDirectory());
        assertNull(mp.getNamePrefix(), "without a prefix the whole directory belongs to the configuration");
        assertEquals(ConfigScope.USER, parse("user:"+abs("/x")).getScope(), "scope names are case-insensitive");
        }

    @Test
    void trailingStarIsAFileNamePrefix()
        {
        MountPoint mp = parse("admin="+abs("/run/secrets/admin_*"));
        assertNotNull(mp);
        assertEquals(Paths.get(abs("/run/secrets")), mp.getDirectory());
        assertEquals("admin_", mp.getNamePrefix());
        assertEquals("admin", mp.getBoundConfig());
        // systemd LoadCredential=ID:/dir/ names the files ID_<file>
        MountPoint sd = parse("db="+abs("/run/credentials/app.service/db_*"));
        assertEquals("db_", sd.getNamePrefix());
        assertEquals(Paths.get(abs("/run/credentials/app.service")), sd.getDirectory());
        // a bare '*' is no prefix
        assertNull(parse("admin="+abs("/run/secrets/*")).getNamePrefix());
        // a root keeps its separator: "C:" alone would be drive-relative (review finding)
        assertEquals("/", DeclaredSecretDirectories.directoryPart("/x_*", 0));
        assertEquals("C:\\", DeclaredSecretDirectories.directoryPart("C:\\x_*", 2));
        assertEquals("/run", DeclaredSecretDirectories.directoryPart("/run/x_*", 4));
        assertEquals(Paths.get(ROOT), parse("admin="+ROOT+"admin_*").getDirectory());
        }

    @Test
    void equalsSignSplitsOnlyAfterAConfigurationName()
        {
        MountPoint mp = parse(abs("/data/a=b"));
        assertNotNull(mp);
        assertFalse(mp.isFlat(), "/data/a=b is a directory");
        assertEquals(Paths.get(abs("/data/a=b")), mp.getDirectory());
        assertEquals("my app", parse("my app="+abs("/s")).getBoundConfig(), "inner spaces are part of a configuration name");
        assertEquals("app.v2-x", parse(" app.v2-x = "+abs("/s")).getBoundConfig());
        }

    @Test
    void refusalsWarnAndGiveNothing()
        {
        List<String> warned = new ArrayList<>();
        ConfigLoggingInterface logger = warnings(warned);
        String[] refused = {
                "relative/dir",                          // relative
                "admin=relative",                        // relative, flat
                "./secrets",                             // working directory
                abs("/run/../etc/secrets"),              // '..' segment
                "admin="+abs("/run/secrets/a*b"),        // '*' not trailing
                "admin="+abs("/run/sec*rets/a_*"),       // more than one '*'
                abs("/run/secrets/admin_*"),             // prefix without a configuration
                "SESION:"+abs("/run/secrets"),           // misspelt scope
        };
        for (String entry : refused)
            {
            warned.clear();
            assertNull(DeclaredSecretDirectories.parse(entry, PRODUCTIVE, logger), entry);
            assertEquals(1, warned.size(), "one WARNING for "+entry+": "+warned);
            assertTrue(warned.get(0).startsWith("MOUNTED_SECRETS_DIRECTORIES entry"), warned.get(0));
            }
        assertNull(parse("   "), "blank entries are ignored");
        assertNull(parse(null));
        }

    @Test
    void policyNeedsTestModeOrTheCodeOnlyOptIn()
        {
        ConfigException e = assertThrows(ConfigException.class, ()->parse("POLICY:"+abs("/run/secrets")));
        assertEquals(ConfigException.ConfigExceptionReason.ARGUMENT_REFUSED, e.getReason());
        Map<ConfigFeatureInterface, Object> testMode = new HashMap<>();
        testMode.put(ConfigFeature.TEST_MODE, true);
        assertEquals(ConfigScope.POLICY, DeclaredSecretDirectories.parse("POLICY:"+abs("/run/secrets"), FactorySettings.of(testMode), null).getScope());
        Map<ConfigFeatureInterface, Object> optIn = new HashMap<>();
        optIn.put(ConfigFeature.ALLOW_APPLICATION_POLICY_LOCATIONS, true);
        assertNotNull(DeclaredSecretDirectories.parse("POLICY:"+abs("/run/secrets"), FactorySettings.of(optIn), null));
        }

    @Test
    void windowsDriveLetterIsNoScope()
        {
        if (!WINDOWS)
            { return; }
        MountPoint mp = parse("C:\\secrets");
        assertNotNull(mp);
        assertEquals(ConfigScope.SESSION, mp.getScope());
        }

    @Test
    void storageIsActiveOnlyWithAnEntry()
        {
        assertFalse(MountedSecretsModule.declared(PRODUCTIVE, null));
        Map<ConfigFeatureInterface, Object> blank = new HashMap<>();
        blank.put(MountedSecretsFeatures.DIRECTORIES, Arrays.asList("", "  "));
        assertFalse(MountedSecretsModule.declared(FactorySettings.of(blank), null));
        Map<ConfigFeatureInterface, Object> one = new HashMap<>();
        one.put(MountedSecretsFeatures.DIRECTORIES, Collections.singletonList(ROOT+"x"));
        assertTrue(MountedSecretsModule.declared(FactorySettings.of(one), null));
        assertEquals(MountedSecretsFeatures.DECLARED_STORAGE_ID, MountedSecretsModule.DECLARED_STORAGE_ID, "public constant and descriptor agree");
        }

    @Test
    void mountPointShowsPrefixAndBinding()
        {
        Path dir = Paths.get(abs("/run/secrets"));
        String sep = dir.getFileSystem().getSeparator();
        assertEquals(dir+sep+"admin_* (config admin)", MountPoint.declared(dir, null, "admin", "admin_").toString());
        assertEquals(dir+" (config admin)", MountPoint.declared(dir, null, "admin", null).toString());
        assertEquals(dir.toString(), MountPoint.platformDefault(dir).toString());
        assertThrows(IllegalArgumentException.class, ()->MountPoint.declared(dir, null, null, "x_"));
        }
}
//___EOF___
