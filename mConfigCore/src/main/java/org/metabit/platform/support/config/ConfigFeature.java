package org.metabit.platform.support.config;

import org.metabit.platform.support.osdetection.OperatingSystem;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * features which can be set for mConfig
 * <p>
 * implementation note: any changes here must be reflected with default settings in ConfigFactoryBuilder.initDefaultSettings().
 *
 * @version $Id: $Id
 */
@SuppressWarnings("MagicNumber") // this is our enum where we *define* defaults. they belong here.
public enum ConfigFeature implements ConfigFeatureInterface
{
    /**
     * company, organization, or similar name for the entity creating/using the software for which we want configurations.
     * mandatory value, required by OS conventions.
     */
    COMPANY_NAME,           // string
    /**
     * name of the software for which we want configurations.
     * mandatory value, required by OS conventions.
     */
    APPLICATION_NAME,       // string
    /**
     * optional sub-paths (subdirectory or subdirectories, branches etc.)
     * to be applied below the APPLICATION layer for more detailed hierarchy.
     * Will be converted and applied by the ConfigSources depending on their
     * respective address scheme. Also, limitations depending on ConfigSource.
     * <p>
     * The common content pattern for this string is "subpath" for a single,
     * "subpath/secondsubpath" for two, "subpath/second/third" for three path
     * elements, and so on. use "" or null for none.
     * (regular) spaces are allowed in the names.
     *
     */
    SUB_PATH,
    /**
     * the user ID the program runs under. not necessarily the ID of the person using the software!
     */
    CURRENT_USER_ID,
    /**
     * Test mode can be disabled for specific builders, to increase security.
     * By default, your tests can simply set TEST_MODE to `true` and use test mode.
     * If you chose to do so for security reasons, you can disable test mode in your code explicitly.
     * Even if the test code tries to enable it, that will have no effect on the builder
     * configured to ignore it.
     */
    PERMIT_TEST_MODE, // Boolean, default: true
    /**
     * Activate the test mode. In test mode, instead of the normal hierarchy
     * of config sources, a replacement set is used which is searched for in
     * the standard software-project test resource folders.
     * <br/>
     * This flag can be activated via environment variables, too,
     * to better support Integration Testing.
     * For it to have any effect, PERMIT_TEST_MODE must be set.
     */
    TEST_MODE, // Boolean, default: false

    /**
     * test mode directories, with scope.
     * format, for ease of use: SCOPENAME ":" PATH
     * e.g. "USER:/~developer/mylocaltest" or "APPLICATION:/tmp/generatedautomatedtestingdir"
     * multiple entries per scope are possible, and used in order.
     */
    TESTMODE_DIRECTORIES,

    /**
     * environment variables for test mode: a map from variable name to value, set with
     * {@link ConfigFactoryBuilder#setTestEnvironment(Map)}. In test mode, the environment-variable source reads
     * these on top of the real environment; outside test mode they are ignored. Code only.
     */
    TEST_ENVIRONMENT,


    /**
     * maximum number of events to retain at the ConfigFactory level.
     */
    EVENTS_MAX_FACTORY,

    /**
     * allow creating missing directory paths when writing a configuration.
     * Boolean, default: false
     */
    CREATE_MISSING_PATHS,
    /**
     * maximum number of events to retain at the individual Configuration level.
     */
    EVENTS_MAX_CONFIGURATION,
    /**
     * filtering level for events to be recorded.
     * Allowed values: OFF, FAILURES_ONLY, NORMAL, VERBOSE
     */
    EVENTS_DETAIL_LEVEL,
    /**
     * maximum number of recent events to keep for de-duplication.
     */
    EVENTS_DEDUP_RECENT_LIMIT,


    /**
     * reduce logging output the library generates. works separately from the logging config.
     */
    QUIET, // Boolean

    /**
     * service module name of the logging module you want to use;
     * overriding automatic discovery.
     */
    LOGGING_TO_USE_IN_CONFIGLIB,
    /**
     * numerical loglevel, provided to the logging module.
     * Most logging modules have their own filter logic, and will ignore this;
     * but others, like the internal logger used with LOGGING_REDIRECT_TARGET, use this.
     * Suggested values: 0 none, 1 errors, 2 warnings, 3 info, 4 debug, 5 trace
     * (the mapping of the internal logger).
     * The actual meaning is mapped/determined by the respective logging module.
     * default: 4
     */
    LOGLEVEL_NUMBER, // integer


    /**
     * a list of additional directories for the filesystem storage to look in
     * for the RUNTIME scope.
     * <p>
     * Format: <code>[SCOPENAME ":"] PATH</code>
     * e.g. "APPLICATION:C:/myconfig" or simply "/etc/myapp" (defaults to RUNTIME scope)
     * <p>
     * paths starting with "./" as seen as relative to the current working directory.
     * These get priority over the default directories of their respective scope (prepended to search list).
     * Invalid or locally unavailable paths are ignored.
     */
    ADDITIONAL_RUNTIME_DIRECTORIES,
    /**
     * a list of additional directories for the filesystem storage to look in
     * for the USER scope.
     * <p>
     * Format: <code>[SCOPENAME ":"] PATH</code>
     * e.g. "APPLICATION:C:/myconfig" or simply "~/.myapp" (defaults to USER scope)
     * <p>
     * paths starting with "./" as seen as relative to the current working directory.
     * These get priority over the default directories of their respective scope (prepended to search list).
     * Invalid or locally unavailable paths are ignored.
     */
    ADDITIONAL_USER_DIRECTORIES,

    /**
     * when reading config *files*, this list is the order in which formats are tested for availability.
     * The entries are expected to match the value returned from ConfigFileFormatInterface.getFormatID().
     * <p>
     * Known issue (0.9.0, MLIB-182, to be resolved before 1.0): every listed format whose extension matches reads the
     * file and adds a layer of its own, and within one directory a format later in the list ranks higher. The intention
     * is that earlier entries take precedence, and that only one format reads a file.
     * <p>
     * Planned: instead of names, it's also possible to give the fully qualified class names.
     */
    FILE_FORMAT_READING_PRIORITIES,
    /**
     * when writing or creating config *files*, this is the order in which formats are tested for their availability.
     * the first in the list is tested first, etc. - earlier entries take precedence over later entries.
     * The entries are expected to match the value returned from ConfigFileFormatInterface.getFormatID().
     * Missing entries are skipped.
     */
    FILE_FORMAT_WRITING_PRIORITIES,  // Strings
    /**
     * when the list of reading prioritized formats is exhausted,
     * continue with those formats not explicitly named on the list?
     * default: true
     */
    FILE_FORMAT_READING_ALLOW_ALL_FORMATS,

    /**
     * when the list of writing prioritized formats is exhausted,
     * continue with those formats not explicitly named on the list?
     * default: true
     */
    FILE_FORMAT_WRITING_ALLOW_ALL_FORMATS,

    /**
     * Defines the order in which config storages (FILE, JAR, registry, etc.) are initialized.
     * This re-orders the ConfigLocation entries in the ConfigSearchList within each scope.
     * An earlier entry wins within a scope; an entry covers the storage ID itself and IDs it prefixes up to
     * a "-" or "." ("RAM" covers "RAM-SESSION").
     * <p>
     * Since 0.9.0, if not set, storages rank by their storage category, then storage ID; the default value is that
     * order for mConfig's own storages. If set, it wins: it may name only some storages, the others follow in
     * category order.
     * Value type: List of Strings.
     */
    STORAGE_TYPE_PRIORITIES,
    /**
     * when the list of prioritized storage types is exhausted,
     * continue with those storages not explicitly named on the list?
     * If false, discovered storages not covered by STORAGE_TYPE_PRIORITIES are not used at all.
     * An entry covers the storage ID itself and IDs it prefixes up to a "-" or "." ("RAM" covers "RAM-SESSION").
     * Core's own storages ("defaults", "RAM-*") are always used. Sources added with addSource() are not affected.
     * default: true
     */
    STORAGE_TYPE_ALLOW_ALL_STORAGES,


    /**
     * for text file formats, whether to automatically trim trailing and leading whitespace
     * Usually, they are "typo" errors, and not intended, but can cause problems.
     */
    TRIM_TEXTVALUE_SPACES,

    /**
     * provide all the config Schemes before creating a config factory.
     * parameter type must be Map&lt;String,ConfigSchema&gt;
     */
    CONFIG_SCHEMA_LIST,

    /**
     * if true, a configuration that has a schema rejects keys the schema does not declare: reading one finds no
     * value (a VALUE_REJECTED event with reason UNDEFINED_KEY, as for any rejected value), writing one fails with
     * INPUT_INVALID. Configurations without a schema are not affected. Applies to every kind of schema, since 0.9.1;
     * before, it had no effect.
     * default: false.
     */
    SCHEMA_STRICT_MODE,

    /**
     * had no effect.
     *
     * @deprecated without effect; setting a schema always replaces the defaults of the schema it replaces (since
     * 0.9.1). Removed in 0.9.10.
     */
    @Deprecated
    SCHEMA_RESETS_DEFAULTS,

    /**
     * If true, the ConfigFactory will attempt to export bundled schemas to the shared local directory during initialization.
     * default: false
     */
    EXPORT_SCHEMA_TO_LOCAL_STORAGE,

    /**
     * Override for the default OS-specific schema directory.
     * default: null
     */
    LOCAL_SCHEMA_DIRECTORY,

    /**
     * Enable/disable network lookups for schemas (e.g. from schemastore.org).
     * default: false
     */
    REMOTE_SCHEMA_LOOKUP_ENABLED,

    /**
     * The base URL for the remote schema catalog.
     * default: "https://schemastore.org/api/json/catalog.json"
     */
    @SuppressWarnings("JavadocLinkAsPlainText") // it is not a documentation link! it is the string constant
    REMOTE_SCHEMA_REPOSITORY_URL,

    /**
     * Defines the persistence behavior for remote schemas.
     * Values: "TRANSIENT", "PERSIST", "CONVERT"
     * default: "TRANSIENT"
     */
    REMOTE_SCHEMA_CACHE_POLICY,

    /**
     * If false, local filesystem schemas are ignored, locking the application to its bundled schema.
     * default: true
     *
     * @deprecated to be replaced in 0.9.6 by an allowlist of schema sources, and removed in 0.9.10.
     * It still works; keep using it until the replacement is available.
     */
    @Deprecated
    ALLOW_LOCAL_SCHEMA_OVERRIDE,


    /**
     * use the caller thread's context class loader (on true),
     * default: false
     * context class loader flag takes precedence over system class loader flag,
     */
    USE_CONTEXT_CLASS_LOADER,

    /**
     * use the caller thread's context class loader (on true),
     */
    USE_SYSTEM_CLASS_LOADER,

    /**
     * write cache: should write access not be buffered, but happen immediately (insofar possible?)
     * default: true - so each write is performed immediately.
     * <p>
     * If set to false, writes may be cached until a flush() or close() is called.
     * Whether the write cache is actually employed is implementation detail to the storages and formats;
     * it may make sense for some, less so for others.
     * <br>
     * NB: write access needs a specific Scope to work on; the layered default hierarchy can work without,
     * but writes cannot.
     */
    WRITE_SYNC,
    /**
     * if for the given scope no matching config is found, should mConfig keep searching in the more general
     * scope levels? default: true.
     * <p>
     * If false, only the PRODUCT scope is considered as a fallback (this usually contains defaults).
     */
    FALLBACKS_ACROSS_SCOPES,
    /**
     * when writing, do we stick strictly to the scope specified - or do we allow a fallback?
     * default: false.
     * <p>
     * if true, if no write within the specified scope is possible,
     * we try *more specific* scopes. By default, this goes up to but excluding RUNTIME.
     * Principle of Least Surprise, here: we'd expect written values to be persistent.
     */
    WRITE_FALLBACK_ACROSS_SCOPES,

    /**
     * "automated cache flush frequency", AKA update frequency.
     * How often to check for changes on cached ConfigSources (e.g. files).
     * in milliseconds. Default: 2000
     * set to 0 to turn off automated checks, keep cached contents indefinitely.
     */
    UPDATE_CHECK_FREQUENCY_MS,

    /**
     * By default, text formats are to use a variant suited for human use
     * in regard to formatting, comments, and so on - insofar standards allow.
     * In case a file is never read, debugged, changed, configured by humans
     * (or always a suitable tool at hand), setting this flag allows to use a
     * condensed version of the format, if possible.
     */
    WRITE_CONDENSED_FORMAT,


    /**
     * if accessing a configuration entry does not yield any value at all, then this flag set to true
     * will cause a ConfigException to be thrown. If it is set to false, the null handle or the hard-coded
     * default will be returned.
     * default: true
     */
    EXCEPTION_ON_MISSING_ENTRY,  // Boolean, default: true. instead of returning NULL, throw an exception.
    /**
     * what happens when a configured value fails its schema check, for schema entries that do not set
     * {@code ON_INVALID} themselves.
     * <ul>
     * <li>false: the value is ignored as if not set (FALLBACK); a lower-precedence location or the schema
     *     {@code DEFAULT} applies.</li>
     * <li>true: reading the key throws {@code ConfigException} with reason {@code INVALID_VALUE} at once (FAIL);
     *     neither lower locations nor the {@code DEFAULT} are used.</li>
     * </ul>
     * Either way the rejected value is reported once, as a WARNING and a {@link ConfigEvent.Kind#VALUE_REJECTED} event.
     * default: false.
     * @since 0.9.0
     */
    EXCEPTION_ON_INVALID_ENTRY,
    /**
     * When for a given configuration name/path no configuration can be found at all,
     * the default behaviour is to return an empty Configuration.
     * This flag allows you to trigger a ConfigException automatically instead.
     * default: false
     */
    EXCEPTION_WHEN_CONFIGURATION_NOT_FOUND,
    /**
     * a list of Strings, where you specify additional filename extensions to look for when
     * config filenames are read. String format is:
     */
    FILENAME_EXTENSION_MAPPINGS,

    /**
     * list of module IDs to disable.
     * comma separated list.
     */
    DISABLED_MODULE_IDS,
    /**
     * redirect internal mConfig logging output.
     * values: "stderr", "stdout", "quiet", "file:"+filename
     */
    LOGGING_REDIRECT_TARGET,
    /**
     * enable runtime settings from environment variables. default: false=off.
     * It may be useful for some test and CI/CD environments to enable this
     * but also consider the security implications.
     */
    ALLOW_MCONFIG_RUNTIME_SETTINGS,
    /**
     * enable self-configuration of mConfig via classpath resources. default: true=on.
     * It may be a security issue if the classpath is not "closed".
     */
    ENABLE_SELF_CONFIGURATION,
    /**
     * allow the application to register POLICY-scope locations itself, outside test mode:
     * {@code POLICY:} entries in {@link #ADDITIONAL_RUNTIME_DIRECTORIES} / {@link #ADDITIONAL_USER_DIRECTORIES},
     * a secret access instance at scope POLICY, or a POLICY source added with {@code ConfigFactoryBuilder.addSource()}.
     * Without it, such registrations fail with a {@link ConfigException}: POLICY is meant for administrator-controlled
     * locations, which mConfig derives from the operating system. Can only be set in code.
     * default: false.
     */
    ALLOW_APPLICATION_POLICY_LOCATIONS,
    /**
     * start even though mConfig modules are on the classpath without their service registration.
     * <p>
     * mConfig finds its storages, formats and components via {@code META-INF/services} files. Packaging that
     * unpacks dependency JARs into one JAR without merging these files (e.g. maven-assembly-plugin with the
     * predefined {@code jar-with-dependencies} descriptor) keeps only one file per service; configuration
     * sources, formats or components are then missing, and with them configuration values.
     * {@code build()} detects this when core's own registrations are among the lost ones, and fails with a
     * {@link ConfigException} (reason {@code JAVA_SERVICE_CONFIGURATION_ERROR}).
     * With this feature set, it logs the same report as a WARNING and starts without the components concerned.
     * The fix is in the packaging; see "Packaging as a single JAR" in the Getting Started documentation.
     * default: false.
     */
    ALLOW_INCOMPLETE_SERVICE_REGISTRATION,

    /**
     * show the parser's own message for content that failed to parse, even where it may quote a secret value.
     * <p>
     * By default, a parse error is always reported with location, format, error type, line, column and key path;
     * the parser's message is added unless the content may hold secrets: a secret store, a bootstrap configuration
     * of a cloud module, or a schema with a {@code SECRET} entry at, above or below the error position (anywhere,
     * if the parser cannot tell the position). Set this for development, to see every parser message.
     * Can only be set in code.
     * default: false.
     * @since 0.8.17
     */
    LOG_PARSE_ERROR_DETAILS,
    /**
     * read Boolean values the way {@link Boolean#parseBoolean(String)} does: "true" in any case is true,
     * every other value, including typing errors, is false.
     * <p>
     * By default, {@code Configuration.getBoolean()} accepts {@code true/false}, {@code yes/no},
     * {@code on/off} and {@code 1/0}, in any case and with surrounding blanks; any other value, an empty one
     * included, gives a {@link ConfigException} (reason {@code CONVERSION_FAILURE}).
     * Set this for compatibility with files written for the plain Java behaviour, where e.g. "disabled" meant false.
     * <p>
     * Limitation: the feature acts in the {@code Configuration} getters. Code that converts a {@code ConfigEntry}
     * itself ({@code getValueAsBoolean()}), and the ConfigMapper, always convert strictly.
     * Schema validation of BOOLEAN entries is strict, too: an invalid value is skipped there and the next
     * layer or the schema default applies.
     * default: false.
     * @since 0.8.17
     */
    LENIENT_BOOLEAN_CONVERSION,
    /**
     * whether to read comments from configuration files.
     * default: false.
     * Note: mConfig does not guarantee that all comments will be read.
     */
    COMMENTS_READING,
    /**
     * whether to write comments to configuration files.
     * default: false.
     */
    COMMENTS_WRITING,
    /**
     * whether to write the description from the config scheme as a comment
     * when an entry is created.
     * default: false.
     */
    DESCRIPTION_ON_CREATE,
    //------------------------------------------------------------------------------------------------------------------
    // features which are under review; may be removed or changed in future versions before 1.0
    /**
     * global setting to limit the scopes for update checks.
     * default: all scopes, RUNTIME included. Changes to RUNTIME and SESSION are made in-process; the update check is
     * how subscribers learn about them, e.g. one component reacting to an override set by another.
     * Leaving RUNTIME out means no notifications for RUNTIME changes at all.
     */
    UPDATE_CHECK_SCOPES,

    /**
     * flag: should configurations be (automatically) created on write access, if not existing?
     * if configuration not found, create it (in the most specific location found writable) - also, create directories.
     */
    AUTOMATIC_CONFIG_CREATION,
    /**
     * flag: should configurations automatically be loaded, before first read access? default: true!
     */
    AUTOMATIC_CONFIG_LOADING,

    /**
     * flag: should configurations be buffered im memory, if possible? default: true.
     * if set to false, each access will cause several config sources to be checked. Consider leaving it enabled,
     * and using the reload/flush call instead.
     */
    CACHE_CONFIGS,

    /**
     * flag: the filesystem storage searches none of its standard directories (user, application, host, POLICY ones),
     * only those given in {@link #ADDITIONAL_RUNTIME_DIRECTORIES} and {@link #ADDITIONAL_USER_DIRECTORIES}.
     * For tools that look at one directory only, e.g. {@code mconfig --exclusive}. Other storages are not affected;
     * limit them with {@link #STORAGE_TYPE_PRIORITIES} and {@link #STORAGE_TYPE_ALLOW_ALL_STORAGES}.
     * Not used in test mode, which has its own directories.
     * <p>
     * Code only: it also leaves out the POLICY directories. Default: false. Implemented since 0.9.1 (no effect before).
     */
    NO_DEFAULT_DIRECTORIES,

    /**
     * java Charset name for character set to use in text file interpretation.
     * UTF-8 and ISO 8859-1 are the usual choices. Default UTF-8 here, fallback ISO 8859-1
     */
    DEFAULT_TEXTFILE_CHARSET,

    /**
     * the largest configuration or schema file read from the filesystem, in bytes. Default 16 MiB.
     * <p>
     * A larger file is refused as a whole, with a WARNING and an event; no partial layer. The bound is enforced while
     * reading, so a file that grows, or a link to an endless device, cannot exceed it. Runtime settings and the
     * component file may lower it; only code may raise it ({@link SettingOverride#USE_MINIMUM}). JAR resources are
     * not limited (they ship with the program).
     *
     * @since 0.9.0
     */
    FILE_MAX_SIZE,

    /**
     * Linux: where a new HOST-scope configuration file is created, when a write needs one. {@code OPT} (default):
     * {@code /etc/opt/<company>/<app>/}; {@code ETC}: {@code /etc/<app>/}, the traditional place of distribution
     * packages. Only where new files go; which files win when reading is not changed ({@code /etc/<app>/} stays the
     * lowest HOST location). If the directory cannot be used, mConfig tries the other writable HOST locations,
     * highest-ranked first. Other values: as {@code OPT}, with a WARNING.
     * <p>
     * Why {@code OPT} by default: the company name avoids collisions between vendors' programs of the same name, and
     * the location ranks above {@code /etc/<app>/}. XDG defines no place for writing system-wide configuration.
     *
     * @since 0.9.1
     */
    FILE_HOST_CREATE_LOCATION,

    /**
     * Operating System we're running on. Detected automatically.
     */
    CURRENT_PLATFORM_OS,
    /**
     * the hostname of the context the program runs in (hardware, container, ...).
     * Detected automatically when first read; null if it cannot be determined. Never fails the factory start.
     */
    HOSTNAME;


    // -------------------------------------------------------------------------

    static
        {
        COMPANY_NAME.valueType = ValueType.STRING;
        APPLICATION_NAME.valueType = ValueType.STRING;
        SUB_PATH.valueType = ValueType.STRING;

        PERMIT_TEST_MODE.valueType = ValueType.BOOLEAN;
        PERMIT_TEST_MODE.defaultValue = Boolean.TRUE;

        TEST_MODE.valueType = ValueType.BOOLEAN;
        TEST_MODE.defaultValue = Boolean.FALSE;

        TEST_ENVIRONMENT.valueType = ValueType.SPECIAL_CLASS; // Map <String, String>
        TEST_ENVIRONMENT.classType = Map.class;
        TEST_ENVIRONMENT.defaultValue = null;

        TESTMODE_DIRECTORIES.valueType = ValueType.STRINGLIST; // EnumMap<Scope,List<String>>
        TESTMODE_DIRECTORIES.defaultValue = List.of(); // List.of(); in JDK9+

        CURRENT_PLATFORM_OS.valueType = ValueType.SPECIAL_CLASS;    // this may need an additional entry - which specifically?
        CURRENT_PLATFORM_OS.classType = OperatingSystem.class;

        CURRENT_USER_ID.valueType = ValueType.STRING;
        HOSTNAME.valueType = ValueType.STRING;

        // this applies to all loggers.
        // Tests covered in ConfigFeatureTypeTest
        QUIET.valueType = ValueType.BOOLEAN;
        QUIET.defaultValue = Boolean.FALSE;

        // this is relevant for StdErrLogger only. all other loggers are unaffected, they filter themselves.
        // Tests covered in ConfigFeatureTypeTest
        LOGLEVEL_NUMBER.valueType = ValueType.NUMBER;
        LOGLEVEL_NUMBER.defaultValue = Integer.valueOf(4);
        // if unset, priority of logging modules will tell which one to use (highest numerical priority value)
        LOGGING_TO_USE_IN_CONFIGLIB.valueType = ValueType.STRING;
        LOGGING_TO_USE_IN_CONFIGLIB.defaultValue = "";

        ADDITIONAL_RUNTIME_DIRECTORIES.valueType = ValueType.STRINGLIST;
        ADDITIONAL_USER_DIRECTORIES.valueType = ValueType.STRINGLIST;

        TRIM_TEXTVALUE_SPACES.valueType = ValueType.BOOLEAN;
        TRIM_TEXTVALUE_SPACES.defaultValue = Boolean.TRUE;

        USE_CONTEXT_CLASS_LOADER.valueType = ValueType.BOOLEAN;
        USE_CONTEXT_CLASS_LOADER.defaultValue = Boolean.FALSE;

        USE_SYSTEM_CLASS_LOADER.valueType = ValueType.BOOLEAN;
        USE_SYSTEM_CLASS_LOADER.defaultValue = Boolean.FALSE;

        EXCEPTION_ON_MISSING_ENTRY.valueType = ValueType.BOOLEAN;
        EXCEPTION_ON_MISSING_ENTRY.defaultValue = Boolean.TRUE;

        EXCEPTION_ON_INVALID_ENTRY.valueType = ValueType.BOOLEAN;
        EXCEPTION_ON_INVALID_ENTRY.defaultValue = Boolean.FALSE;

        EXCEPTION_WHEN_CONFIGURATION_NOT_FOUND.valueType = ValueType.BOOLEAN;
        EXCEPTION_WHEN_CONFIGURATION_NOT_FOUND.defaultValue = Boolean.FALSE;

        DEFAULT_TEXTFILE_CHARSET.valueType = ValueType.STRING;
        DEFAULT_TEXTFILE_CHARSET.defaultValue = StandardCharsets.UTF_8.name();

        CONFIG_SCHEMA_LIST.valueType = ValueType.SPECIAL_CLASS;
        CONFIG_SCHEMA_LIST.classType = Map.class; // needs special check on assignment and use.
        CONFIG_SCHEMA_LIST.defaultValue = null;
        FALLBACKS_ACROSS_SCOPES.valueType = ValueType.BOOLEAN;
        FALLBACKS_ACROSS_SCOPES.defaultValue = Boolean.TRUE;

        WRITE_FALLBACK_ACROSS_SCOPES.valueType = ValueType.BOOLEAN;
        WRITE_FALLBACK_ACROSS_SCOPES.defaultValue = Boolean.FALSE;

        SCHEMA_STRICT_MODE.valueType = ValueType.BOOLEAN;
        SCHEMA_STRICT_MODE.defaultValue = Boolean.FALSE;
        SCHEMA_RESETS_DEFAULTS.valueType = ValueType.BOOLEAN;
        SCHEMA_RESETS_DEFAULTS.defaultValue = Boolean.FALSE;

        EXPORT_SCHEMA_TO_LOCAL_STORAGE.valueType = ValueType.BOOLEAN;
        EXPORT_SCHEMA_TO_LOCAL_STORAGE.defaultValue = Boolean.FALSE;

        LOCAL_SCHEMA_DIRECTORY.valueType = ValueType.STRING;
        LOCAL_SCHEMA_DIRECTORY.defaultValue = null;

        REMOTE_SCHEMA_LOOKUP_ENABLED.valueType = ValueType.BOOLEAN;
        REMOTE_SCHEMA_LOOKUP_ENABLED.defaultValue = Boolean.FALSE;

        REMOTE_SCHEMA_REPOSITORY_URL.valueType = ValueType.STRING;
        REMOTE_SCHEMA_REPOSITORY_URL.defaultValue = "https://schemastore.org/api/json/catalog.json";

        REMOTE_SCHEMA_CACHE_POLICY.valueType = ValueType.STRING;
        REMOTE_SCHEMA_CACHE_POLICY.defaultValue = "TRANSIENT";

        ALLOW_LOCAL_SCHEMA_OVERRIDE.valueType = ValueType.BOOLEAN;
        ALLOW_LOCAL_SCHEMA_OVERRIDE.defaultValue = Boolean.TRUE;

        UPDATE_CHECK_FREQUENCY_MS.valueType = ValueType.NUMBER;
        UPDATE_CHECK_FREQUENCY_MS.defaultValue = 2000;

        UPDATE_CHECK_SCOPES.valueType = ValueType.STRINGLIST;
        UPDATE_CHECK_SCOPES.defaultValue = Arrays.stream(ConfigScope.values()).map(Enum::name).collect(Collectors.toList()); // convert all the enum names to a string list

        WRITE_CONDENSED_FORMAT.valueType = ValueType.BOOLEAN;
        WRITE_CONDENSED_FORMAT.defaultValue = Boolean.FALSE;

        //----------------------------------------------------------------------
        FILE_FORMAT_READING_PRIORITIES.valueType = ValueType.STRINGLIST; // for writing
        FILE_FORMAT_READING_PRIORITIES.defaultValue = new ArrayList<String>(Arrays.asList("DHALL", "TOML", "TOMLwithJackson", "YAML", "YAMLwithJackson", "JSON5", "JSON5withJackson", "JSON", "JSONwithJackson", "ASN1", "properties", "INI"));

        // we should not write DHALL; it is too complex, and we're likely to mess up the "source of truth". So we don't.
        // and we don't want to write INI unless explicitly asked for
        FILE_FORMAT_WRITING_PRIORITIES.valueType = ValueType.STRINGLIST; // for reading
        FILE_FORMAT_WRITING_PRIORITIES.defaultValue = new ArrayList<String>(Arrays.asList("TOML", "TOMLwithJackson", "YAML", "YAMLwithJackson", "JSON5", "JSON5withJackson", "JSON", "JSONwithJackson", "properties"));

        FILE_FORMAT_READING_ALLOW_ALL_FORMATS.valueType = ValueType.BOOLEAN;
        FILE_FORMAT_READING_ALLOW_ALL_FORMATS.defaultValue = Boolean.TRUE;
        FILE_FORMAT_WRITING_ALLOW_ALL_FORMATS.valueType = ValueType.BOOLEAN;
        FILE_FORMAT_WRITING_ALLOW_ALL_FORMATS.defaultValue = Boolean.TRUE;

        STORAGE_TYPE_PRIORITIES.valueType = ValueType.STRINGLIST;
        // the category order of mConfig's own storages (MLIB-169), by category, then storage ID; checked by
        // StorageOrderTest. IN_MEMORY: RAM; SECRET_STORE_LOCAL: kubernetes-secret-mounts; SECRET_STORE_SHARED:
        // aws-secrets, vault; DEPLOYMENT: envvar, kubernetes...; LOCAL: files, registry, registryjni; SHARED: zookeeper;
        // BUNDLED: JAR. (Secret accesses rank by the category their module declares, like storages.)
        // Within SESSION, envvar ranks above kubernetes-mounts on purpose (MLIB-180 decision 4): ConfigMap volumes are
        // the pod's structured baseline, single env entries are how operators override one key (Deployment patch,
        // `kubectl set env`, CI/CD), as in other systems. Both are DEPLOYMENT, so the storage-ID tie-break decides;
        // MountedVolumesRankTest pins the result. Secret volumes rank above both (their own category).
        STORAGE_TYPE_PRIORITIES.defaultValue = new ArrayList<String>(Arrays.asList("RAM",
                "kubernetes-secret-mounts",
                "aws-secrets", "vault",
                "envvar", "kubernetes", "kubernetes-fabric8", "kubernetes-mounts",
                "files", "registry", "registryjni",
                "zookeeper",
                "JAR"));
        STORAGE_TYPE_ALLOW_ALL_STORAGES.valueType = ValueType.BOOLEAN;
        STORAGE_TYPE_ALLOW_ALL_STORAGES.defaultValue = Boolean.TRUE;

        FILENAME_EXTENSION_MAPPINGS.valueType = ValueType.STRINGLIST;
        AUTOMATIC_CONFIG_LOADING.valueType = ValueType.BOOLEAN;
        AUTOMATIC_CONFIG_CREATION.valueType = ValueType.BOOLEAN;

        EVENTS_MAX_FACTORY.valueType = ValueType.NUMBER;
        EVENTS_MAX_FACTORY.defaultValue = 1000;
        EVENTS_MAX_CONFIGURATION.valueType = ValueType.NUMBER;
        EVENTS_MAX_CONFIGURATION.defaultValue = 1000;
        EVENTS_DETAIL_LEVEL.valueType = ValueType.STRING;
        EVENTS_DETAIL_LEVEL.defaultValue = "FAILURES_ONLY";
        EVENTS_DEDUP_RECENT_LIMIT.valueType = ValueType.NUMBER;
        EVENTS_DEDUP_RECENT_LIMIT.defaultValue = 32;

        CACHE_CONFIGS.valueType = ValueType.BOOLEAN;
        WRITE_SYNC.valueType = ValueType.BOOLEAN;
        NO_DEFAULT_DIRECTORIES.valueType = ValueType.BOOLEAN;
        NO_DEFAULT_DIRECTORIES.defaultValue = Boolean.FALSE;

        ALLOW_MCONFIG_RUNTIME_SETTINGS.valueType = ValueType.BOOLEAN;
        ALLOW_MCONFIG_RUNTIME_SETTINGS.defaultValue = Boolean.FALSE;

        ENABLE_SELF_CONFIGURATION.valueType = ValueType.BOOLEAN;
        ENABLE_SELF_CONFIGURATION.defaultValue = Boolean.TRUE;

        LOGGING_REDIRECT_TARGET.valueType = ValueType.STRING;
        DISABLED_MODULE_IDS.valueType = ValueType.STRINGLIST;

        COMMENTS_READING.valueType = ValueType.BOOLEAN;
        COMMENTS_READING.defaultValue = Boolean.FALSE;

        COMMENTS_WRITING.valueType = ValueType.BOOLEAN;
        COMMENTS_WRITING.defaultValue = Boolean.FALSE;

        DESCRIPTION_ON_CREATE.valueType = ValueType.BOOLEAN;
        DESCRIPTION_ON_CREATE.defaultValue = Boolean.FALSE;

        CREATE_MISSING_PATHS.valueType = ValueType.BOOLEAN;
        CREATE_MISSING_PATHS.defaultValue = Boolean.FALSE;

        ALLOW_APPLICATION_POLICY_LOCATIONS.valueType = ValueType.BOOLEAN;
        ALLOW_APPLICATION_POLICY_LOCATIONS.defaultValue = Boolean.FALSE;

        ALLOW_INCOMPLETE_SERVICE_REGISTRATION.valueType = ValueType.BOOLEAN;
        ALLOW_INCOMPLETE_SERVICE_REGISTRATION.defaultValue = Boolean.FALSE;

        LOG_PARSE_ERROR_DETAILS.valueType = ValueType.BOOLEAN;
        LOG_PARSE_ERROR_DETAILS.defaultValue = Boolean.FALSE;

        LENIENT_BOOLEAN_CONVERSION.valueType = ValueType.BOOLEAN;
        LENIENT_BOOLEAN_CONVERSION.defaultValue = Boolean.FALSE;

        FILE_MAX_SIZE.valueType = ValueType.NUMBER;
        FILE_MAX_SIZE.defaultValue = 16*1024*1024;
        // a limit against outside data: files and environment may tighten it, only code may loosen it (MLIB-181)
        FILE_MAX_SIZE.settingOverride = SettingOverride.USE_MINIMUM;

        FILE_HOST_CREATE_LOCATION.valueType = ValueType.STRING;
        FILE_HOST_CREATE_LOCATION.defaultValue = "OPT";

        // security-relevant features: who may set them (see SettingLevel)
        ALLOW_MCONFIG_RUNTIME_SETTINGS.settingLevel = SettingLevel.CODE_ONLY;     // the delegation itself
        ENABLE_SELF_CONFIGURATION.settingLevel = SettingLevel.CODE_ONLY;          // would be circular
        ALLOW_APPLICATION_POLICY_LOCATIONS.settingLevel = SettingLevel.CODE_ONLY;
        NO_DEFAULT_DIRECTORIES.settingLevel = SettingLevel.CODE_ONLY;             // leaves out the POLICY directories too
        TEST_ENVIRONMENT.settingLevel = SettingLevel.CODE_ONLY;                   // a map; set by setTestEnvironment()
        // each component is responsible for its own test mode; the main application can lock all down with forbidTestMode().
        // Code wins over files, so a file cannot undo a lockdown set in code.
        TEST_MODE.settingLevel = SettingLevel.COMPONENT;
        TESTMODE_DIRECTORIES.settingLevel = SettingLevel.COMPONENT;
        PERMIT_TEST_MODE.settingLevel = SettingLevel.COMPONENT;
        // a component accepts its own packaging fault; not the global file, which would accept it for every component.
        ALLOW_INCOMPLETE_SERVICE_REGISTRATION.settingLevel = SettingLevel.COMPONENT;
        // an explicit decision by the developer; whether the component file may set it too is open for review.
        LOG_PARSE_ERROR_DETAILS.settingLevel = SettingLevel.CODE_ONLY;
        // how a component reads its own files; not the global file, which would change it for every component.
        LENIENT_BOOLEAN_CONVERSION.settingLevel = SettingLevel.COMPONENT;
        // how strictly a component treats its own invalid values; not the global file (MLIB-172 D6).
        EXCEPTION_ON_INVALID_ENTRY.settingLevel = SettingLevel.COMPONENT;

        for (ConfigFeature f : values())
            {
            ConfigFeatureRegistry.register(f);
            }
        }

    private ValueType valueType;
    @SuppressWarnings("rawtypes")
    private Class     classType; // outside valueType; specific to SPECIAL_CLASS
    private Object    defaultValue; // if set, must be of correct type.
    private SettingLevel settingLevel = SettingLevel.COMPONENT;
    private SettingOverride settingOverride = SettingOverride.REPLACE;

    /**
     * {@inheritDoc}
     */
    @Override
    public SettingLevel getSettingLevel()
    {
        return settingLevel;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public SettingOverride getSettingOverride()
    {
        return settingOverride;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ValueType getValueType()
    {
        return valueType;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Class<?> getClassType()
    {
        return classType;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Object getDefaultValue()
    {
        return defaultValue;
    }

    /**
     * check if the Feature is of Boolean type
     *
     * @return true if boolean, false otherwise
     */
    public boolean isBooleanType()
        {
        return (valueType == ValueType.BOOLEAN);
        }

    /**
     * check if the Feature is of String type
     *
     * @return true if String, false otherwise
     */
    public boolean isStringType()
        {
        return (valueType == ValueType.STRING);
        }

    /**
     * check if the Feature is of numeric (Integer) type
     *
     * @return true if Integer, false otherwise
     */
    public boolean isNumberType()
        {
        return (valueType == ValueType.NUMBER);
        }

    /**
     * check if the Feature is of a String List type
     *
     * @return true if a List of Strings, false otherwise.
     */
    public boolean isStringListType()
        {
        return (valueType == ValueType.STRINGLIST);
        }

    // internal. intentionally not exported
    public ValueType getType()
        {
        return valueType;
        }

    /**
     * <p>getDefault.</p>
     *
     * @return a {@link java.lang.Object} object
     */
    public Object getDefault() { return defaultValue; }

    /**
     * check if the Feature is of a special class type, e.g. Map or String List.
     *
     * @param <T>           the general set of these types
     * @param expectedClass the class specifically to be tested against
     * @return true if a List of Strings, false otherwise.
     */
    public <T extends Object> boolean isSpecialClassType(Class<T> expectedClass)
        {
        if (valueType != ValueType.SPECIAL_CLASS) return false;
        return (classType != null) && classType.isAssignableFrom(expectedClass);
        }

    /**
     * Convenience: does the SPECIAL_CLASS declaration accept the runtime type of the given object?
     */
    public boolean isSpecialClassInstance(Object value)
        {
        if (valueType != ValueType.SPECIAL_CLASS || value == null) return false;
        return (classType != null) && classType.isInstance(value);
        }


    public enum ValueType
        {BOOLEAN, STRING, STRINGLIST, NUMBER, SPECIAL_CLASS}

    /**
     * which channels may set a feature.
     * <ul>
     * <li>Code: {@code ConfigFactoryBuilder.setFeature()}; always allowed, and always wins over the file channels.</li>
     * <li>Delegated: runtime settings ({@code MCONFIG_RUNTIME_*} environment variables and
     *     {@code -Dmconfig.runtime.*} system properties). They only take effect after the application
     *     enabled {@link #ALLOW_MCONFIG_RUNTIME_SETTINGS} in code, i.e. delegated explicitly.</li>
     * <li>Component file: {@code .config/<company>/<application>/mconfig.properties} on the classpath.
     *     It applies only to factories created for that company and application, so each component
     *     configures only itself (see {@link #ENABLE_SELF_CONFIGURATION}).</li>
     * </ul>
     * A channel that is not allowed to set a feature ignores the value and logs a warning.
     * <p>
     * Since 0.9.0 the former global file {@code .config/metabit/mConfig/mconfig.properties} is no longer read (it
     * applied to every factory in the process); the level {@code ANY}, which allowed it, is removed.
     */
    public enum SettingLevel
        {
        /** only code may set the feature. */
        CODE_ONLY,
        /** code, runtime settings (delegated), or the component's own file. The default. */
        COMPONENT;

        /**
         * @return true if runtime settings (delegated by the application) may set the feature.
         */
        public boolean allowsDelegated() { return this != CODE_ONLY; }

        /**
         * @return true if the component's own {@code mconfig.properties} may set the feature.
         */
        public boolean allowsComponentFile() { return this != CODE_ONLY; }
        }

    /**
     * how a value from outside code (runtime settings, component file) counts against the value set in code, or
     * the default if code set none.
     * <p>
     * {@link SettingLevel} says <em>who</em> may set a feature; the override says <em>which way</em> a value from
     * outside code may move it. Settings that protect against outside data use it so that someone who controls only
     * environment variables or files can make them stricter, but only code can loosen them. A value moving the
     * other way is ignored with a WARNING. Numbers compare by value, Booleans as {@code false < true}.
     *
     * @since 0.9.0
     */
    public enum SettingOverride
        {
        /** no constraint: the channel's usual rules apply (runtime settings override code, files fill gaps). */
        REPLACE,
        /** a value from outside code is taken only if it is not above the current one; e.g. a size limit, or a
         *  Boolean that loosens security when true. */
        USE_MINIMUM,
        /** a value from outside code is taken only if it is not below the current one; e.g. a Boolean that makes
         *  behaviour stricter when true. */
        USE_MAXIMUM;

        /** @return true if the rule can be used with features of the given value type */
        boolean appliesTo(ValueType valueType)
            {
            return (this == REPLACE) || (valueType == ValueType.NUMBER) || (valueType == ValueType.BOOLEAN);
            }
        }

}
//___EOF___
