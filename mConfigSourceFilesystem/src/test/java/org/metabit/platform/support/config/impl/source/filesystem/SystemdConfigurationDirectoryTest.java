package org.metabit.platform.support.config.impl.source.filesystem;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.ConfigFeatureInterface;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.source.filesystem.FilesystemFeatures;
import org.metabit.platform.support.config.spi.ConfigLoggers;
import org.metabit.platform.support.config.spi.ConfigToolContexts;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-204 follow-up: systemd's {@code $CONFIGURATION_DIRECTORY}. Read directly, highest in its scope, only for the
 * unit's main process and only if the directory passes the ownership check.
 */
class SystemdConfigurationDirectoryTest
{
    private static final long PID = 4242L;

    @TempDir
    Path tmp;

    private String savedHome;

    @BeforeEach
    void saveHome() { savedHome = System.getProperty("user.home"); }

    @AfterEach
    void restoreHome() { System.setProperty("user.home", savedHome); }

    // ---- helpers -----------------------------------------------------------------------------------------------

    private static final Set<PosixFilePermission> RWXR_XR_X = PosixFilePermissions.fromString("rwxr-xr-x");

    /** every path owned by root with 0755, except the given ones */
    private static DirectoryTrust.AttributeReader attributes(Map<Path, DirectoryTrust.Attributes> special)
        {
        return path->special.getOrDefault(path, new DirectoryTrust.Attributes(0, "root", RWXR_XR_X));
        }

    private static DirectoryTrust.AttributeReader allRoot()
        {
        return attributes(Collections.emptyMap());
        }

    private static FileConfigStorage storage(boolean enabled)
        {
        Map<ConfigFeatureInterface, Object> values = new HashMap<>();
        values.put(FilesystemFeatures.SYSTEMD_CONFIGURATION_DIRECTORY, enabled);
        ConfigFactoryContext ctx = ConfigToolContexts.builder().settings(FactorySettings.of(values)).logger(ConfigLoggers.none()).formats(new HashMap<>()).build();
        FileConfigStorage storage = new FileConfigStorage();
        storage.init(ctx);
        return storage;
        }

    private static List<ConfigStorageLocation> run(Map<String, String> env, DirectoryTrust.AttributeReader attrs, boolean enabled)
        {
        LinuxSearchPaths lsp = new LinuxSearchPaths(env::get, ()->PID, attrs);
        SearchLocationList list = new SearchLocationList();
        lsp.initSearchPaths(list, "ACME", "shop", null, storage(enabled));
        return list.getEntries();
        }

    private static List<ConfigStorageLocation> run(Map<String, String> env, DirectoryTrust.AttributeReader attrs)
        {
        return run(env, attrs, true);
        }

    private static Map<String, String> env(String dirs, String pid)
        {
        Map<String, String> env = new HashMap<>();
        if (dirs != null) env.put("CONFIGURATION_DIRECTORY", dirs);
        if (pid != null) env.put("SYSTEMD_EXEC_PID", pid);
        return env;
        }

    private static List<ConfigStorageLocation> inScope(List<ConfigStorageLocation> all, ConfigScope scope)
        {
        return all.stream().filter(l->l.getScope() == scope).collect(Collectors.toList());
        }

    private static boolean contains(List<ConfigStorageLocation> all, Path dir)
        {
        return all.stream().anyMatch(l->dir.equals(l.getHandle()));
        }

    /** a real directory directly below /etc, as ConfigurationDirectory= creates them */
    private static Path etcSubdirectory() throws IOException
        {
        Path etc = Paths.get("/etc");
        Assumptions.assumeTrue(Files.isDirectory(etc), "no /etc");
        try (Stream<Path> s = Files.list(etc))
            {
            Optional<Path> dir = s.filter(p->Files.isDirectory(p) && !Files.isSymbolicLink(p) && Files.isReadable(p)).sorted().findFirst();
            Assumptions.assumeTrue(dir.isPresent(), "no directory below /etc");
            return dir.get().toRealPath();
            }
        }

    // ---- HOST ----------------------------------------------------------------------------------------------------

    @Test
    void mainProcessWithTrustedDirectoryReadsItDirectlyAsHighestHost() throws IOException
        {
        Path dir = etcSubdirectory();
        List<ConfigStorageLocation> all = run(env(dir.toString(), Long.toString(PID)), allRoot());
        List<ConfigStorageLocation> host = inScope(all, ConfigScope.HOST);
        assertTrue(contains(host, dir), "read directly, without company/app appended: "+host);
        assertEquals(dir, host.get(host.size()-1).getHandle(), "ranks highest in HOST (registered last): "+host);
        assertEquals(LinuxSearchPaths.ORIGIN, host.get(host.size()-1).getOrigin(), "search-paths says where it came from");
        assertNull(host.get(0).getOrigin(), "the standard directories have no origin note");
        }

    @Test
    void notTheMainProcessIgnoresIt() throws IOException
        {
        Path dir = etcSubdirectory();
        assertFalse(contains(run(env(dir.toString(), "1"), allRoot()), dir), "inherited by a child process");
        assertFalse(contains(run(env(dir.toString(), null), allRoot()), dir), "no SYSTEMD_EXEC_PID: not started by systemd");
        }

    @Test
    void switchedOffIgnoresIt() throws IOException
        {
        Path dir = etcSubdirectory();
        assertFalse(contains(run(env(dir.toString(), Long.toString(PID)), allRoot(), false), dir));
        }

    @Test
    void untrustedOwnerOrWritableByOthersIsRefused() throws IOException
        {
        Path dir = etcSubdirectory();
        Map<Path, DirectoryTrust.Attributes> eve = new HashMap<>();
        eve.put(dir, new DirectoryTrust.Attributes(1000, "eve", RWXR_XR_X));
        assertFalse(contains(run(env(dir.toString(), Long.toString(PID)), attributes(eve)), dir), "not owned by root");

        Map<Path, DirectoryTrust.Attributes> groupWritable = new HashMap<>();
        groupWritable.put(dir, new DirectoryTrust.Attributes(0, "root", PosixFilePermissions.fromString("rwxrwxr-x")));
        assertFalse(contains(run(env(dir.toString(), Long.toString(PID)), attributes(groupWritable)), dir), "group-writable");

        Map<Path, DirectoryTrust.Attributes> parent = new HashMap<>();
        parent.put(dir.getParent(), new DirectoryTrust.Attributes(0, "root", PosixFilePermissions.fromString("rwxr-xrwx")));
        assertFalse(contains(run(env(dir.toString(), Long.toString(PID)), attributes(parent)), dir), "a parent writable by others");
        }

    @Test
    void etcItselfAndPathsOutsideAreIgnored() throws IOException
        {
        Assumptions.assumeTrue(Files.isDirectory(Paths.get("/etc")));
        assertFalse(contains(run(env("/etc", Long.toString(PID)), allRoot()), Paths.get("/etc")), "/etc itself is never read directly");
        Path outside = Files.createDirectories(tmp.resolve("other")).toRealPath();
        System.setProperty("user.home", Files.createDirectories(tmp.resolve("home")).toString());
        assertFalse(contains(run(env(outside.toString(), Long.toString(PID)), allRoot()), outside), "neither /etc nor home");
        }

    @Test
    void relativeOrDotDotEntriesAreRefused() throws IOException
        {
        Path dir = etcSubdirectory();
        String dotted = "/etc/../etc/"+dir.getFileName();
        List<ConfigStorageLocation> all = run(env("relative/dir:"+dotted, Long.toString(PID)), allRoot());
        assertFalse(contains(all, dir), "'..' refused even if it resolves to a trusted directory");
        }

    @Test
    void severalDirectoriesFirstRanksHighest() throws IOException
        {
        Path etc = Paths.get("/etc");
        Assumptions.assumeTrue(Files.isDirectory(etc));
        List<Path> dirs;
        try (Stream<Path> s = Files.list(etc))
            { dirs = s.filter(p->Files.isDirectory(p) && !Files.isSymbolicLink(p)).sorted().limit(2).collect(Collectors.toList()); }
        Assumptions.assumeTrue(dirs.size() == 2);
        Path a = dirs.get(0).toRealPath();
        Path b = dirs.get(1).toRealPath();
        List<ConfigStorageLocation> host = inScope(run(env(a+":"+b, Long.toString(PID)), allRoot()), ConfigScope.HOST);
        assertEquals(a, host.get(host.size()-1).getHandle(), "the first entry ranks highest: "+host);
        assertEquals(b, host.get(host.size()-2).getHandle(), host::toString);
        }

    /** checked again before every read: a directory that became group-writable delivers nothing, with an event */
    @Test
    void recheckBeforeEachReadRefusesADirectoryThatBecameWritable() throws Exception
        {
        Path dir = etcSubdirectory();
        Map<Path, DirectoryTrust.Attributes> state = new java.util.concurrent.ConcurrentHashMap<>();
        LinuxSearchPaths lsp = new LinuxSearchPaths(env(dir.toString(), Long.toString(PID))::get, ()->PID, attributes(state));
        SearchLocationList list = new SearchLocationList();
        FileConfigStorage storage = storage(true);
        lsp.initSearchPaths(list, "ACME", "shop", null, storage);
        ConfigStorageLocation location = list.getEntries().stream().filter(l->dir.equals(l.getHandle())).findFirst().orElseThrow();

        org.metabit.platform.support.config.ConfigEventList events = new org.metabit.platform.support.config.ConfigEventList(100);
        List<Object> added = new ArrayList<>();
        org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface cfg =
                (org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface) java.lang.reflect.Proxy.newProxyInstance(
                        getClass().getClassLoader(), new Class<?>[]{org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface.class},
                        (proxy, method, args)->
                            {
                            switch (method.getName())
                                {
                                case "getConfigName": return "shop";
                                case "getEvents": return events;
                                case "add": added.add(args[0]); return null;
                                case "isBootstrapLookup": return false;
                                case "getLayers": case "getSourceLocations": return new ArrayList<>();
                                default: return null;
                                }
                            });
        try
            {
            storage.updateConfigurationLayers("shop", location, cfg);
            assertTrue(events.stream().noneMatch(e->"FS_DISCOVERY_DIRECTORY_UNTRUSTED".equals(e.getDetailCode())), "trusted: read as usual");

            state.put(dir, new DirectoryTrust.Attributes(0, "root", PosixFilePermissions.fromString("rwxrwxr-x")));
            storage.updateConfigurationLayers("shop", location, cfg);
            assertTrue(events.stream().anyMatch(e->"FS_DISCOVERY_DIRECTORY_UNTRUSTED".equals(e.getDetailCode())
                                                   && e.getKind() == org.metabit.platform.support.config.ConfigEvent.Kind.SOURCE_UNAVAILABLE), events::toString);
            assertTrue(added.isEmpty(), "nothing delivered: the old layers are dropped by the reload");
            }
        finally
            {
            storage.close();
            }
        }

    // ---- USER (user units: $XDG_CONFIG_HOME/<name>) --------------------------------------------------------------

    @Test
    void userUnitDirectoryIsUserScopeOwnedByTheUser() throws IOException
        {
        Path home = Files.createDirectories(tmp.resolve("home")).toRealPath();
        Path dir = Files.createDirectories(home.resolve(".config").resolve("shop"));
        System.setProperty("user.home", home.toString());
        String me = System.getProperty("user.name");
        Map<Path, DirectoryTrust.Attributes> owned = new HashMap<>();
        owned.put(dir, new DirectoryTrust.Attributes(1000, me, RWXR_XR_X));
        owned.put(dir.getParent(), new DirectoryTrust.Attributes(1000, me, RWXR_XR_X));
        owned.put(home, new DirectoryTrust.Attributes(1000, me, RWXR_XR_X));
        List<ConfigStorageLocation> user = inScope(run(env(dir.toString(), Long.toString(PID)), attributes(owned)), ConfigScope.USER);
        assertTrue(contains(user, dir), user::toString);
        assertEquals(dir, user.get(user.size()-1).getHandle(), "ranks highest in USER: "+user);

        // another user's directory: refused. (Not "root" as the other user: CI agents run the build as root, and then
        // a root-owned directory is the user's own, rightly accepted.)
        Map<Path, DirectoryTrust.Attributes> othersDir = new HashMap<>(owned);
        othersDir.put(dir, new DirectoryTrust.Attributes(4242, "mconfig-test-other-user", RWXR_XR_X));
        assertFalse(contains(run(env(dir.toString(), Long.toString(PID)), attributes(othersDir)), dir), "the directory itself must be the user's");

        if (!"root".equals(me))
            {
            // root above the user's home is fine, but the directory itself owned by root is not the user's
            Map<Path, DirectoryTrust.Attributes> rootOwnedDir = new HashMap<>(owned);
            rootOwnedDir.put(dir, new DirectoryTrust.Attributes(0, "root", RWXR_XR_X));
            assertFalse(contains(run(env(dir.toString(), Long.toString(PID)), attributes(rootOwnedDir)), dir), "a root-owned directory is not the user's");
            }
        }

    // ---- the real attribute reader -------------------------------------------------------------------------------

    @Test
    void realReaderRefusesAUserOwnedDirectoryForHost() throws IOException
        {
        Assumptions.assumeFalse("root".equals(System.getProperty("user.name")), "running as root");
        Path dir = Files.createDirectories(tmp.resolve("mine")).toRealPath();
        String reason = new DirectoryTrust(DirectoryTrust.POSIX).check(dir, null);
        assertNotNull(reason, "a directory of the current user is no HOST directory");
        }

    @Test
    void realReaderAcceptsEtcSubdirectory() throws IOException
        {
        Path dir = etcSubdirectory();
        Assumptions.assumeTrue(new DirectoryTrust(DirectoryTrust.POSIX).check(Paths.get("/etc"), null) == null, "/etc not root-owned here");
        DirectoryTrust.Attributes a = DirectoryTrust.POSIX.read(dir);
        Assumptions.assumeTrue("root".equals(a.owner) && !a.permissions.contains(PosixFilePermission.GROUP_WRITE)
                               && !a.permissions.contains(PosixFilePermission.OTHERS_WRITE), "unusual /etc subdirectory");
        assertNull(new DirectoryTrust(DirectoryTrust.POSIX).check(dir, null));
        assertEquals(Integer.valueOf(0), a.uid, "OpenJDK on Linux reports unix:uid");
        }
}
//___EOF___
