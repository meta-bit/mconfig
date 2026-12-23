package org.metabit.platform.support.config.impl.source.filesystem;

import org.metabit.platform.support.config.ConfigScope;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * macOS search paths for config discovery.
 * <p>
 * API stability: <b>experimental</b>. May change or be removed at any time.
 * <p>
 * Sources (since 0.9.1):
 * <ul>
 *     <li>Apple, File System Programming Guide, "File System Basics", Table 1-3 (archived, 2018): Application Support
 *     holds "app-created data files, configuration files, templates"; its subdirectory is named after the bundle
 *     identifier "or your company". Preferences: "You should not create files in this directory yourself. Instead,
 *     use the NSUserDefaults class or CFPreferences API" - addressed to the app's code, mConfig included.</li>
 *     <li>Apple, "macOS Library Directory Details", Table A-1: the same for Preferences; resources the app needs go
 *     into the app bundle, modifiable copies into Application Support.</li>
 *     <li>Homebrew, Formula Cookbook: configuration of installed packages in {@code HOMEBREW_PREFIX/etc}, the prefix
 *     being {@code /opt/homebrew} on Apple Silicon and {@code /usr/local} on Intel.</li>
 *     <li>XDG Base Directory Specification: {@code ~/.config} when {@code XDG_CONFIG_HOME} is unset; common for
 *     command-line tools on macOS as well.</li>
 * </ul>
 * Within a scope, a later entry ranks higher. The Preferences directories are read, but mConfig never creates a file
 * there; reading them as plain directories is to be replaced by reading the preference domains (plist) properly.
 */
class MacOsSearchPaths implements SearchPathInitializer
    {
    @Override
    public void initSearchPaths(SearchLocationList searchList, String companyName, String applicationName, String subDir, FileConfigStorage storage)
        {
        String home = System.getProperty("user.home");

        // ---- USER scope, lowest first
        // read only: reserved to the preferences API; lowest, as it is to be replaced by proper plist reading
        storage.addReadOnlyPathToSearchList(searchList, home, ConfigScope.USER, "Library", "Preferences", companyName, applicationName, subDir);

        // XDG convention of command-line tools: $XDG_CONFIG_HOME if set and absolute, else ~/.config (as on Linux)
        Path xdgPath = null;
        String xdgUserConfig = System.getenv("XDG_CONFIG_HOME");
        if (xdgUserConfig != null && !xdgUserConfig.isEmpty())
            {
            try
                {
                Path candidate = Paths.get(xdgUserConfig).normalize();
                if (candidate.isAbsolute())
                    { xdgPath = candidate; }
                else
                    { storage.logInfo("XDG_CONFIG_HOME is not an absolute path, ignoring: "+xdgUserConfig); }
                }
            catch (java.nio.file.InvalidPathException e)
                {
                storage.logInfo("XDG_CONFIG_HOME contains an invalid path, ignoring: "+xdgUserConfig);
                }
            }
        // new USER files (preferred creation location, since 0.9.1): $XDG_CONFIG_HOME if the user set it, otherwise
        // Apple's Application Support
        if (xdgPath != null)
            { storage.addPreferredPathToSearchList(searchList, xdgPath.toString(), ConfigScope.USER, companyName, applicationName, subDir); }
        else
            { storage.addPathToSearchList(searchList, home, ConfigScope.USER, ".config", companyName, applicationName, subDir); }

        // Apple's location for an app's configuration files
        if (xdgPath != null)
            { storage.addPathToSearchList(searchList, home, ConfigScope.USER, "Library", "Application Support", companyName, applicationName, subDir); }
        else
            { storage.addPreferredPathToSearchList(searchList, home, ConfigScope.USER, "Library", "Application Support", companyName, applicationName, subDir); }

        // Unix dot directory, highest as on Linux
        storage.addPathToSearchList(searchList, home, ConfigScope.USER, "."+applicationName, subDir);

        // ---- HOST scope, lowest first
        storage.addReadOnlyPathToSearchList(searchList, "/Library/Preferences", ConfigScope.HOST, companyName, applicationName, subDir);
        // shared by all users; administrators may write; where new HOST files go (since 0.9.1)
        storage.addPreferredPathToSearchList(searchList, "/Library/Application Support", ConfigScope.HOST, companyName, applicationName, subDir);
        // Homebrew's etc: Intel prefix, then Apple Silicon prefix
        storage.addPathToSearchList(searchList, "/usr/local/etc", ConfigScope.HOST, applicationName, subDir);
        storage.addPathToSearchList(searchList, "/opt/homebrew/etc", ConfigScope.HOST, applicationName, subDir);

        // ---- APPLICATION scope: portable installations next to the JAR, laid out as on Windows
        try
            {
            Path appPath = Paths.get(FileConfigStorage.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path appDir = appPath.toFile().isDirectory() ? appPath : appPath.getParent();
            // inside an .app bundle the JAR's resources are the shipped defaults (PRODUCT); configuration goes to
            // Application Support, not into the bundle
            if (!isInsideAppBundle(appDir))
                {
                storage.addPathToSearchList(searchList, appDir.toString(), ConfigScope.APPLICATION, ".config", applicationName, subDir);
                storage.addPathToSearchList(searchList, appDir.toString(), ConfigScope.APPLICATION, applicationName, subDir);
                }
            }
        catch (URISyntaxException|SecurityException|NullPointerException ignored)
            {
            storage.logInfo("cannot determine application directory, skipping");
            }

        // ---- SESSION scope: working directory
        storage.addAbsolutePathToSearchList(searchList, System.getProperty("user.dir"), ConfigScope.SESSION, ".config", applicationName, subDir);
        return;
        }

    /**
     * @param dir a directory
     * @return true if it is inside a macOS application bundle ({@code <name>.app/Contents/...})
     */
    static boolean isInsideAppBundle(Path dir)
        {
        for (Path p = dir; p != null && p.getParent() != null; p = p.getParent())
            {
            Path name = p.getFileName();
            Path parentName = p.getParent().getFileName();
            if (name != null && parentName != null && "Contents".equals(name.toString()) && parentName.toString().endsWith(".app"))
                { return true; }
            }
        return false;
        }
    }
//___EOF___
