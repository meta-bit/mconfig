package org.metabit.platform.support.config.source.filesystem;

import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigFeatureBase;
import org.metabit.platform.support.config.ConfigFeatureInterface;

import java.util.List;

/**
 * mConfig settings (features) of the filesystem storage: which directories it searches, where it creates new files,
 * and how large a file it reads. Set them like core settings:
 * <pre>{@code
 * ConfigFactoryBuilder.create("ACME", "demoApp")
 *         .setFeature(FilesystemFeatures.ADDITIONAL_RUNTIME_DIRECTORIES, List.of("HOST:/etc/demoapp"))
 *         .build();
 * }</pre>
 * In the component file ({@code .config/<company>/<app>/mconfig.properties}) and in runtime settings they go by
 * their names, which start with {@value #PREFIX}: {@code FILES_ADDITIONAL_USER_DIRECTORIES=~/.demoapp}.
 * <p>
 * Since 0.9.2; before, these settings were part of {@link ConfigFeature}, under names without the prefix
 * ({@code ADDITIONAL_USER_DIRECTORIES}, {@code FILE_MAX_SIZE}, ...). The old names still work in the component file,
 * in runtime settings and with {@code setFeature(String, Object)}, with a deprecation warning; they are removed in
 * 0.9.10.
 *
 * @since 0.9.2
 */
public final class FilesystemFeatures
{
    /** the prefix of the names of these settings; owned by the capability {@value #CAPABILITY_ID}. */
    public static final String PREFIX = "FILES_";

    /** the capability that owns {@link #PREFIX}; only the filesystem module provides it. */
    public static final String CAPABILITY_ID = "files";

    /**
     * a list of additional directories for the filesystem storage to look in, for the RUNTIME scope or the scope
     * given.
     * <p>
     * Format: <code>[SCOPENAME ":"] PATH</code>, e.g. {@code "APPLICATION:C:/myconfig"} or simply {@code "/etc/myapp"}
     * (RUNTIME scope). Paths starting with {@code ./} are relative to the current working directory.
     * These get priority over the default directories of their respective scope (prepended to the search list).
     * Invalid or locally unavailable paths are ignored. {@code POLICY:} entries are refused outside test mode unless
     * {@link ConfigFeature#ALLOW_APPLICATION_POLICY_LOCATIONS} is set in code. Not used in test mode.
     * <p>
     * Formerly {@code ConfigFeature.ADDITIONAL_RUNTIME_DIRECTORIES}; the old name works until 0.9.10.
     */
    public static final ConfigFeatureInterface ADDITIONAL_RUNTIME_DIRECTORIES =
            new ConfigFeatureBase(PREFIX+"ADDITIONAL_RUNTIME_DIRECTORIES", ConfigFeature.ValueType.STRINGLIST);

    /**
     * a list of additional directories for the filesystem storage to look in, for the USER scope or the scope given.
     * <p>
     * Format: <code>[SCOPENAME ":"] PATH</code>, e.g. {@code "APPLICATION:C:/myconfig"} or simply {@code "~/.myapp"}
     * (USER scope). Paths starting with {@code ./} are relative to the current working directory.
     * These get priority over the default directories of their respective scope (prepended to the search list).
     * Invalid or locally unavailable paths are ignored. {@code POLICY:} entries are refused outside test mode unless
     * {@link ConfigFeature#ALLOW_APPLICATION_POLICY_LOCATIONS} is set in code. Not used in test mode.
     * <p>
     * Formerly {@code ConfigFeature.ADDITIONAL_USER_DIRECTORIES}; the old name works until 0.9.10.
     */
    public static final ConfigFeatureInterface ADDITIONAL_USER_DIRECTORIES =
            new ConfigFeatureBase(PREFIX+"ADDITIONAL_USER_DIRECTORIES", ConfigFeature.ValueType.STRINGLIST);

    /**
     * flag: the filesystem storage searches none of its standard directories (user, application, host, POLICY ones),
     * only those given in {@link #ADDITIONAL_RUNTIME_DIRECTORIES} and {@link #ADDITIONAL_USER_DIRECTORIES}.
     * For tools that look at one directory only, e.g. {@code mconfig --exclusive}. Other storages are not affected;
     * limit them with {@link ConfigFeature#STORAGE_TYPE_PRIORITIES} and
     * {@link ConfigFeature#STORAGE_TYPE_ALLOW_ALL_STORAGES}. Not used in test mode, which has its own directories.
     * <p>
     * Code only: it also leaves out the POLICY directories. Default: false.
     * <p>
     * Formerly {@code ConfigFeature.NO_DEFAULT_DIRECTORIES}; the old name works until 0.9.10.
     */
    public static final ConfigFeatureInterface NO_DEFAULT_DIRECTORIES =
            new ConfigFeatureBase(PREFIX+"NO_DEFAULT_DIRECTORIES", ConfigFeature.ValueType.BOOLEAN, null, Boolean.FALSE,
                    ConfigFeature.SettingLevel.CODE_ONLY);

    /**
     * the largest configuration or schema file read from the filesystem, in bytes. Default 16 MiB.
     * <p>
     * A larger file is refused as a whole, with a WARNING and an event; no partial layer. The bound is enforced while
     * reading, so a file that grows, or a link to an endless device, cannot exceed it. Runtime settings
     * ({@code MCONFIG_RUNTIME_FILES_MAX_SIZE}) and the component file may lower it; only code may raise it
     * ({@link ConfigFeature.SettingOverride#USE_MINIMUM}). JAR resources are not limited (they ship with the program).
     * <p>
     * Formerly {@code ConfigFeature.FILE_MAX_SIZE}; the old name works until 0.9.10, also as
     * {@code MCONFIG_RUNTIME_FILE_MAX_SIZE}.
     */
    public static final ConfigFeatureInterface MAX_SIZE =
            new ConfigFeatureBase(PREFIX+"MAX_SIZE", ConfigFeature.ValueType.NUMBER, 16*1024*1024)
                    // a limit against outside data: files and environment may tighten it, only code may loosen it
                    .withSettingOverride(ConfigFeature.SettingOverride.USE_MINIMUM);

    /**
     * Linux: where a new HOST-scope configuration file is created, when a write needs one. {@code OPT} (default):
     * {@code /etc/opt/<company>/<app>/}; {@code ETC}: {@code /etc/<app>/}, the traditional place of distribution
     * packages. Only where new files go; which files win when reading is not changed ({@code /etc/<app>/} stays the
     * lowest HOST location). If the directory cannot be used, mConfig tries the other writable HOST locations,
     * highest-ranked first. Other values: as {@code OPT}, with a WARNING.
     * <p>
     * Why {@code OPT} by default: the company name avoids collisions between vendors' programs of the same name, and
     * the location ranks above {@code /etc/<app>/}. XDG defines no place for writing system-wide configuration.
     * <p>
     * Formerly {@code ConfigFeature.FILE_HOST_CREATE_LOCATION}; the old name works until 0.9.10.
     */
    public static final ConfigFeatureInterface HOST_CREATE_LOCATION =
            new ConfigFeatureBase(PREFIX+"HOST_CREATE_LOCATION", ConfigFeature.ValueType.STRING, "OPT");

    /**
     * Linux: read the directories systemd announces in {@code $CONFIGURATION_DIRECTORY} (unit setting
     * {@code ConfigurationDirectory=}). Default: true. Configuration files are read directly from such a directory
     * ({@code /etc/shop/network.properties}); it ranks above the other directories of its scope. Scope from the path:
     * under {@code /etc} HOST, under the user's home USER (user units); others are ignored.
     * <p>
     * Guards, all of which must hold: not in test mode and not with {@link #NO_DEFAULT_DIRECTORIES}; the process is
     * the unit's main process ({@code $SYSTEMD_EXEC_PID} is the own process ID; children inheriting the variable
     * don't use it); the directory and its parents are owned by root (HOST) or the current user (USER) and not
     * writable by group or others, checked again before each read. A best effort from Java: ACLs, mounts in namespaces and security labels are not
     * seen; see the security page of the documentation. Set to false where that is not enough.
     */
    public static final ConfigFeatureInterface SYSTEMD_CONFIGURATION_DIRECTORY =
            new ConfigFeatureBase(PREFIX+"SYSTEMD_CONFIGURATION_DIRECTORY", ConfigFeature.ValueType.BOOLEAN, Boolean.TRUE);

    /**
     * the installation's folder for the APPLICATION scope, instead of the one mConfig detects: mConfig then searches
     * {@code <dir>/.config/<app>/<subPath>} and {@code <dir>/<app>/<subPath>} there, on every operating system.
     * Default: unset.
     * <p>
     * Without it, mConfig looks for the folder the program was started from (on Windows and macOS): a jpackage
     * launcher's folder, a native executable's folder, the folder of the JAR started (a folder named {@code lib}
     * stands for its parent). It finds none for programs started from a class folder (IDE, {@code mvn exec}), inside
     * a container such as a servlet container, or from a jlink image; set this setting for such cases, or for
     * launchers mConfig doesn't recognise.
     * <p>
     * Absolute paths only, without {@code ..}; other values are ignored with a WARNING. Not used in test mode or with
     * {@link #NO_DEFAULT_DIRECTORIES}. Whoever can write to that folder overrides HOST values (see the security page
     * of the documentation). Set in code, in the component file, or, if the application delegates runtime settings,
     * as {@code MCONFIG_RUNTIME_FILES_APPLICATION_DIRECTORY}.
     *
     * @since 0.9.2
     */
    public static final ConfigFeatureInterface APPLICATION_DIRECTORY =
            new ConfigFeatureBase(PREFIX+"APPLICATION_DIRECTORY", ConfigFeature.ValueType.STRING);

    /** all settings of this module. */
    public static final List<ConfigFeatureInterface> ALL = List.of(ADDITIONAL_RUNTIME_DIRECTORIES,
            ADDITIONAL_USER_DIRECTORIES, NO_DEFAULT_DIRECTORIES, MAX_SIZE, HOST_CREATE_LOCATION,
            SYSTEMD_CONFIGURATION_DIRECTORY, APPLICATION_DIRECTORY);

    private FilesystemFeatures() { }
}
//___EOF___
