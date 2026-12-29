package org.metabit.platform.support.config.impl.source.filesystem;

import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.spi.LogSafe;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Initializes Linux search paths for config discovery
 * <br/>
 *     LINUX OS family
 *     Standards:
 *          - XDG Base Directory Specification: specifications.freedesktop.org
 *          - Filesystem Hierarchy Standard (FHS): refspecs.linuxfoundation.org
 * <br/>
 * note: Linux uses HOST scope primarily. APPLICATION scope is atypical for linux.
 */
class LinuxSearchPaths implements SearchPathInitializer
    {
    /** the origin of a directory from {@code $CONFIGURATION_DIRECTORY} ({@code ConfigStorageLocation.getOrigin()}) */
    static final String ORIGIN = "systemd ConfigurationDirectory=";

    private final Function<String, String> environment;
    private final LongSupplier             ownPid;
    private final DirectoryTrust           trust;

    LinuxSearchPaths()
        { this(System::getenv); }

    /** @param environment the lookup for environment variables (for tests) */
    LinuxSearchPaths(final Function<String, String> environment)
        { this(environment, ()->ProcessHandle.current().pid(), DirectoryTrust.POSIX); }

    /**
     * @param environment the lookup for environment variables
     * @param ownPid      this process's ID
     * @param attributes  reads owner and permissions of a path (for tests)
     */
    LinuxSearchPaths(final Function<String, String> environment, final LongSupplier ownPid, final DirectoryTrust.AttributeReader attributes)
        {
        this.environment = environment;
        this.ownPid = ownPid;
        this.trust = new DirectoryTrust(attributes);
        }

    @Override
    public void initSearchPaths(SearchLocationList searchList, String companyName, String applicationName, String subDir, FileConfigStorage storage)
        {
        // HOST Scope on Linux. Registered lowest first: a later entry overrides an earlier one in the same scope.
        // New HOST files go to /etc/opt/<company>/<app> by default, to /etc/<app> with FILES_HOST_CREATE_LOCATION=ETC
        // (preferred creation location, since 0.9.1); the read order is the same either way.
        boolean createInEtc = storage.hostCreatesInEtc();

        // traditional location of distribution-packaged software (/etc/nginx/, /etc/postgresql/). Lowest in HOST, so
        // the newer conventions below take precedence; read so that existing installations keep working. Read in
        // 0.8.0-0.8.9, dropped unintentionally in 0.8.12, back since 0.9.0. Always with the application name: a
        // plain /etc/ is never searched.
        if (applicationName != null && !applicationName.trim().isEmpty())
            {
            if (createInEtc)
                { storage.addPreferredPathToSearchList(searchList, "/etc", ConfigScope.HOST, applicationName, subDir); }
            else
                { storage.addPathToSearchList(searchList, "/etc", ConfigScope.HOST, applicationName, subDir); }
            }

        // with check for XDG override
        String xdgDirs = environment.apply("XDG_CONFIG_DIRS");
        if (xdgDirs == null || xdgDirs.isEmpty())
            {
            xdgDirs = "/etc/xdg";
            }
        // the XDG spec: the first entry is the most important. Registered lowest first, so the list goes in reverse
        // (before 0.9.1 in list order, which made the last entry win).
        String[] xdgEntries = xdgDirs.split(":");
        for (int i = xdgEntries.length - 1; i >= 0; i--)
            {
            String path = xdgEntries[i];
            if (path == null || path.trim().isEmpty()) continue;
            storage.addAbsolutePathToSearchList(searchList, path.trim(), ConfigScope.HOST, applicationName, subDir);
            }

        /// In the field, one may also encounter `/etc/xdg/<config>.<extension>`.
        /// This should be deprecated, because it provokes collisions. ("/etc/xdg/database.yaml")
        /// = not supported by mConfig.

        // User settings directory: ~/.config/<companyName>/<appname>
        // with check for XDG override. XDG's write location for user configuration, so new USER files go here
        // (preferred creation location, since 0.9.1)
        String xdgUserConfig = environment.apply("XDG_CONFIG_HOME");
        if (xdgUserConfig != null && !xdgUserConfig.isEmpty())
            {
            // sanitize and validate path: ensure XDG_CONFIG_HOME is absolute and doesn't contain traversal
            try
                {
                java.nio.file.Path xdgPath = java.nio.file.Paths.get(xdgUserConfig).normalize();
                if (!xdgPath.isAbsolute())
                    {
                    storage.logInfo("XDG_CONFIG_HOME is not an absolute path, ignoring: " + xdgUserConfig);
                    storage.addPreferredPathToSearchList(searchList, System.getProperty("user.home"), ConfigScope.USER, ".config", companyName, applicationName, subDir);
                    }
                else
                    {
                    storage.addPreferredPathToSearchList(searchList, xdgPath.toString(), ConfigScope.USER, companyName, applicationName, subDir);
                    }
                }
            catch (java.nio.file.InvalidPathException e)
                {
                storage.logInfo("XDG_CONFIG_HOME contains an invalid path, ignoring: " + xdgUserConfig);
                storage.addPreferredPathToSearchList(searchList, System.getProperty("user.home"), ConfigScope.USER, ".config", companyName, applicationName, subDir);
                }
            }
        else
            {
            storage.addPreferredPathToSearchList(searchList, System.getProperty("user.home"), ConfigScope.USER, ".config", companyName, applicationName, subDir);
            }

        // User settings directory: ~/.<appname>
        storage.addPathToSearchList(searchList, System.getProperty("user.home"), ConfigScope.USER, "."+applicationName, subDir);

        // not official Linux FHS but allows for a cleaner structure; where new HOST files go by default
        if (createInEtc)
            { storage.addPathToSearchList(searchList, "/etc/opt", ConfigScope.HOST, companyName, applicationName, subDir); }
        else
            { storage.addPreferredPathToSearchList(searchList, "/etc/opt", ConfigScope.HOST, companyName, applicationName, subDir); }

        // this is the best place according to FHS for most cases.
        storage.addPathToSearchList(searchList, "/etc/opt", ConfigScope.HOST, applicationName, subDir);

        // Common for self-compiled or local admin software
        storage.addPathToSearchList(searchList, "/usr/local/etc", ConfigScope.HOST, applicationName, subDir);

        // systemd ConfigurationDirectory= (since 0.9.2): registered last, so it ranks highest in its scope
        if (storage.readsSystemdConfigurationDirectory())
            { addSystemdConfigurationDirectories(searchList, storage); }

        // relative to the current working directory the application was started from.
        storage.addAbsolutePathToSearchList(searchList, System.getProperty("user.dir"), ConfigScope.SESSION, ".config", applicationName, subDir);

        return;
        }

    /**
     * the directories of {@code $CONFIGURATION_DIRECTORY} (MLIB-204 follow-up): the unit file points there, so they
     * are "meant for us" and read directly, without company or application appended. Only for the unit's main
     * process, and only directories that pass {@link DirectoryTrust}. Several directories (colon-separated): the
     * first ranks highest.
     */
    void addSystemdConfigurationDirectories(SearchLocationList searchList, FileConfigStorage storage)
        {
        String dirs = environment.apply("CONFIGURATION_DIRECTORY");
        if ((dirs == null) || dirs.trim().isEmpty())
            { return; }
        String execPid = environment.apply("SYSTEMD_EXEC_PID");
        if ((execPid == null) || !execPid.trim().equals(Long.toString(ownPid.getAsLong())))
            {
            // inherited from a parent process (a helper or a CLI started by the service), or not started by systemd
            storage.logInfo("CONFIGURATION_DIRECTORY ignored: this process is not the main process of a systemd unit (SYSTEMD_EXEC_PID)");
            return;
            }
        Path home = realPathOrNull(System.getProperty("user.home"));
        String userName = System.getProperty("user.name");
        String[] entries = dirs.split(":");
        for (int i = entries.length-1; i >= 0; i--) // registered lowest first: the first entry ends up highest
            {
            String raw = entries[i].trim();
            if (raw.isEmpty())
                { continue; }
            Path dir;
            try
                { dir = Paths.get(raw); }
            catch (InvalidPathException e)
                {
                storage.logWarn("CONFIGURATION_DIRECTORY entry \""+LogSafe.text(raw)+"\" is not a valid path; ignored");
                continue;
                }
            if (!dir.isAbsolute() || containsDotDot(dir))
                {
                storage.logWarn("CONFIGURATION_DIRECTORY entry \""+LogSafe.text(raw)+"\" must be absolute, without '..'; ignored");
                continue;
                }
            Path real = realPathOrNull(raw);
            if (real == null)
                {
                storage.logWarn("CONFIGURATION_DIRECTORY entry \""+LogSafe.text(raw)+"\" does not exist or cannot be resolved; ignored");
                continue;
                }
            ConfigScope scope;
            String expectedUser;
            if (real.startsWith("/etc") && (real.getNameCount() > 1)) // below /etc; /etc itself is never read directly
                {
                scope = ConfigScope.HOST;
                expectedUser = null;
                }
            else if ((home != null) && real.startsWith(home) && !real.equals(home))
                {
                scope = ConfigScope.USER;
                expectedUser = userName;
                }
            else
                {
                storage.logInfo("CONFIGURATION_DIRECTORY entry \""+LogSafe.text(raw)+"\" is neither under /etc nor under the home directory; ignored");
                continue;
                }
            String reason = trust.check(real, expectedUser);
            if (reason != null)
                {
                storage.logWarn("CONFIGURATION_DIRECTORY entry \""+LogSafe.text(raw)+"\" not used: "+LogSafe.text(reason));
                continue;
                }
            storage.logInfo("systemd ConfigurationDirectory= "+LogSafe.text(real)+" added to the search list, scope "+scope);
            final Path checked = real;
            final String owner = expectedUser;
            // checked again before every read: a directory that became writable for others delivers nothing then
            storage.addAnnouncedDirectoryToSearchList(searchList, real, scope, ORIGIN, ()->recheck(checked, owner));
            }
        }

    /** the trust check before a read: the directory resolved anew (a link may have been swapped), then checked */
    private String recheck(Path dir, String expectedUser)
        {
        Path real = realPathOrNull(dir.toString());
        if (real == null)
            { return "it no longer exists or cannot be resolved"; }
        if (!real.equals(dir))
            { return "it now resolves to "+real; }
        return trust.check(real, expectedUser);
        }

    private static boolean containsDotDot(Path path)
        {
        for (Path element : path)
            {
            if ("..".equals(element.toString()))
                { return true; }
            }
        return false;
        }

    private static Path realPathOrNull(String raw)
        {
        if (raw == null)
            { return null; }
        try
            { return Paths.get(raw).toRealPath(); }
        catch (IOException|InvalidPathException|SecurityException e)
            { return null; }
        }
    }
//___EOF___
