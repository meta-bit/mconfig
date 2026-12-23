package org.metabit.platform.support.config.impl.source.filesystem;

import org.metabit.platform.support.config.ConfigScope;

import java.util.function.Function;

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
    private final Function<String, String> environment;

    LinuxSearchPaths()
        { this(System::getenv); }

    /** @param environment the lookup for environment variables (for tests) */
    LinuxSearchPaths(final Function<String, String> environment)
        { this.environment = environment; }

    @Override
    public void initSearchPaths(SearchLocationList searchList, String companyName, String applicationName, String subDir, FileConfigStorage storage)
        {
        // HOST Scope on Linux. Registered lowest first: a later entry overrides an earlier one in the same scope.
        // New HOST files go to /etc/opt/<company>/<app> by default, to /etc/<app> with FILE_HOST_CREATE_LOCATION=ETC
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

        // relative to the current working directory the application was started from.
        storage.addAbsolutePathToSearchList(searchList, System.getProperty("user.dir"), ConfigScope.SESSION, ".config", applicationName, subDir);

        return;
        }
    }
//___EOF___
