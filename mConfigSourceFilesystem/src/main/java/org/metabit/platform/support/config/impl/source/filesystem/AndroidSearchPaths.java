package org.metabit.platform.support.config.impl.source.filesystem;

import org.metabit.platform.support.config.ConfigScope;

/**
 * Initializes Android search paths for config discovery.
 * <p/>
 * Android is special because it has strict sandboxing and specific directory structures.
 * Since we are a library and don't have direct access to the Android 'Context' object,
 * we rely on system properties and environment variables.
 * <p/>
 * Scopes on Android:
 * - USER/APPLICATION: Internal app files directory (/data/data/<package>/files/)
 * - USER: External files directory (/storage/emulated/0/Android/data/<package>/files/)
 * - SESSION: Cache directory (/data/data/<package>/cache/)
 * <p/>
 * Note: Android-specific paths are constructed using environment variables and system properties,
 * which might not be available in all Android environments.
 * Fallback to standard Linux paths (XDG/FHS) is provided for broader compatibility.
 * <p/>
 * <b>Not used</b> (since 0.9.2, when Android began to be detected): Android gets the Linux search paths until this class
 * has been reviewed on a device. Open points: the external-storage location (shared storage, writable by other apps on
 * Android 10 and older), the package name guessed from the application name, direct {@code System.getenv} calls, and
 * log lines quoting environment values without {@code LogSafe}.
 *
 * @TODO needs testing
 */
class AndroidSearchPaths implements SearchPathInitializer
    {
    private final LinuxSearchPaths linuxSearchPaths = new LinuxSearchPaths();

    @Override
    public void initSearchPaths(SearchLocationList searchList, String companyName, String applicationName, String subDir, FileConfigStorage storage)
        {
        // 1. Internal Storage - /data/user/0/<package>/files/ (or /data/data/<package>/files/)
        // We attempt to find the package name or use the applicationName as a fallback.
        // Android often sets "user.home" to "/data" or similar, which isn't very helpful on its own.
        // However, many Android JVM environments (like Termux or custom ones) might set it differently.

        // Standard Android doesn't give many useful system properties for paths without Context.
        // If we're running in a context where these are set (like some bridge or specialized runner):
        String androidDataDir = System.getenv("ANDROID_DATA"); // usually /data
        if (androidDataDir != null && !androidDataDir.isEmpty())
            {
            try
                {
                java.nio.file.Path androidPath = java.nio.file.Paths.get(androidDataDir).normalize();
                if (!androidPath.isAbsolute())
                    {
                    storage.logInfo("ANDROID_DATA is not an absolute path, ignoring: " + androidDataDir);
                    androidDataDir = "/data";
                    }
                else
                    {
                    androidDataDir = androidPath.toString();
                    }
                }
            catch (java.nio.file.InvalidPathException e)
                {
                storage.logInfo("ANDROID_DATA contains an invalid path, ignoring: " + androidDataDir);
                androidDataDir = "/data";
                }
            }
        else
            {
            androidDataDir = "/data";
            }

        String appInternalBase = androidDataDir + "/data/" + applicationName + "/files";

        // APPLICATION scope: internal app files
        storage.addPathToSearchList(searchList, appInternalBase, ConfigScope.APPLICATION, ".config", subDir);
        storage.addPathToSearchList(searchList, appInternalBase, ConfigScope.APPLICATION, subDir); //@TODO is duplicating USER scope (next line) useful?

        // USER scope: internal app files (as a fallback/alternative to application scope)
        storage.addPathToSearchList(searchList, appInternalBase, ConfigScope.USER, subDir);

        // 2. External Storage (Scoped) - /storage/emulated/0/Android/data/<package>/files/
        String externalStorage = System.getenv("EXTERNAL_STORAGE"); // usually /storage/emulated/0
        if (externalStorage != null && !externalStorage.isEmpty())
            {
            try
                {
                java.nio.file.Path extPath = java.nio.file.Paths.get(externalStorage).normalize();
                if (extPath.isAbsolute())
                    {
                    String appExternalBase = extPath.toString() + "/Android/data/" + applicationName + "/files";
                    storage.addPathToSearchList(searchList, appExternalBase, ConfigScope.USER, ".config", subDir);
                    storage.addPathToSearchList(searchList, appExternalBase, ConfigScope.USER, subDir);
                    }
                else
                    {
                    storage.logInfo("EXTERNAL_STORAGE is not an absolute path, ignoring: " + externalStorage);
                    }
                }
            catch (java.nio.file.InvalidPathException e)
                {
                storage.logInfo("EXTERNAL_STORAGE contains an invalid path, ignoring: " + externalStorage);
                }
            }

        // 3. SESSION scope: cache directory
        String appCacheBase = androidDataDir + "/data/" + applicationName + "/cache";
        storage.addPathToSearchList(searchList, appCacheBase, ConfigScope.SESSION, ".config", subDir);

        // 4. Fallback to Linux-style paths in case we're in a more open environment (like Termux)
        linuxSearchPaths.initSearchPaths(searchList, companyName, applicationName, subDir, storage);
        }
    }
//___EOF___
