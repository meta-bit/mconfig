package org.metabit.platform.support.config.impl.source.filesystem;

import org.metabit.platform.support.config.spi.ConfigEventBuilder;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.spi.EventRecorder;
import org.metabit.platform.support.config.spi.ParseProblemReporter;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.interfaces.*;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.source.filesystem.FilesystemFeatures;
import org.metabit.platform.support.config.facts.OperatingSystem;
import org.metabit.platform.support.config.facts.PlatformDetection;

import org.metabit.platform.support.config.spi.PolicyLocationGuard;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * configuration source: read configuration files from filesystem.
 * The thing people tend to think as the main config source still.
 * <br/>
 * .d directory support:
 *  - discovers <configName>.d/ directories.
 *  - Fragments are sorted lexicographically.
 *  - Fragments take higher precedence than the main configuration file.
 *  - Ghost files (e.g., *.bak, Thumbs.db) are automatically filtered out.
 *  - The implementation is non-recursive to match standard Linux conventions.
 *  - Multiple formats within the same .d folder are supported, respecting the priority list mentioned above.
 *
 */
public class FileConfigStorage implements ConfigStorageInstance
{
    /** the storage ID. */
    public static final String STORAGE_ID = "files";

    private static final EnumMap<OperatingSystem, SearchPathInitializer> SEARCH_PATH_INITIALIZERS = new EnumMap<>(OperatingSystem.class);

    static
        {
        LinuxSearchPaths unix = new LinuxSearchPaths();
        SEARCH_PATH_INITIALIZERS.put(OperatingSystem.LINUX, unix);
        // the BSDs and Solaris: the Unix layout (XDG, /etc, /etc/opt, /usr/local/etc); detected since 0.9.2, before
        // they got the fallback paths
        SEARCH_PATH_INITIALIZERS.put(OperatingSystem.FREEBSD, unix);
        SEARCH_PATH_INITIALIZERS.put(OperatingSystem.OPENBSD, unix);
        SEARCH_PATH_INITIALIZERS.put(OperatingSystem.NETBSD, unix);
        SEARCH_PATH_INITIALIZERS.put(OperatingSystem.SOLARIS, unix);
        // detected since 0.9.2: AIX (before reported as Linux, so the same paths as before), and HP-UX, DragonFly BSD
        // and QNX (before the fallback paths). z/OS, IBM i, Haiku and iOS are detected too, but keep the fallback paths
        // until their own layouts have been reviewed.
        SEARCH_PATH_INITIALIZERS.put(OperatingSystem.AIX, unix);
        SEARCH_PATH_INITIALIZERS.put(OperatingSystem.HP_UX, unix);
        SEARCH_PATH_INITIALIZERS.put(OperatingSystem.DRAGONFLY, unix);
        SEARCH_PATH_INITIALIZERS.put(OperatingSystem.QNX, unix);
        // Android is detected since 0.9.2 (before, it came out as Linux); it keeps the Linux paths until
        // AndroidSearchPaths has been reviewed on a device
        SEARCH_PATH_INITIALIZERS.put(OperatingSystem.ANDROID, unix);
        SEARCH_PATH_INITIALIZERS.put(OperatingSystem.WINDOWS, new WindowsSearchPaths());
        SEARCH_PATH_INITIALIZERS.put(OperatingSystem.MACOS, new MacOsSearchPaths());
        }

    private ConfigLoggingInterface               logger;
    private ConfigFactoryContext                 ctx;
    private List<ConfigStorageLocation>          defaultLocations = Collections.emptyList();
    private List<ConfigFileFormatInterface>      fileFormats; // an ordered map would be nicer.
    private ArrayList<ConfigFileFormatInterface> readFormatList;
    private ArrayList<ConfigFileFormatInterface> writeFormatList;
    private FileChangeWatcher                    fileChangeWatcher;
    private boolean                              createMissingPaths;
    private boolean                              testMode;
    private long                                 maxFileSize = 16L*1024*1024; // FILES_MAX_SIZE, from init()
    private Set<Path>                           additionalTestDirsList = new HashSet<>();
    private final Set<Path>                     preferredCreationDirs = new HashSet<>(); // per scope, by the OS's conventions
    private final Set<Path>                     reportedUnreadablePaths = java.util.concurrent.ConcurrentHashMap.newKeySet();
    // announced directories (systemd ConfigurationDirectory=) and their trust check, run again at every read (0.9.2)
    private final Map<Path, java.util.function.Supplier<String>> announcedChecks = new java.util.concurrent.ConcurrentHashMap<>();
    /** {@inheritDoc} A subclass serving other directories (MountedDirectoryStorage) has its own ID. */
    @Override
    public String getProviderID() { return STORAGE_ID; }

    @Override
    public String getInstanceID() { return getProviderID(); }

    // always active: provided by SingleInstanceStorageProvider without a test (FilesystemModule).
    //@TODO test whether the filesystem is accessible for us.
    //@IMPROVEMENT support multiple filesystems, when/where this makes sense.

    /**
     * initialize; specifically: collect the standardized and usual paths to search for configurations in, specific
     * to the Operating System we're running on, as this instance's default locations.
     * <br/>
     * Previous versions checked for path existence and omitted non-existent ones.
     * Corrected: relevant content may turn up later, while the program is running.
     * Paths stay a valid search location in the search list, even though there is no layer for them yet.
     * This is a situation where the difference between a search location and a layer location is important.
     *
     * @param ctx the factory's context
     * @return false only if the file watcher could not be created; no accessible directory is not a reason to
     * refuse, as added sources and other storages may still need this instance.
     */
    @Override
    public boolean init(ConfigFactoryContext ctx)
        {
        this.ctx = ctx;
        this.logger = ctx.getLogger();
        this.fileFormats = new ArrayList<>();
        try
            {
            this.fileChangeWatcher = new FileChangeWatcher(ctx);
            }
        catch (IOException e)
            {
            logger.error("could not create file watcher", e);
            return false;
            }
        FactorySettings settings = ctx.getSettings();
        this.createMissingPaths = Boolean.TRUE.equals(settings.getBoolean(ConfigFeature.CREATE_MISSING_PATHS));
        this.testMode = Boolean.TRUE.equals(settings.getBoolean(ConfigFeature.TEST_MODE));
        Integer maxSize = settings.getInteger(FilesystemFeatures.MAX_SIZE);
        this.maxFileSize = (maxSize != null) ? maxSize : ((Number) FilesystemFeatures.MAX_SIZE.getDefaultValue()).longValue();

        Map<String, ConfigFileFormatInterface> formatMap = new HashMap<>(); //@CHECK permanent field?
        // attach fileformats
        ctx.getConfigFormats().values().forEach(format->
            {
            // check whether it is a file format. if not, skip. if it is, store in class member
            if (format instanceof ConfigFileFormatInterface)
                {
                ConfigFileFormatInterface fileformat = (ConfigFileFormatInterface) format;
                logger.debug("file format found: "+fileformat.getFormatID());
                this.fileFormats.add(fileformat);
                formatMap.put(fileformat.getFormatID().toUpperCase(Locale.ROOT), fileformat); // ignore case for matching, using all caps internally.
                }
            });

        // the search locations are collected in a list of this instance's own, in the order the OS-specific helpers
        // produce; the factory takes them over (getDefaultLocations()) and ranks them with all others
        SearchLocationList searchList = new SearchLocationList();
        // fill search list for test mode, or for normal operation
        if (!registersStandardSearchLocations())
            {
            // a storage for directories another module adds (MountedDirectoryStorage): no search locations of its own
            }
        else if (testMode)
            {
            String companyName = settings.getString(ConfigFeature.COMPANY_NAME);
            String applicationName = settings.getString(ConfigFeature.APPLICATION_NAME);
            String subDir = settings.getString(ConfigFeature.SUB_PATH);
            final EnumMap<ConfigScope, List<String>> additionalDirs = convertStringListToConfigScopeEnumMap(settings.getStrings(ConfigFeature.TESTMODE_DIRECTORIES));
            if (!initTestModeFileSearchLocations(searchList, companyName, applicationName, subDir, additionalDirs))
                {
                logger.error("none of the configuration file directories is accessible");
                // we continue nevertheless; other config sources may take over.
                }
            // SECURITY: in TEST_MODE, we intentionally DO NOT use FILES_ADDITIONAL_USER_DIRECTORIES
            // or FILES_ADDITIONAL_RUNTIME_DIRECTORIES to avoid accidental modification of real
            // production configuration data. Only directories specifically designated for tests
            // (via TESTMODE_DIRECTORIES or derived from src/test) are used.
            }
        else // normal operation.
            {
            OperatingSystem os = operatingSystemOf(ctx.getFacts());
            String companyName = settings.getString(ConfigFeature.COMPANY_NAME);
            String applicationName = settings.getString(ConfigFeature.APPLICATION_NAME);
            String subDir = settings.getString(ConfigFeature.SUB_PATH);
            if (Boolean.TRUE.equals(settings.getBoolean(FilesystemFeatures.NO_DEFAULT_DIRECTORIES)))
                {
                // only the directories given in FILES_ADDITIONAL_*_DIRECTORIES (since 0.9.1; e.g. mconfig --exclusive)
                logger.debug("FILES_NO_DEFAULT_DIRECTORIES: the standard directories are not searched");
                }
            else try
                {
                if (!initFileSearchLocations(searchList, os, companyName, applicationName, subDir))
                    {
                    logger.warn("none of the configuration file directories is accessible");
                    // we continue nevertheless; other config sources may take over.
                    }
                }
            catch (InvalidPathException|NullPointerException e)
                {
                logger.error("critical error during search location initialization - some default paths might be missing", e);
                }
            // use RUNTIME settings.
            prependToSearchlistScope(settings, FilesystemFeatures.ADDITIONAL_RUNTIME_DIRECTORIES, searchList, ConfigScope.RUNTIME);
            // now the same for the USER
            prependToSearchlistScope(settings, FilesystemFeatures.ADDITIONAL_USER_DIRECTORIES, searchList, ConfigScope.USER);
            }

        // map format preferences for reading and writing from settings to ordered lists
        List<String> fileFormatReadPreferenceList = settings.getStrings(ConfigFeature.FILE_FORMAT_READING_PRIORITIES);
        boolean fallbackFlag = Boolean.TRUE.equals(settings.getBoolean(ConfigFeature.FILE_FORMAT_READING_ALLOW_ALL_FORMATS));
        readFormatList = new ArrayList<ConfigFileFormatInterface>();
        initFormatPreferenceList(fileFormatReadPreferenceList, readFormatList, formatMap, fallbackFlag);

        logger.debug("Read formats: "+readFormatList.stream().map(ConfigFormatInterface::getFormatID).collect(java.util.stream.Collectors.joining(",")));

        List<String> fileFormatWritePreferenceList = settings.getStrings(ConfigFeature.FILE_FORMAT_WRITING_PRIORITIES);
        fallbackFlag = Boolean.TRUE.equals(settings.getBoolean(ConfigFeature.FILE_FORMAT_WRITING_ALLOW_ALL_FORMATS));
        writeFormatList = new ArrayList<ConfigFileFormatInterface>();
        initFormatPreferenceList(fileFormatWritePreferenceList, writeFormatList, formatMap, fallbackFlag);

        this.defaultLocations = Collections.unmodifiableList(new ArrayList<>(searchList.getEntries()));
        return true;
        }

    /**
     * the operating system whose directories are searched: the fact {@code os} (detected, or asserted by code or the
     * component file, e.g. to look at another system's layout); without it, the running platform.
     *
     * @param facts the factory's facts; may be empty
     * @return the operating system; {@link OperatingSystem#INVALID} if not known (fallback paths)
     */
    static OperatingSystem operatingSystemOf(ConfigFacts facts)
        {
        Optional<ConfigFact> fact = (facts == null) ? Optional.empty() : facts.get(ConfigFactKey.OS);
        return fact.isPresent() ? OperatingSystem.fromName(fact.get().getDisplayValue()) : PlatformDetection.operatingSystem();
        }

    /** {@inheritDoc} The operating system's configuration directories (or the test directories), with their scopes. */
    @Override
    public List<ConfigStorageLocation> getDefaultLocations()
        {
        return defaultLocations;
        }

    /**
     * whether {@link #init(ConfigFactoryContext)} collects the operating system's
     * configuration directories (or the test directories). A subclass serving only directories that another module
     * adds returns false.
     *
     * @return true for the file storage itself
     */
    protected boolean registersStandardSearchLocations()
        {
        return true;
        }


    private void initFormatPreferenceList(List<String> formatPreferenceList, List<ConfigFileFormatInterface> targetList, Map<String, ConfigFileFormatInterface> formatMap, boolean fallbacksActive)
        {
        // look up the entries in the preferred order, and store them
        formatPreferenceList.forEach(formatName->
            {
            ConfigFileFormatInterface entry = formatMap.get(formatName.toUpperCase(Locale.ROOT));
            if (entry != null)
                { targetList.add(entry); }
            });
        // if we use fallbacks, look up all the others, and append them at the end, in no particular order.
        if (fallbacksActive)
            {
            this.fileFormats.forEach(format->
                {
                if (!targetList.contains(format))
                    targetList.add(format);
                });
            }
        return;
        }

    /**
     * has this storage the possibility to be written to at all?
     * it still depends on the individual Configuration, but some storage locations are not writeable at all.
     *
     * @return true if the chance exists that configs may be written; false if no attempt need to be made.
     */
    @Override
    public boolean isGenerallyWriteable()
        { return true; } // files can be writeable; it makes sense to try in the specific cases.

    /**
     * get URI for ConfigStorageLocation within this ConfigStorage.
     *
     * @param configLocation   the location to convert
     * @param key              entry key within the location
     * @param optionalFragment optional fragment, may be null
     * @return URI formatted from the parameters
     */
    @Override
    public URI getURIforConfigLocation(ConfigStorageLocation configLocation, String key, String optionalFragment)
        {
        if (configLocation.getStorage() != this)
            throw new ConfigException(ConfigException.ConfigExceptionReason.CODE_LOGIC_ERROR);
        Path path = (Path) configLocation.getHandle();
        if (key != null && !key.isEmpty())
            {
            path = path.resolve(key);
            }
        String uristring = path.toAbsolutePath().toUri().toString();
        if (optionalFragment != null && !optionalFragment.isEmpty())
            {
            uristring += "#"+org.metabit.platform.support.config.spi.UriFragments.encode(optionalFragment);
            }
        return URI.create(uristring);
        }

    /**
     * try to read config.
     * also, take notes whether it complies with the schema, and whether it is writeable
     *
     * @param sanitizedConfigName
     * @param location
     * @param layeredCfg          layered config collection to collect this into. -- abstract to ConfigCollection?
     */
    @Override
    public void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation location, LayeredConfigurationInterface layeredCfg)
        {
        // 1. test entry to match with this source.
        if (location.getStorage() != this)
            {
            logger.debug("non-matching source called for config reading"); // caller should check this before!
            return; // not for us
            }
        // 2. go looking.
        // we may cast, because "this" = us is who set the storage instance handle in the first place, so we know what type it is.
        Path locationPath = (Path) location.getHandle();
        // das ist eine URI! String locationPath2 = source.toLocationString();
        // shouldn't this be in the location, and be returned by location.get
        // iterate through all locations
        // use the prioritized read-list

        // Watch the parent directory for ANY new files appearing
        fileChangeWatcher.addDirectory(locationPath, location);

        // a directory the platform announced (systemd ConfigurationDirectory=) is checked again at every read, so a
        // directory that became writable for others delivers nothing; the old layers are then dropped (since 0.9.2).
        // Still watched: once fixed, the next change reads it again.
        if (!announcedDirectoryStillTrusted(locationPath, location, layeredCfg))
            { return; }

        // First: the Main File (lowest priority)
        for (ConfigFileFormatInterface fileFormat : readFormatList)
            {
            List<String> extensions = fileFormat.getFilenameExtensions();
            for (final String extension : extensions)
                {
                String filename = sanitizedConfigName+extension;
                ConfigLayerInterface cfg = attemptToReadConfigOrReturnNull(locationPath, filename, location, fileFormat, layeredCfg);
                if (cfg != null)
                    {
                    // layeredCfg does not store the location, it checks the scope only; so we don't need to derive the actual ConfigStorageLocation here.
                    layeredCfg.add(cfg, location);
                    }
                else // else add watch to get it when it turns up later?
                    {
                    try
                        {
                        // ... or invalid format in the file!
                        Path nonExistingFile = locationPath.resolve(sanitizedConfigName+extension);
                        fileChangeWatcher.addFile(nonExistingFile, location);
                        }
                    catch (InvalidPathException e) // for added safety
                        {
                        logger.warn("InvalidPathException when adding a Path for later access", e);
                        }
                    }
                }
            }

        // Second: the .d Fragments (higher priority)
        Path dotDPath = locationPath.resolve(sanitizedConfigName + ".d");
        File dotDDir = dotDPath.toFile();
        if (dotDDir.exists() && dotDDir.isDirectory())
            {
            if (!dotDDir.canRead())
                {
                logger.warn("unreadable .d directory found at "+LogSafe.text(dotDPath.toAbsolutePath()));
                ConfigEvent event = ConfigEventBuilder.create()
                        .severity(ConfigEvent.Severity.WARNING)
                        .domain(ConfigEvent.Domain.DISCOVERY)
                        .kind(ConfigEvent.Kind.SKIPPED_PERMISSION_DENIED)
                        .detailCode("FS_DISCOVERY_PERMISSION_DENIED")
                        .message("unreadable .d directory skipped")
                        .location(location)
                        .scope(location.getScope())
                        .remediation(ConfigEvent.Remediation.CHECK_PERMISSIONS)
                        .remediationMessage("Check read permissions for " + LogSafe.text(dotDPath.toAbsolutePath()))
                        .build();
                // the context comes from init(); without it, the warning above is all there is
                if (this.ctx != null)
                    {
                    EventRecorder.record(event, this.ctx);
                    }
                return;
                }
            // everything but directories: a FIFO or device named like a fragment is reported when read (MLIB-181)
            File[] files = dotDDir.listFiles(f->!f.isDirectory());
            if (files != null && files.length > 0)
                {
                Arrays.sort(files, Comparator.comparing(File::getName));
                for (File fragment : files)
                    {
                    String fragmentName = fragment.getName();
                    if (isGhostFile(fragmentName))
                        {
                        continue;
                        }
                    // never a legitimate configuration name; could forge log output (CWE-117)
                    if (LogSafe.containsUnsafeCharacters(fragmentName))
                        {
                        logger.warn("skipped .d fragment with control characters in its name: \""+LogSafe.text(fragment.getAbsolutePath())+"\"");
                        if (this.ctx != null)
                            {
                            EventRecorder.record(ConfigEventBuilder.create()
                                    .severity(ConfigEvent.Severity.WARNING)
                                    .domain(ConfigEvent.Domain.DISCOVERY)
                                    .kind(ConfigEvent.Kind.SKIPPED_UNREADABLE)
                                    .detailCode("FS_DISCOVERY_UNSAFE_NAME")
                                    .message("fragment with control characters in its name skipped")
                                    .location(location)
                                    .scope(location.getScope())
                                    .remediation(ConfigEvent.Remediation.NONE)
                                    .remediationMessage("Rename the file " + LogSafe.text(fragment.getAbsolutePath()))
                                    .build(), this.ctx);
                            }
                        continue;
                        }
                    boolean foundFormat = false;
                    // For fragments, we also respect the format priorities if multiple extensions match, 
                    // but we need to check which format this specific file matches.
                    for (ConfigFileFormatInterface fileFormat : readFormatList)
                        {
                        for (String extension : fileFormat.getFilenameExtensions())
                            {
                            if (fragmentName.endsWith(extension))
                                {
                                ConfigLayerInterface cfg = attemptToReadConfigOrReturnNull(dotDPath, fragmentName, location, fileFormat, layeredCfg);
                                if (cfg != null)
                                    {
                                    layeredCfg.add(cfg, location);
                                    }
                                foundFormat = true;
                                break;
                                }
                            }
                        if (foundFormat)
                            {
                            break;
                            }
                        }
                    }
                }
            // Watch the .d directory for new fragments
            fileChangeWatcher.addDirectory(dotDPath);
            }
        else
            {
            // @TODO Watch for the .d directory to be created
            // fileChangeWatcher.addFile(dotDPath, location); // cannot watch directory via addFile
            }

        return;
        }

    /**
     * @param configName   name of the configuration, also used as filename if applicable
     * @param location     location to create it in
     * @param configScheme the ConfigSchema to use, defining the file format and possible entries
     * @param layeredCfg   the layeredCfg to apply it to
     * @return newly instantiated layer interface, or null
     */
    @Override
    public ConfigLayerInterface createConfigurationLayer(String configName, ConfigStorageLocation location, ConfigSchema configScheme, LayeredConfigurationInterface layeredCfg)
        {
        // 1. test entry to match with this source.
        if (location.getStorage() != this)
            {
            logger.debug("non-matching source called for config creation"); // caller should check this before!
            return null;
            }
        // 2. go looking.
        Path locationPath = (Path) location.getHandle();
        if (!location.isWriteable()) // core skips these; also refused when called directly
            {
            logger.debug("no configuration is created in read-only search location \""+LogSafe.text(locationPath)+"\"");
            return null;
            }

        // Use all available file formats for creation, giving preference to writeFormatList
        List<ConfigFileFormatInterface> formatsToTry = new ArrayList<>(writeFormatList);
        for (ConfigFileFormatInterface f : fileFormats)
            {
            if (!formatsToTry.contains(f))
                formatsToTry.add(f);
            }

        // a file of this configuration that may not be written occupies the location: no second file in another
        // format next to it; the caller tries the next location (MLIB-191)
        for (ConfigFileFormatInterface fileformat : formatsToTry)
            {
            for (final String extension : fileformat.getFilenameExtensions())
                {
                File existing = locationPath.resolve(configName+extension).toFile();
                if (existing.exists() && !existing.canWrite())
                    {
                    logger.debug("no configuration is created in \""+LogSafe.text(locationPath)+"\": "+LogSafe.text(existing.getName())+" exists and is not writeable");
                    return null;
                    }
                }
            }

        for (ConfigFileFormatInterface fileformat : formatsToTry)
            {
            List<String> extensions = fileformat.getFilenameExtensions();
            for (final String extension : extensions)
                {
                final String expectedFilename = configName + extension;
                // Check if we already have a matching writeable layer loaded from this search location.
                List<ConfigLayerInterface> loaded = layeredCfg.getLayers();
                for (ConfigLayerInterface existing : loaded)
                    {
                    if (existing.getScope() == location.getScope() && existing.isWriteable())
                        {
                        ConfigStorageLocation source = existing.getLocation();
                        if (source.getStorage() == this)
                            {
                            Path actualFile = (Path) source.getHandle();
                            if (actualFile.getParent().equals(locationPath) && actualFile.getFileName().toString().equals(expectedFilename))
                                {
                                return existing;
                                }
                            }
                        }
                    }

                ConfigLayerInterface cfg = attemptToCreateConfigOrReturnNull(locationPath, expectedFilename, location, fileformat, layeredCfg);
                if (cfg != null)
                    {
                    // Re-set the source for the created layer to have a more precise location
                    // For single-file configurations, the derived location handle should point to the directory, 
                    // so that further relative resolutions (like in RawWriteTest) work correctly.
                    ConfigStorageLocation derivedLocation = location.derive(locationPath);
                    layeredCfg.add(cfg, derivedLocation);
                    return cfg;
                    }
                }
            }

        logger.debug("File storage could not create requested configuration \""+LogSafe.text(configName)+"\"");
        return null;
        }

    /**
     * @param sanitizedConfigName the name of the configuration; may be used as filename
     * @param searchLocation      location to look in / where to get it from
     * @param blobConfig          the blob config we're working on
     */
    @Override
    public void updateBlobConfigurations(String sanitizedConfigName, ConfigStorageLocation searchLocation, BlobSink blobConfig)
        {
        // 1. test entry to match with this source.
        if (searchLocation.getStorage() != this)
            {
            logger.debug("non-matching source called for config reading"); // caller should check this before!
            return; // not for us
            }
        // 2. go looking.
        // we may cast, because "this" = us is who set the storage instance handle in the first place, so we know what type it is.
        Path locationPath = (Path) searchLocation.getHandle();
        blobConfig.addPath(searchLocation, locationPath);

        // iterate through all locations
        // use the prioritized read-list

        // BLOBs, by definition, don't do File Formats.
        List<String> extensions = blobConfig.getFilenameExtensions();
        for (final String extension : extensions)
            {
            try
                {
                // attempt to read file (not layer)
                Path file = locationPath.resolve(sanitizedConfigName+extension);
                if (file.toFile().exists())
                    {
                    if (!file.toFile().isFile())
                        {
                        logger.warn("BLOB at "+LogSafe.text(file)+" is not a file");
                        continue;
                        }
                    if (!file.toFile().canRead())
                        {
                        logger.warn("BLOB at "+LogSafe.text(file)+" cannot be read");
                        continue;
                        }
                    boolean writeable = file.toFile().canWrite();
                    // the location of the file itself, not where we were searching
                    ConfigStorageLocation actualLocation = searchLocation.derive(file);
                    blobConfig.addFile(actualLocation, file, writeable);
                    }
                }
            catch (InvalidPathException e) // for added safety
                {
                logger.warn("InvalidPathException when trying to access a file BLOB", e);
                }
            }
        return;
        }

    @Override
    public java.util.Set<ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location)
        {
        Set<ConfigDiscoveryInfo> foundConfigs = new HashSet<>();
        Object handle = location.getHandle();
        if (handle instanceof Path)
            {
            Path directory = (Path) handle;
            File dirFile = directory.toFile();
            if (!dirFile.isDirectory())
                {
                // a missing directory is normal; one hidden by a parent without access rights is not
                if (isAccessDenied(directory))
                    {
                    reportUnreadableSearchPath(location, directory);
                    }
                }
            else if (!dirFile.canRead() || !dirFile.canExecute())
                {
                reportUnreadableSearchPath(location, directory);
                }
            else
                {
                File[] files = dirFile.listFiles();
                if (files == null)
                    {
                    reportUnreadableSearchPath(location, directory);
                    }
                else
                    {
                    final boolean locationWriteable = location.isWriteable(); // false in read-only locations (MLIB-197)
                    for (File file : files)
                        {
                        String fileName = file.getName();
                        if (isGhostFile(fileName))
                            {
                            continue;
                            }
                        if (file.isFile())
                            {
                            // the config name is the file name without the extension of a format we have
                            for (ConfigFileFormatInterface format : listingFormats())
                                {
                                String dotExt = matchingExtension(format, fileName);
                                if (dotExt != null)
                                    {
                                    String configName = fileName.substring(0, fileName.length()-dotExt.length());
                                    URI uri = getURIforConfigLocation(location, configName, null);
                                    foundConfigs.add(new ConfigDiscoveryInfo(configName, location.getScope(), uri, format.getFormatID(), locationWriteable && file.canWrite()));
                                    }
                                }
                            }
                        else if (file.isDirectory() && fileName.endsWith(".d"))
                            {
                            String configName = fileName.substring(0, fileName.length() - 2);
                            URI uri = getURIforConfigLocation(location, configName, null);
                            // For .d directories, we don't have a single format.
                            // We can use a special format ID or just pick one if we want to indicate it's a config.
                            // However, .d by itself is not a format.
                            foundConfigs.add(new ConfigDiscoveryInfo(configName, location.getScope(), uri, "DIR", locationWriteable && file.canWrite()));
                            }
                        }
                    }
                }
            }
        return foundConfigs;
        }

    /**
     * tell a directory hidden by missing access rights from one that does not exist.
     * File.isDirectory() returns false for both.
     *
     * @param directory the directory to check
     * @return true if the operating system denied access to it (or to a parent directory)
     */
    private static boolean isAccessDenied(Path directory)
        {
        try
            {
            java.nio.file.Files.readAttributes(directory, java.nio.file.attribute.BasicFileAttributes.class);
            return false;
            }
        catch (java.nio.file.AccessDeniedException e)
            {
            return true;
            }
        catch (IOException|SecurityException e)
            {
            return false; // does not exist, or another problem than access rights
            }
        }

    /**
     * report a search path directory that cannot be listed for lack of access rights,
     * so discovery does not silently look empty.
     *
     * @param location  the location of the directory
     * @param directory the directory
     */
    /**
     * @return true unless the location is an announced directory whose trust check fails now (reported: WARNING and a
     * SOURCE_UNAVAILABLE event, {@code FS_DISCOVERY_DIRECTORY_UNTRUSTED})
     */
    private boolean announcedDirectoryStillTrusted(Path directory, ConfigStorageLocation location, LayeredConfigurationInterface layeredCfg)
        {
        java.util.function.Supplier<String> recheck = announcedChecks.get(directory);
        if (recheck == null)
            { return true; }
        String reason = recheck.get();
        if (reason == null)
            { return true; }
        String message = "directory "+LogSafe.text(directory)+" ("+LogSafe.text(location.getOrigin())+") not read: "+LogSafe.text(reason);
        if (logger != null)
            { logger.warn(message); }
        if (this.ctx != null)
            {
            ConfigEvent event = ConfigEventBuilder.create()
                    .severity(ConfigEvent.Severity.WARNING)
                    .domain(ConfigEvent.Domain.DISCOVERY)
                    .kind(ConfigEvent.Kind.SOURCE_UNAVAILABLE)
                    .detailCode("FS_DISCOVERY_DIRECTORY_UNTRUSTED")
                    .message(message)
                    .configName((layeredCfg == null) ? null : layeredCfg.getConfigName())
                    .location(location)
                    .scope(location.getScope())
                    .remediation(ConfigEvent.Remediation.CHECK_PERMISSIONS)
                    .remediationMessage("Only root (HOST) or the user (USER) may own and write "+LogSafe.text(directory)+" and its parent directories")
                    .build();
            if (layeredCfg != null)
                { EventRecorder.record(event, layeredCfg, this.ctx); }
            else
                { EventRecorder.record(event, this.ctx); }
            }
        return false;
        }

    private void reportUnreadableSearchPath(ConfigStorageLocation location, Path directory)
        {
        if (!reportedUnreadablePaths.add(directory.toAbsolutePath()))
            { return; } // once per directory: registration and discovery both find it
        String path = LogSafe.text(directory.toAbsolutePath());
        if (logger != null)
            { logger.warn("search path not readable (permission denied), configuration from it is missing: "+path); }
        if (this.ctx != null)
            {
            EventRecorder.record(ConfigEventBuilder.create()
                    .severity(ConfigEvent.Severity.WARNING)
                    .domain(ConfigEvent.Domain.DISCOVERY)
                    .kind(ConfigEvent.Kind.SKIPPED_PERMISSION_DENIED)
                    .detailCode("FS_SEARCH_PATH_PERMISSION_DENIED")
                    .message("search path not readable (permission denied)")
                    .location(location)
                    .scope(location.getScope())
                    .remediation(ConfigEvent.Remediation.CHECK_PERMISSIONS)
                    .remediationMessage("Check read and access permissions for "+path+" and its parent directories")
                    .build(), this.ctx);
            }
        }

    @Override
    public boolean hasChangedSincePreviousCheck(Object storageInstanceHandle)
        {
        if (storageInstanceHandle instanceof Path)
            return fileChangeWatcher.hasChanged((Path) storageInstanceHandle);
        return false;
        }

    public void triggerChangeCheck(Object storageInstanceHandle)
        {
        if (storageInstanceHandle instanceof Path)
            fileChangeWatcher.processFileChangeEvent((Path) storageInstanceHandle);
        }

    private ConfigLayerInterface attemptToCreateConfigOrReturnNull(Path fileLocation, String fileName, ConfigStorageLocation location, ConfigFileFormatInterface fileformat, LayeredConfigurationInterface layeredCfg)
        {
        try
            {
            //  das ist eine URI locationString2 = location.toLocationString();
            Path fileWithPath = fileLocation.resolve(fileName);
            File file = fileWithPath.toFile();
            if (file.exists())
                {
                if (!file.canWrite())
                    {
                    // nothing can be created or written here; let the caller try the next location (MLIB-191). Before
                    // 0.9.1 the read-only file was read again and returned, adding a duplicate layer nobody could write.
                    logger.debug("config file \""+LogSafe.text(fileWithPath)+"\" exists but is not writeable");
                    return null;
                    }
                logger.debug("Config file already exists at \""+LogSafe.text(fileWithPath)+"\", returning existing content as layer");
                return attemptToReadConfigOrReturnNull(fileLocation, fileName, location, fileformat, layeredCfg);
                }
            
            File parentDir = fileWithPath.getParent().toFile();
            if (!parentDir.exists())
                {
                if (createMissingPaths)
                    {
                    if (!parentDir.mkdirs())
                        {
                        logger.debug("could not create config file directory \""+LogSafe.text(parentDir.getAbsolutePath())+"\"");
                        return null;
                        }
                    }
                else
                    {
                    logger.debug("config file directory \""+LogSafe.text(parentDir.getAbsolutePath())+"\" does not exist and createMissingPaths is false");
                    return null;
                    }
                }
            else if (!parentDir.canWrite())
                {
                logger.debug("config file directory \""+LogSafe.text(parentDir.getAbsolutePath())+"\" not writeable");
                return null;
                }
            // OK, all ready - now let's try to create a file, by file format.
            logger.trace("attempting to create file "+LogSafe.text(file.getAbsolutePath()));
            ConfigLayerInterface layerInstance = fileformat.createFile(fileWithPath, location);
            fileChangeWatcher.addFile(fileWithPath, location); // + layerInstance?
            return layerInstance;
            }
        catch (InvalidPathException ex)
            {
            logger.debug("invalid config file path: \""+LogSafe.text(fileLocation)+"\" + \""+LogSafe.text(fileName)+"\"");
            return null;
            }
        catch (SecurityException ex)
            {
            logger.debug("access to config file denied by the security manager: \""+LogSafe.text(fileLocation)+"\" + \""+LogSafe.text(fileName)+"\"");
            return null;
            }
        }

    /**
     * a warning for an entry of {@code FILES_ADDITIONAL_*_DIRECTORIES} that is relative or contains {@code ..}
     * (since 0.9.2, MLIB-210). Such entries are used, not refused: these settings come from code or the component
     * file on the class path only, i.e. from the developers, never from a runtime setting (the filesystem module does
     * not offer them as runtime settings; {@code AdditionalDirectoryWarningTest} keeps it so). Offering them as
     * runtime settings would need the checks of {@code addPathToSearchList()}.
     *
     * @param setting the setting's name
     * @param entry   the entry as given (with a scope prefix, if any)
     * @param path    its path
     * @param userDir the working directory relative paths resolve against; may be null
     * @return the warning, or null if the entry is absolute and has no {@code ..}
     */
    static String doubtfulDirectoryEntry(String setting, String entry, Path path, String userDir)
        {
        boolean parentStep = false;
        for (Path name : path)
            {
            if ("..".equals(name.toString()))
                { parentStep = true; break; }
            }
        boolean relative = !path.isAbsolute();
        if (!parentStep && !relative)
            { return null; }
        StringBuilder text = new StringBuilder(setting).append(" entry \"").append(LogSafe.text(entry)).append("\" is used, but");
        if (relative)
            {
            text.append(" it is a relative path: it resolves against the working directory");
            if (userDir != null)
                { text.append(" (now ").append(LogSafe.text(userDir)).append(')'); }
            text.append(", which depends on how the program is started");
            }
        if (parentStep)
            { text.append(relative ? "; and" : "").append(" it contains \"..\", which leaves the directory it names"); }
        return text.append(parentStep ? ". Use an absolute path without \"..\"." : ". Use an absolute path.").toString();
        }

    private void prependToSearchlistScope(FactorySettings settings, ConfigFeatureInterface additionalUserDirectories, SearchLocationList searchList, ConfigScope defaultScope)
        {
        String subpath = settings.getString(ConfigFeature.SUB_PATH);
        if (subpath == null) subpath = ""; // avoid nullPtr errors
        if (settings.isSet(additionalUserDirectories))
            {
            // iterate through our parameters; resolve, and if valid, insert. for the correct order in the result, we do this backwards.
            List<String> dirnames = settings.getStrings(additionalUserDirectories);
            ListIterator<String> liter = dirnames.listIterator(dirnames.size());
            final Pattern regex = Pattern.compile("(\\w+):(.+)", Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);

            while (liter.hasPrevious())
                {
                String current = liter.previous();
                try // add at front of scope to give higher priority for finding/writing
                    {
                    ConfigScope scope = defaultScope;
                    String pathname = current;

                    Matcher m = regex.matcher(current);
                    if (m.matches() && !isDriveLetter(m.group(1)))
                        {
                        try
                            {
                            scope = ConfigScope.valueOf(m.group(1).toUpperCase(Locale.ROOT));
                            pathname = m.group(2);
                            }
                        catch (IllegalArgumentException e)
                            {
                            // a misspelt scope must not silently turn into a path in the default scope
                            logger.warn(additionalUserDirectories.name()+" entry \""+LogSafe.text(current)+"\" skipped: unknown scope \""+LogSafe.text(m.group(1))
                                    +"\". Valid: "+Arrays.toString(ConfigScope.values())+".");
                            continue;
                            }
                        }
                    // a POLICY: prefix in productive mode needs the code-only opt-in
                    PolicyLocationGuard.checkApplicationLocation(settings, scope, additionalUserDirectories.name()+" entry \""+LogSafe.text(current)+"\"");

                    Path path = Paths.get(pathname);
                    String doubtful = doubtfulDirectoryEntry(additionalUserDirectories.name(), current, path, System.getProperty("user.dir"));
                    if (doubtful != null)
                        { logger.warn(doubtful); }
                    if (!subpath.isEmpty())
                        { path = path.resolve(subpath); }
                    addDirectoryToSearchListIfAccessible(searchList, path, scope, false);
                    }
                catch (InvalidPathException ex)
                    {
                    logger.warn("user-supplied search path invalid: \""+LogSafe.text(current)+"\"");
                    }
                }
            }
        return;
        }

    @Override
    public void close()
        {
        // clean up directory handles and file handles, insofar in use.
        if (fileChangeWatcher == null)
            {
            return;
            }
        try
            {
            fileChangeWatcher.cleanup(); // also shutdown included
            }
        catch (IOException e)
            {
            logger.error("file change watcher closed with exception", e);
            }
        }


    /**
     * read one file with the given format.
     *
     * @param layeredCfg the configuration the layer is read for; context for reporting a parse problem
     * @return the layer, or null if the file is missing, unreadable or cannot be parsed (a parse problem is reported)
     */
    private ConfigLayerInterface attemptToReadConfigOrReturnNull(final Path fileLocation, String fileName, final ConfigStorageLocation location, ConfigFileFormatInterface fileformat, LayeredConfigurationInterface layeredCfg)
        {
        try
            {
            Path filePath = fileLocation.resolve(fileName);
            File file = filePath.toFile();
            fileChangeWatcher.addFile(filePath, location); // if successful, add to watches . + contentLayer as parameter?
            if (file.exists() == false)
                {
                // this is quite normal.
                logger.trace("failed attempt to access file :\""+LogSafe.text(filePath.toAbsolutePath())+"\"");
                return null;
                }
            if (file.isDirectory())
                {
                logger.warn("strange behaviour: directory specified as config file:\""+LogSafe.text(filePath.toAbsolutePath())+"\"");
                return null;
                }
            // regular files only, after following links (MLIB-181): opening a FIFO blocks, a device such as /dev/zero
            // never ends, and neither is configuration. A file swapped for one of these between this check and the
            // open is not caught; whoever can do that controls the configuration anyway.
            if (!Files.isRegularFile(filePath))
                {
                reportRefusedFile(location, fileformat, filePath, layeredCfg, "FS_DISCOVERY_NOT_REGULAR_FILE",
                        "not a regular file (a FIFO, socket or device); skipped",
                        "Replace "+LogSafe.text(filePath.toAbsolutePath())+" with a regular file, or remove it.");
                return null;
                }
            if (file.canRead() == false)
                {
                logger.warn("config file exists, but cannot be read :\""+LogSafe.text(filePath.toAbsolutePath())+"\"");
                return null;
                }
            // the storage opens the file, the format only parses the stream (since 0.9.0); the layer's location
            // carries the file's path, for writing back and change checks
            logger.trace("attempting to read config file "+LogSafe.text(file.getAbsolutePath()));
            try (BoundedInputStream in = new BoundedInputStream(Files.newInputStream(filePath), maxFileSize))
                {
                try
                    {
                    ConfigLayerInterface layer = fileformat.readStream(in, location.child(fileformat, filePath));
                    if (!in.isLimitExceeded()) // a format may have caught the exception and kept what it had
                        { return layer; }
                    }
                catch (ConfigParseException | RuntimeException ex)
                    {
                    if (!in.isLimitExceeded()) // a format may wrap the exception of the bounded stream
                        { throw ex; }
                    }
                // the whole file is refused, never a partial layer
                reportRefusedFile(location, fileformat, filePath, layeredCfg, "FS_DISCOVERY_FILE_TOO_LARGE",
                        "larger than "+FilesystemFeatures.MAX_SIZE.name()+" ("+in.getMax()+" bytes); refused as a whole",
                        "Make the file smaller, or raise "+FilesystemFeatures.MAX_SIZE.name()+" in code.");
                return null;
                }
            }
        catch (IOException ex)
            {
            logger.warn("config file could not be read: \""+LogSafe.text(fileLocation)+"\" + \""+LogSafe.text(fileName)+"\"");
            return null;
            }
        catch (ConfigParseException ex)
            {
            // files are no secret store; the schema decides whether the parser's text may be shown
            ParseProblemReporter.report(ex, location, layeredCfg, false);
            return null;
            }
        catch (InvalidPathException ex)
            {
            logger.debug("invalid config file path: \""+LogSafe.text(fileLocation)+"\" + \""+LogSafe.text(fileName)+"\"");
            return null;
            }
        catch (SecurityException ex)
            {
            logger.debug("access to config file denied by the security manager: \""+LogSafe.text(fileLocation)+"\" + \""+LogSafe.text(fileName)+"\"");
            return null;
            }
        }

    /**
     * a file that is refused before or while reading (MLIB-181): WARNING and a DISCOVERY event, naming the file,
     * never its content.
     */
    private void reportRefusedFile(ConfigStorageLocation location, ConfigFileFormatInterface fileformat, Path filePath,
                                   LayeredConfigurationInterface layeredCfg, String detailCode, String reason, String remediation)
        {
        String message = "config file \""+LogSafe.text(filePath.toAbsolutePath())+"\" "+reason;
        logger.warn(message);
        if (this.ctx == null)
            { return; }
        ConfigEvent event = ConfigEventBuilder.create()
                .severity(ConfigEvent.Severity.WARNING)
                .domain(ConfigEvent.Domain.DISCOVERY)
                .kind(ConfigEvent.Kind.SOURCE_UNAVAILABLE) // lower layers supply the values instead; kept at the default event level
                .detailCode(detailCode)
                .message(message)
                .configName((layeredCfg == null) ? null : layeredCfg.getConfigName())
                .location(location.child(fileformat, filePath))
                .scope(location.getScope())
                .remediation(ConfigEvent.Remediation.NONE)
                .remediationMessage(remediation)
                .build();
        if (layeredCfg != null)
            { EventRecorder.record(event, layeredCfg, this.ctx); }
        else
            { EventRecorder.record(event, this.ctx); }
        }

    public boolean initTestModeFileSearchLocations(SearchLocationList searchList, final String companyName, final String applicationName, String subDir, EnumMap<ConfigScope, List<String>> additionalTestDirs)
        {
        int successes = 0;

        // 1. check whether we can access ./src/test at all.
        Path mavenTestBaseDirPath = Paths.get(".", "src", "test");
        File mavenTestBaseDir = mavenTestBaseDirPath.toFile();
        if (mavenTestBaseDir.exists() && mavenTestBaseDir.canRead())
            {
            // first: the application defaults at ./src/test/config/<COMPANYNAME>/<APPLICATIONNAME>/ for the application-wide, pseudo-generic configs.
            // these are entered at APPLICATION scope. The "config" is to mirror the paths on *ix systems, but without the leading dot for test mode ease.
            Path companyNameRelative;
            if (companyName == null || companyName.trim().isEmpty())
                {
                companyNameRelative = Paths.get("config", applicationName);
                }
            else
                {
                companyNameRelative = Paths.get("config", companyName, applicationName);
                }
            if ((subDir != null) && (!subDir.isEmpty()))
                companyNameRelative = companyNameRelative.resolve(subDir);
            Path applicationTestConfigs = mavenTestBaseDirPath.resolve(companyNameRelative);
            logger.debug("checking TEST_MODE application directory \""+LogSafe.text(applicationTestConfigs)+"\"");
            addDirectoryToSearchListIfAccessible(searchList, applicationTestConfigs, ConfigScope.APPLICATION, true);
            successes++;

            // second: test-specific ./src/test/resources/config with subdirectories, subdirectories using scope name in caps
            Path mavenTestResourceDirectory2 = Paths.get(".", "src", "test", "resources", "config");
            for (ConfigScope scope : ConfigScope.values()) // relying on guaranteed order of Java enums
                {
                Path subdirRelativePath = mavenTestResourceDirectory2.resolve(scope.name());
                if ((subDir != null) && (!subDir.isEmpty()))
                    subdirRelativePath = subdirRelativePath.resolve(subDir);
                if (java.nio.file.Files.exists(subdirRelativePath))
                    {
                    logger.debug("checking TEST_MODE scope "+scope.name()+" directory \""+LogSafe.text(subdirRelativePath)+"\"");
                    addDirectoryToSearchListIfAccessible(searchList, subdirRelativePath, scope, true);
                    successes++;
                    }
                }
            }
        else
            {
            logger.debug("no test resources found or readable at \""+mavenTestBaseDirPath+"\"");
            }

        // 2. scoped test mode directories, as explicitly specified in settings: intentional overrides, so they rank
        // HIGHEST in their scope. Within a scope a later entry ranks higher, so they go after the default test
        // resources above, each list in reverse: the first directory listed ranks highest (MLIB-191; before 0.9.1
        // they ranked below the default test resources).
        if (additionalTestDirs != null)
            {
            try // type check implicit here
                {
                for (Map.Entry<ConfigScope, List<String>> entry : additionalTestDirs.entrySet())
                    {
                    List<String> dirs = entry.getValue();
                    for (int i = dirs.size() - 1; i >= 0; i--)
                        {
                        Path searchPath = Paths.get(dirs.get(i));
                        if ((subDir != null) && (!subDir.isEmpty()))
                            searchPath = searchPath.resolve(subDir);
                        final ConfigScope scope = entry.getKey();
                        // always add these, even if they don't exist, as they are intentional test overrides.
                        additionalTestDirsList.add(searchPath);
                        logger.debug("adding additional test dir to search list: " + LogSafe.text(searchPath) + " scope: " + scope);
                        addDirectoryToSearchListIfAccessible(searchList, searchPath, scope, true);
                        successes++;
                        }
                    }
                }
            catch (ClassCastException ex)
                {
                logger.error("illegal parameter for directories has been smuggled in", ex);
                return false; // cannot throw exception here, but stop the init.
                }
            }

        // evaluation
        if (successes == 0)
            {
            logger.warn("none of the test configuration directories was accessible!");
            return false;
            }
        return true;
        }


    /**
     * Initializes the file search locations for application configuration files based on the operating system
     * conventions.
     * It populates the provided {@code SearchLocationList} with default paths *locations*.
     * These are not checked for existence at this time; if they come into existence later, fine.
     *
     * @param searchList      the list of configuration locations to populate with default system paths.
     * @param os              the operating system on which the application is running. This is used to determine
     *                        OS-specific paths for configuration files.
     * @param companyName     the name of the company to include in constructing configuration file paths where relevant.
     * @param applicationName the application name, used to construct configuration directory paths.
     * @param subDir          an optional subdirectory to append to the constructed configuration file paths;
     *                        if {@code null}, an empty string will be used as the default.
     * @return {@code true} if at least one configuration directory was successfully added to the search list;
     *         {@code false} if no configuration directories could be added.
     */
    public boolean initFileSearchLocations(SearchLocationList searchList, final OperatingSystem os, final String companyName, final String applicationName, String subDir)
        {
        if (subDir == null)
            subDir = "";

        SearchPathInitializer initializer = SEARCH_PATH_INITIALIZERS.get(os);
        if (initializer == null)
            {
            initializer = new DefaultSearchPaths();
            }
        initializer.initSearchPaths(searchList, companyName, applicationName, subDir, this);
        addApplicationDirectories(searchList, os, applicationName, subDir);

        if (searchList.isEmpty())
            {
            logger.warn("default configuration directory initialization failed");
            return false;
            }
        return true;
        }



    /** what the launch-folder detection reads; tests replace it */
    ApplicationDirectory.Environment launchEnvironment = ApplicationDirectory.Environment.SYSTEM;

    /**
     * APPLICATION scope (since 0.9.2): the installation's folder, with {@code .config/<app>/<subPath>} and
     * {@code <app>/<subPath>}. {@link FilesystemFeatures#APPLICATION_DIRECTORY} if set (every OS); otherwise, on
     * Windows and macOS, the launch folder ({@link ApplicationDirectory}); on macOS not inside an {@code .app} bundle,
     * whose resources are the shipped defaults. Other OSes have no launch-folder entry (yet).
     */
    void addApplicationDirectories(SearchLocationList searchList, OperatingSystem os, String applicationName, String subDir)
        {
        Path appDir = configuredApplicationDirectory();
        if (appDir == null && (os == OperatingSystem.WINDOWS || os == OperatingSystem.MACOS))
            {
            ApplicationDirectory.Detected detected = ApplicationDirectory.detect(launchEnvironment);
            appDir = detected.directory;
            if (appDir != null && os == OperatingSystem.MACOS && MacOsSearchPaths.isInsideAppBundle(appDir))
                {
                logDebug("launch folder inside an application bundle, no APPLICATION directory: "+LogSafe.text(appDir.toString()));
                appDir = null;
                }
            else if (appDir != null)
                { logDebug("APPLICATION directory ("+detected.how+"): "+LogSafe.text(appDir.toString())); }
            else
                { logDebug("no APPLICATION directory: "+detected.how); }
            }
        if (os == OperatingSystem.WINDOWS)
            { warnAboutFormerApplicationDirectory(appDir, applicationName, subDir); }
        if (appDir != null)
            {
            addPathToSearchList(searchList, appDir.toString(), ConfigScope.APPLICATION, ".config", applicationName, subDir);
            addPathToSearchList(searchList, appDir.toString(), ConfigScope.APPLICATION, applicationName, subDir);
            }
        }

    /** {@link FilesystemFeatures#APPLICATION_DIRECTORY}: absolute, without {@code ..}; null if unset or not usable */
    private Path configuredApplicationDirectory()
        {
        String value = (ctx == null) ? null : ctx.getSettings().getString(FilesystemFeatures.APPLICATION_DIRECTORY);
        if (value == null || value.trim().isEmpty())
            { return null; }
        try
            {
            Path p = Paths.get(value.trim());
            for (Path segment : p)
                {
                if ("..".equals(segment.toString()))
                    {
                    logWarn(FilesystemFeatures.APPLICATION_DIRECTORY.name()+" contains '..', ignored: "+LogSafe.text(value));
                    return null;
                    }
                }
            if (!p.isAbsolute())
                {
                logWarn(FilesystemFeatures.APPLICATION_DIRECTORY.name()+" is not an absolute path, ignored: "+LogSafe.text(value));
                return null;
                }
            return p.normalize();
            }
        catch (InvalidPathException e)
            {
            logWarn(FilesystemFeatures.APPLICATION_DIRECTORY.name()+" is not a valid path, ignored: "+LogSafe.text(value));
            return null;
            }
        }

    /**
     * Windows: until 0.9.1 the APPLICATION folder was the filesystem module's own folder. If configuration is still
     * there and that folder is no longer searched, say so once. Remove in 0.9.10 (with the other 0.8/0.9.1 leftovers).
     * macOS is not affected: before 0.9.2 macOS was not recognised and had no APPLICATION directory.
     */
    private void warnAboutFormerApplicationDirectory(Path appDir, String applicationName, String subDir)
        {
        Path former = ApplicationDirectory.libraryFolder(launchEnvironment);
        if (former == null || former.equals(appDir) || applicationName == null || applicationName.isEmpty())
            { return; }
        Path[] candidates = { former.resolve(".config").resolve(applicationName), former.resolve(applicationName) };
        for (Path candidate : candidates)
            {
            Path withSub = (subDir == null || subDir.isEmpty()) ? candidate : candidate.resolve(subDir);
            if (Files.isDirectory(withSub))
                {
                logWarn("configuration in "+LogSafe.text(withSub.toString())+" is no longer read (the APPLICATION folder "
                        +"until 0.9.1); the APPLICATION folder is now "
                        +((appDir == null) ? "none (set FILES_APPLICATION_DIRECTORY)" : LogSafe.text(appDir.toString())));
                return; // once
                }
            }
        }

    private void logDebug(String message)
        {
        if (logger != null)
            { logger.debug(message); }
        }

    /* "C:\path": a Windows drive letter, not a scope name. No scope name has a single letter. */
    static boolean isDriveLetter(String prefix)
        {
        return prefix.length() == 1;
        }

    private EnumMap<ConfigScope, List<String>> convertStringListToConfigScopeEnumMap(List<String> additionalDirsUnparsed)
        {
        final Pattern regex = Pattern.compile("(\\w+):(.+)", Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
        // init empty result map
        EnumMap<ConfigScope, List<String>> additionalDirs = new EnumMap<>(ConfigScope.class);
        for (ConfigScope scope : ConfigScope.values())
            { additionalDirs.put(scope, new ArrayList<>()); }
        // parse input strings
        if (additionalDirsUnparsed == null)
            {
            logger.warn("TESTMODE_DIRECTORIES set but empty");
            return additionalDirs;
            }
        for (String entry : additionalDirsUnparsed)
            {
            Matcher m = regex.matcher(entry);
            if (m.matches() && !isDriveLetter(m.group(1)))
                {
                try
                    {
                    String scopename = m.group(1);
                    ConfigScope scope = ConfigScope.valueOf(scopename.toUpperCase(Locale.ROOT));
                    String pathname = m.group(2);
                    additionalDirs.get(scope).add(pathname);
                    }
                catch (IllegalArgumentException e)
                    {
                    // a misspelt scope must not silently turn into a path in another scope
                    logger.warn("TESTMODE_DIRECTORIES entry \""+LogSafe.text(entry)+"\" skipped: unknown scope \""+LogSafe.text(m.group(1))
                            +"\". Valid: "+Arrays.toString(ConfigScope.values())+".");
                    }
                }
            else
                {
                // if it doesn't match the regex at all, we treat it as a path without scope
                additionalDirs.get(ConfigScope.RUNTIME).add(entry);
                }
            }
        return additionalDirs;
        }


    @Override
    public boolean isPreferredTestLocation(ConfigStorageLocation location)
        {
        if (location == null || location.getStorage() != this)
            return false;
        Object handle = location.getHandle();
        if (handle instanceof Path)
            {
            return additionalTestDirsList.contains((Path) handle);
            }
        return false;
        }

    private boolean isAdditionalTestDir(Path path)
        {
        return additionalTestDirsList.contains(path);
        }

    /**
     * Safely adds a directory to the search list.
     * This implements the internal logic where the Storage itself is responsible
     * for validating its locations and creating the ConfigStorageLocation instances.
     * <p>
     * <b>Design intent:</b> directories are registered even if they do not exist at
     * initialisation time. Config directories are often created lazily (e.g. a user
     * config dir that appears after first-run setup), and the search list is consulted
     * at read time, not at registration time.  Do not change this behaviour: missing
     * directories must remain registered so they are picked up once they materialise.
     * The same holds for a directory we may not enter (since 0.9.1): it stays registered, so it is
     * picked up once its permissions allow it, and it is reported (warning, and a
     * {@link ConfigEvent.Kind#SKIPPED_PERMISSION_DENIED} event), since the configuration seen
     * without it may be incomplete. The same report is made for a missing directory hidden by a
     * parent we may not enter. An existing path that is not a directory is not added.
     * <p>
     * A path containing control, line-separator or bidi-control characters is rejected: it is
     * never a legitimate configuration directory, and could forge log output (CWE-117).
     * All search locations of this storage pass through here.
     *
     * @param searchList the list to add to
     * @param path       the filesystem path
     * @param scope      the scope this path represents
     * @param atEnd      true to append at the end of the scope, false to prepend
     * @return true if the directory was added (also if missing or not readable); false if it was rejected
     */
    public boolean addDirectoryToSearchListIfAccessible(SearchLocationList searchList, final Path path, final ConfigScope scope, boolean atEnd)
        {
        return addDirectoryToSearchList(searchList, path, scope, atEnd, false, null);
        }

    /**
     * a directory the platform announced, at the end of its scope (highest), carrying why it was registered
     * ({@link ConfigStorageLocation#getOrigin()}), e.g. systemd's {@code ConfigurationDirectory=} (since 0.9.2).
     *
     * @param searchList the search list to add to
     * @param path       the directory, absolute and resolved
     * @param scope      the scope for the new location
     * @param origin     why it is registered, for diagnostics
     * @param recheck    run before each read: null if the directory may still be trusted, else the reason; null for
     *                   none
     */
    void addAnnouncedDirectoryToSearchList(SearchLocationList searchList, Path path, ConfigScope scope, String origin,
                                           java.util.function.Supplier<String> recheck)
        {
        if (addDirectoryToSearchList(searchList, path, scope, true, false, origin) && (recheck != null))
            { announcedChecks.put(path, recheck); }
        }

    private boolean addDirectoryToSearchList(SearchLocationList searchList, final Path path, final ConfigScope scope, boolean atEnd, boolean readOnly, String origin)
        {
        if (LogSafe.containsUnsafeCharacters(String.valueOf(path)))
            {
            if (logger != null)
                { logger.warn("search location rejected, control characters in its path: \""+LogSafe.text(path)+"\""); }
            return false;
            }
        try
            {
            File tmp = path.toFile();
            // Create the location with a direct reference to 'this' instance
            ConfigStorageLocation location = readOnly
                    ? ConfigStorageLocations.readOnly(scope, this, null, path)
                    : ConfigStorageLocations.of(scope, this, null, path);
            if (origin != null)
                { location = ConfigStorageLocations.withOrigin(location, origin); }
            // We add the location even if it doesn't exist (it might turn up later), and even if we may not
            // enter it (its permissions may change; the file watcher picks it up then). We perform basic sanity
            // checks if it DOES exist, and report what we cannot read: the caller would otherwise see a plausible,
            // but incomplete configuration.
            if (tmp.exists())
                {
                if (!tmp.isDirectory())
                    {
                    logger.info("config path "+LogSafe.text(path)+" is not a directory");
                    return false;
                    }
                // entering is what reading files by name needs; a directory we may enter but not list (0711) works
                if (!java.nio.file.Files.isExecutable(path))
                    { reportUnreadableSearchPath(location, path); }
                }
            else if (isAccessDenied(path))
                {
                reportUnreadableSearchPath(location, path); // hidden by a parent directory we may not enter
                }

            if (atEnd)
                { searchList.insertAtScopeEnd(location, scope); }
            else
                { searchList.insertAtScopeStart(location, scope); }

            // a path that does not exist yet is a write target only with CREATE_MISSING_PATHS:
            // 'attemptToCreateConfigOrReturnNull' checks that. A read-only location is never one (since 0.9.1).
            return true;
            }
        catch (UnsupportedOperationException|InvalidPathException ex)
            {
            logger.warn("Exception during directory access check for "+LogSafe.text(path), ex);
            return false;
            }
        }

    /** the formats whose extensions name configuration files when listing: the read formats, else all file formats */
    private List<ConfigFileFormatInterface> listingFormats()
        {
        return ((readFormatList == null) || readFormatList.isEmpty()) ? fileFormats : readFormatList;
        }

    /**
     * @param format   a file format
     * @param fileName a file name
     * @return the first of the format's extensions the name ends with, with its dot; null if none
     */
    private static String matchingExtension(ConfigFileFormatInterface format, String fileName)
        {
        for (String ext : format.getFilenameExtensions())
            {
            String dotExt = ext.startsWith(".") ? ext : "."+ext;
            if (fileName.endsWith(dotExt))
                { return dotExt; }
            }
        return null;
        }

    /**
     * whether a file of this name in a search location is a configuration file to this storage: its name ends with
     * an extension of an available format, as {@link #listAvailableConfigurations(ConfigStorageLocation)} counts it.
     * Valid after {@link #init(ConfigFactoryContext)}.
     *
     * @param fileName the file name, without directories
     * @return true if a format claims the name
     */
    protected boolean isConfigurationFileName(String fileName)
        {
        List<ConfigFileFormatInterface> formats = listingFormats();
        if (formats == null)
            { return false; }
        for (ConfigFileFormatInterface format : formats)
            {
            if (matchingExtension(format, fileName) != null)
                { return true; }
            }
        return false;
        }

    public static boolean isGhostFile(String fileName)
        {
        if (fileName.endsWith("~") || fileName.endsWith(".bak") || fileName.endsWith(".swp") || fileName.endsWith(".tmp") || "Thumbs.db".equalsIgnoreCase(fileName))
            {
            return true;
            }
        return false;
        }

    /**
     * Safely adds a path to the search list if the base path is not null.
     *
     * @param searchList the search list to add to
     * @param basePath   the base path (usually from an environment variable)
     * @param scope      the scope for the new location
     * @param more       additional path components
     */
    void addPathToSearchList(SearchLocationList searchList, String basePath, ConfigScope scope, String... more)
        {
        addPathToSearchList(searchList, basePath, scope, false, more);
        }

    /**
     * like {@link #addPathToSearchList(SearchLocationList, String, ConfigScope, String...)}, for a directory that is
     * read, but never written to: its location is read-only ({@link ConfigStorageLocations#readOnly}), so no
     * configuration file is created there. For directories an operating system reserves to its own interfaces, such
     * as the Preferences directories on macOS (since 0.9.1).
     *
     * @param searchList the search list to add to
     * @param basePath   the base path
     * @param scope      the scope for the new location
     * @param more       additional path components
     */
    void addReadOnlyPathToSearchList(SearchLocationList searchList, String basePath, ConfigScope scope, String... more)
        {
        addPathToSearchList(searchList, basePath, scope, true, more);
        }

    /**
     * like {@link #addPathToSearchList(SearchLocationList, String, ConfigScope, String...)}, for the directory the
     * platform's conventions name for new configuration files of the scope: when a write needs a new file, mConfig
     * tries it first ({@link #isPreferredCreationLocation}; since 0.9.1).
     *
     * @param searchList the search list to add to
     * @param basePath   the base path
     * @param scope      the scope for the new location
     * @param more       additional path components
     */
    void addPreferredPathToSearchList(SearchLocationList searchList, String basePath, ConfigScope scope, String... more)
        {
        Path path = addPathToSearchList(searchList, basePath, scope, false, more);
        if (path != null)
            { preferredCreationDirs.add(path); }
        }

    /**
     * {@link #addPreferredPathToSearchList} for a base path from the platform, such as {@code %AppData%}: skipped if
     * it is not absolute, as {@link #addAbsolutePathToSearchList}.
     */
    void addPreferredAbsolutePathToSearchList(SearchLocationList searchList, String rawPath, ConfigScope scope, String... segments)
        {
        if (rawPath == null || rawPath.isEmpty())
            { return; }
        try
            {
            Path p = Paths.get(rawPath).normalize();
            if (p.isAbsolute())
                { addPreferredPathToSearchList(searchList, p.toString(), scope, segments); }
            }
        catch (InvalidPathException ignored) {}
        }

    @Override
    public boolean isPreferredCreationLocation(ConfigStorageLocation location)
        {
        if (location == null || location.getStorage() != this)
            return false;
        Object handle = location.getHandle();
        return (handle instanceof Path) && preferredCreationDirs.contains((Path) handle);
        }

    /**
     * Linux HOST scope: create new files in /etc/&lt;app&gt; instead of /etc/opt/&lt;company&gt;/&lt;app&gt;
     * ({@link FilesystemFeatures#HOST_CREATE_LOCATION})
     */
    boolean hostCreatesInEtc()
        {
        String value = (ctx == null) ? null : ctx.getSettings().getString(FilesystemFeatures.HOST_CREATE_LOCATION);
        if (value == null || "OPT".equalsIgnoreCase(value.trim()))
            { return false; }
        if ("ETC".equalsIgnoreCase(value.trim()))
            { return true; }
        if (logger != null)
            { logger.warn(FilesystemFeatures.HOST_CREATE_LOCATION.name()+" \""+LogSafe.text(value)+"\" unknown (OPT or ETC); using OPT"); }
        return false;
        }

    /** @return the directory added, or null if none was (invalid path) */
    private Path addPathToSearchList(SearchLocationList searchList, String basePath, ConfigScope scope, boolean readOnly, String... more)
        {
        // guard clauses / parameter validation: skip null/blank segments
        List<String> segments = new ArrayList<>();
        if (basePath != null)
            {
            String baseTrimmed = basePath.trim();
            if (!baseTrimmed.isEmpty())
                segments.add(baseTrimmed);
            }
        for (String m : more)
            {
            if (m != null)
                {
                String mTrimmed = m.trim();
                if (!mTrimmed.isEmpty())
                    segments.add(mTrimmed);
                }
            }
        if (segments.isEmpty())
            { return null; }
        // application of parameters
        try
            {
            Path path = Paths.get(segments.get(0));
            for (int i = 1; i < segments.size(); i++)
                {
                // path traversal security check
                String segment = segments.get(i);
                if (segment.contains(".."))
                    {
                    throw new InvalidPathException(segment, "Path traversal detected in segment");
                    }
                // regular resolution
                try
                    {
                    path = path.resolve(segment);
                    }
                catch (InvalidPathException e)
                    {
                    // On some systems (like Linux), resolving a path with backslashes in it
                    // might be considered invalid if the OS doesn't support it as a separator.
                    // If resolve fails and it looks like a Windows-style path, split on backslash.
                    if (segment.contains("\\"))
                        {
                        for (String subSegment : segment.split("\\\\"))
                            {
                            if (!subSegment.isEmpty())
                                path = path.resolve(subSegment);
                            }
                        }
                    else
                        {
                        throw e;
                        }
                    }
                }
            addDirectoryToSearchList(searchList, path, scope, true, readOnly, null);
            return path;
            }
        catch (InvalidPathException|NullPointerException e)
            {
            if (logger != null)
                {
                logger.warn("could not add default search location for scope " + scope + " due to invalid path: " + LogSafe.text(basePath), e);
                }
            return null;
            }
        }

    /**
     * Validates {@code rawPath} and, if it resolves to an absolute path, delegates to
     * {@link #addPathToSearchList}.  Silently skips invalid or relative paths.
     * <p>
     * Use this for OS-managed environment variables and system properties that are
     * always set correctly by the platform (e.g. {@code AppData}, {@code user.dir}).
     * For user-configurable overrides (e.g. {@code XDG_CONFIG_HOME}) prefer explicit
     * validation with a logged warning so the user can see that their setting was ignored.
     *
     * @param searchList the list to add to
     * @param rawPath    the raw path string incoming from an env var or system property
     * @param scope      the scope this path is to be in
     * @param segments   additional sub-path segments
     */
    void addAbsolutePathToSearchList(SearchLocationList searchList, String rawPath, ConfigScope scope, String... segments)
        {
        if (rawPath == null || rawPath.isEmpty())
            { return; }
        try
            {
            Path p = Paths.get(rawPath).normalize();
            if (p.isAbsolute())
                { addPathToSearchList(searchList, p.toString(), scope, segments); }
            }
        catch (InvalidPathException ignored) {}
        }

    void logInfo(String message)
        {
        if (logger != null)
            { logger.info(message); }
        }

    void logWarn(String message)
        {
        if (logger != null)
            { logger.warn(message); }
        }

    /** Linux: read systemd's {@code $CONFIGURATION_DIRECTORY} ({@link FilesystemFeatures#SYSTEMD_CONFIGURATION_DIRECTORY}) */
    boolean readsSystemdConfigurationDirectory()
        {
        Boolean value = (ctx == null) ? null : ctx.getSettings().getBoolean(FilesystemFeatures.SYSTEMD_CONFIGURATION_DIRECTORY);
        return !Boolean.FALSE.equals(value);
        }

}
//___EOF___
