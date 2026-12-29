package org.metabit.platform.support.config.source.hardcoded;
import org.metabit.platform.support.config.ConfigDiscoveryInfo;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigParseException;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.spi.ParseProblemReporter;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.interfaces.*;
import org.metabit.platform.support.config.schema.ConfigSchema;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * the bundled configuration of a program: files on its class path (in its JARs, or class folders in test mode),
 * read-only, PRODUCT scope.
 * <p>
 * Three class path levels, each a location of its own, most specific first:
 * <ol>
 * <li>{@code .config/<company>/<application>/[<subPath>/]<config>.<ext>}</li>
 * <li>{@code .config/<application>/[<subPath>/]<config>.<ext>}</li>
 * <li>{@code .config/<config>.<ext>}</li>
 * </ol>
 * Each level reads its own path only, so a key missing from a more specific file comes from a less specific one,
 * as with the directories of the filesystem storage. At each path the class loader supplies the first file on the
 * class path. The layer's location names the resource ({@code config:[PRODUCT]:JAR:/.config/acme/app/net.properties}).
 * Until 0.9.1 the storage had a fourth location, and every location read the first file found over all levels: the
 * most specific file came in four times, less specific ones never (MLIB-211).
 */
public class JARConfigSource implements ConfigStorageInstance
{
    public static final String                 CONFIG_RESOURCE_PATH_PREFIX = ".config/";
    /** the storage ID. */
    public static final String                 STORAGE_ID = "JAR";
    private             ConfigLoggingInterface logger;
    private             ConfigFactoryContext   ctx;
    private ArrayList<ConfigFormatInterface>   fileFormats;
    private             ClassLoader            classLoader;
    private             String[]               searchPaths;
    private             List<ConfigStorageLocation> defaultLocations = new ArrayList<>();
    /** JAR_SHARED_LEVEL_APPLICATION_ONLY: the shared level reads the application's own class path entry only */
    private             boolean                sharedLevelApplicationOnly;
    /** the application's own class path entry as URL prefix; determined on first use, null if none */
    private volatile    String                 applicationPrefix;
    private volatile    boolean                applicationPrefixKnown;
    /** shared-level resources already reported, so each WARNING comes once per factory */
    private final       java.util.Set<String>  reported = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @Override
    public String getProviderID() { return STORAGE_ID; }

    @Override
    public String getInstanceID() { return STORAGE_ID; }

    /**
     * may the storage run here: inside a JAR (or an application server's archive), or in test mode. The provider's
     * test() (JarModule).
     *
     * @param settings settings to use
     * @param logger   logger to use
     * @return true if the storage is usable, false if it should not be used.
     */
    public static boolean runsHere(FactorySettings settings, ConfigLoggingInterface logger)
        {
        URL myself = JARConfigSource.class.getResource("JARConfigSource.class");
        if (myself == null)
            {
            logger.warn("Java module access issues: JARConfigSource class cannot access itself");
            return false;
            }
        String protocol = myself.getProtocol();
        if (protocol == null)
            return false;
        if ("jar".equalsIgnoreCase(protocol)) // URL starting with "jar:"
            {
            return true;
            }
        // specialized protocols for some application servers and frameworks
        if ("vfs".equalsIgnoreCase(protocol) || "bundle".equalsIgnoreCase(protocol))
            {
            return true;
            }
        // only in test mode, we allow this
        if (Boolean.TRUE.equals(settings.getBoolean(ConfigFeature.TEST_MODE)))
            {
            return true;
            }

        // reason: if it weren't, one could override software defaults by simply placing a config file in the right place.
        logger.info("JAR config source refuses running outside of a JAR (protocol: " + LogSafe.text(protocol) + ").");
        return false;
        }

    /**
     * initialize the config source: formats, resource search paths, and its default locations.
     *
     * @param ctx the factory's context
     * @return true
     */
    @Override
    public boolean init(ConfigFactoryContext ctx)
        {
        this.logger = ctx.getLogger();
        this.ctx = ctx;
        this.classLoader = ctx.getClassLoader();
        this.fileFormats = new ArrayList<>();
        // attach fileformats
        ctx.getConfigFormats().values().forEach(format->
            {
            // check whether it is a file format. if not, skip. if it is, store in class member
            if (format instanceof ConfigFileFormatInterface)
                {
                ConfigFileFormatInterface fileformat = (ConfigFileFormatInterface) format;
                logger.debug("file format found: "+fileformat.getFormatID());
                this.fileFormats.add(fileformat);
                }
            });


        // the same levels the schema provider uses, so a schema is found where its configuration file is (MLIB-184)
        this.searchPaths = org.metabit.platform.support.config.source.hardcoded.provider.ClasspathConfigSchemaProvider.searchPaths(ctx.getSettings());

        for (int i = 0; i < searchPaths.length; i++)
            {
            logger.debug("JAR search path " + (i + 1) + ": " + LogSafe.text(searchPaths[i]));
            }
        this.sharedLevelApplicationOnly = Boolean.TRUE.equals(ctx.getSettings().getBoolean(JarFeatures.SHARED_LEVEL_APPLICATION_ONLY));


        // one location per class path level; its handle is the level's resource directory. Within a scope a later
        // search-list entry ranks higher (ConfigSearchList), so the least specific level comes first.
        List<ConfigStorageLocation> locations = new ArrayList<>();
        for (int i = searchPaths.length-1; i >= 0; i--)
            { locations.add(ConfigStorageLocations.of(ConfigScope.PRODUCT, this, null, searchPaths[i])); }
        this.defaultLocations = locations;
        return true;
        }

    /** {@inheritDoc} One location per class path level, least specific first (the last ranks highest); all PRODUCT scope. */
    @Override
    public List<ConfigStorageLocation> getDefaultLocations()
        {
        return defaultLocations;
        }

    @Override
    public boolean isGenerallyWriteable()
        {
        return false;
        }

    @Override
    public ConfigLayerInterface createConfigurationLayer(String configName, ConfigStorageLocation location, ConfigSchema configScheme, LayeredConfigurationInterface layeredConfiguration)
        { throw new ConfigException(ConfigException.ConfigExceptionReason.CODE_LOGIC_ERROR); }



    private void scanResources(String resourcePath, ResourceProcessor processor)
        {
        if (!resourcePath.endsWith("/"))
            {
            resourcePath += "/";
            }
        // the shared level, with JAR_SHARED_LEVEL_APPLICATION_ONLY: the application's own class path entry only
        boolean ownOnly = sharedLevelApplicationOnly && CONFIG_RESOURCE_PATH_PREFIX.equals(resourcePath);
        String own = ownOnly ? applicationPrefix() : null;

        try
            {
            Enumeration<URL> resources = classLoader.getResources(resourcePath);
            while (resources.hasMoreElements())
                {
                URL url = resources.nextElement();
                if (ownOnly && !org.metabit.platform.support.config.source.hardcoded.provider.ApplicationEntry.belongsTo(url, own))
                    { continue; }
                String protocol = url.getProtocol();
                if ("jar".equalsIgnoreCase(protocol))
                    {
                    scanJarResources(url, resourcePath, processor);
                    }
                else if ("file".equalsIgnoreCase(protocol))
                    {
                    scanDirectoryResources(new File(url.toURI()), resourcePath, processor);
                    }
                }
            }
        catch (Exception e)
            {
            logger.warn("Failed to scan resources at " + LogSafe.text(resourcePath) + ": " + LogSafe.text(e.getMessage()));
            }
        }

    private void scanJarResources(URL jarUrl, String resourcePath, ResourceProcessor processor) throws IOException
        {
        try (JarFile jarFile = org.metabit.platform.support.config.source.hardcoded.provider.JarResources.open(jarUrl))
            {
            Enumeration<JarEntry> entries = jarFile.entries();
            while (entries.hasMoreElements())
                {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (name.startsWith(resourcePath) && !entry.isDirectory())
                    {
                    // Check if it's an immediate child of the resourcePath (non-recursive)
                    String subName = name.substring(resourcePath.length());
                    if (subName.indexOf('/') == -1)
                        {
                        processor.process(name, () -> jarFile.getInputStream(entry));
                        }
                    }
                }
            }
        }

    private void scanDirectoryResources(File dir, String resourcePath, ResourceProcessor processor) throws IOException
        {
        File[] files = dir.listFiles();
        if (files == null)
            {
            return;
            }
        for (File file : files)
            {
            if (!file.isDirectory())
                {
                String name = resourcePath + file.getName();
                processor.process(name, () -> java.nio.file.Files.newInputStream(file.toPath()));
                }
            }
        }

    @FunctionalInterface
    private interface ResourceProcessor
        {
        void process(String name, InputStreamSupplier inputStreamSupplier) throws IOException;
        }

    @FunctionalInterface
    private interface InputStreamSupplier
        {
        InputStream get() throws IOException;
        }

    @Override
    public java.util.Set<ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location)
        {
        java.util.Set<ConfigDiscoveryInfo> foundConfigs = new java.util.HashSet<>();
        String level = levelOf(location);
        if (level != null)
            {
            final String currentScanPath = level;
            scanResources(currentScanPath, (name, inputStreamSupplier) ->
                {
                String fileName = name.substring(name.lastIndexOf('/') + 1);
                if (isGhostFile(fileName))
                    {
                    return;
                    }
                for (ConfigFormatInterface format : fileFormats)
                    {
                    if (format instanceof ConfigFileFormatInterface)
                        {
                        ConfigFileFormatInterface fileFormat = (ConfigFileFormatInterface) format;
                        for (String ext : fileFormat.getFilenameExtensions())
                            {
                            String dotExt = ext.startsWith(".") ? ext : "." + ext;
                            if (fileName.endsWith(dotExt))
                                {
                                String relativePath = name.substring(currentScanPath.length());
                                String configPath;
                                if (relativePath.contains("/"))
                                    {
                                    configPath = relativePath.substring(0, relativePath.lastIndexOf('/') + 1);
                                    }
                                else
                                    {
                                    configPath = "";
                                    }
                                String configName = configPath + fileName.substring(0, fileName.length() - dotExt.length());
                                URI currentPathURI = URI.create(currentScanPath);
                                ConfigStorageLocation specificLocation = ConfigStorageLocations.of(location.getScope(), this, null, currentPathURI);
                                URI uri = getURIforConfigLocation(specificLocation, configName, null);
                                foundConfigs.add(new ConfigDiscoveryInfo(configName, location.getScope(), uri, fileFormat.getFormatID(), false));
                                break;
                                }
                            }
                        }
                    }
                });
            }
        return foundConfigs;
        }

    @Override
    public boolean hasChangedSincePreviousCheck(Object storageInstanceHandle)
        {
        return false; // JAR files don't change while the program is running.
        }

    @Override
    public void triggerChangeCheck(Object storageInstanceHandle)
        {
        // JAR content doesn't change during runtime
        }

    @Override
    public URI getURIforConfigLocation(ConfigStorageLocation configLocation, String key, String optionalFragment)
        {
        if (configLocation.getStorage() != this)
            throw new ConfigException(ConfigException.ConfigExceptionReason.CODE_LOGIC_ERROR);
        
        String keyString = (key == null) ? "" : URLEncoder.encode(key, StandardCharsets.UTF_8);
        
        Object handle = configLocation.getHandle();
        
        String locationString = URLEncoder.encode(configLocation.toLocationString(), StandardCharsets.UTF_8);
        String uristring = String.format("mconfig:staticdefaults/JAR/%s/%s", locationString, keyString);
        if (optionalFragment != null)
            uristring += "#"+org.metabit.platform.support.config.spi.UriFragments.encode(optionalFragment);
        return URI.create(uristring);
        }

    @Override
    public void close()
        {
        }

    /**
     * @param sanitizedConfigName the name of the configuration; may be used as filename
     * @param location            location to look in
     * @param blobConfig          the blob config we're working on
     */
    @Override
    public void updateBlobConfigurations(String sanitizedConfigName, ConfigStorageLocation location, BlobSink blobConfig)
        {
        String path = levelOf(location);
        if (path == null)
            { return; }
        List<String> extensions = blobConfig.getFilenameExtensions();
        for (final String extension : extensions)
            {
            final String combinedConfigName = sanitizedConfigName+extension;
            // this location's own level only (MLIB-211)
            URL url = resourceAt(location, path, path + combinedConfigName, null);
            if (url == null)
                {
                logger.debug("config \"" + LogSafe.text(combinedConfigName) + "\" not found within JAR at " + LogSafe.text(path));
                continue;
                }
            try
                {
                URLConnection conn = url.openConnection();
                if (conn instanceof JarURLConnection)
                    {
                    logger.trace("attempting to read config from JAR: " + LogSafe.text(url.toURI()));
                    }
                else
                    {
                    logger.trace("config BLOB found via protocol " + LogSafe.text(url.getProtocol()) + ": " + LogSafe.text(url.toURI()));
                    }
                // we allow reading from any URL protocol that classloader found
                blobConfig.addURLstream(url, location);
                }
            catch (IOException | URISyntaxException ex)
                {
                logger.error("unexpected issue while reading from inside JAR", ex);
                throw new ConfigException(ex);
                }
            }
        return;
        }
    /**
     * @param sanitizedConfigName the config name, sanitized.
     * @param location            the location we're looking at
     * @param cfgCollector        configuration object to store the results in
     */
    @Override
    public void updateConfigurationLayers(final String sanitizedConfigName, final ConfigStorageLocation location, LayeredConfigurationInterface cfgCollector)
        {
        // this location's own level only; the other levels are locations of their own (MLIB-211)
        String level = levelOf(location);
        if (level == null)
            { return; }
        for (ConfigFormatInterface format : fileFormats)
            {
            ConfigFileFormatInterface fileFormat = (ConfigFileFormatInterface) format;
            List<String> extensions = fileFormat.getFilenameExtensions();
            for (final String extension : extensions)
                {
                ConfigLayerInterface cfg = getConfigLayerInterfaceInner(level, location, fileFormat, level+sanitizedConfigName+extension, cfgCollector);
                if (cfg != null)
                    cfgCollector.add(cfg, location);
                }
            }
        return;
        }

    /**
     * @param location a location of this storage
     * @return its class path level ({@code .config/…/}); null for any other location
     */
    private static String levelOf(ConfigStorageLocation location)
        {
        Object handle = location.getHandle();
        return (handle instanceof String) ? (String) handle : null;
        }

    /**
     * the resource a level supplies for a path: the class loader's first hit; at the shared level {@code .config/}
     * with {@link JarFeatures#SHARED_LEVEL_APPLICATION_ONLY} the application's own one only. Files at the shared level
     * from other class path entries are reported (once per factory): ignored with the setting (WARNING and
     * {@code IGNORED} event), read without it (WARNING).
     *
     * @param location  the level's location, for events
     * @param level     the level ({@code .config/…/})
     * @param pathname  the resource path
     * @param collector the configuration being read, for its events; may be null
     * @return the resource, or null
     */
    private URL resourceAt(ConfigStorageLocation location, String level, String pathname, LayeredConfigurationInterface collector)
        {
        if (!CONFIG_RESOURCE_PATH_PREFIX.equals(level))
            { return classLoader.getResource(pathname); }
        java.util.List<URL> hits;
        try
            { hits = java.util.Collections.list(classLoader.getResources(pathname)); }
        catch (IOException e)
            {
            logger.warn("could not list class path resources "+LogSafe.text(pathname)+": "+LogSafe.text(e.getMessage()));
            return null;
            }
        if (hits.isEmpty())
            { return null; }
        String own = applicationPrefix();
        String setting = JarFeatures.SHARED_LEVEL_APPLICATION_ONLY.name();
        if (!sharedLevelApplicationOnly)
            {
            URL used = hits.get(0);
            if ((own != null) && !org.metabit.platform.support.config.source.hardcoded.provider.ApplicationEntry.belongsTo(used, own) && reported.add(used.toString()))
                {
                logger.warn("bundled configuration "+LogSafe.text(pathname)+" is read from "+LogSafe.text(used)
                        +", which is not the application's own class path entry. With "+setting+"=true (the default from 0.9.10)"
                        +" such files are ignored; a library keeps its configuration at .config/<company>/<app>/.");
                }
            return used;
            }
        if (own == null)
            {
            if (reported.add(""))
                {
                reportIgnored("JAR_SHARED_LEVEL_NO_APPLICATION_ENTRY",
                        setting+" is set, but the application's own class path entry cannot be identified (servlet container, plugin host"
                        +" or a launcher mConfig does not recognise), so the shared level .config/ supplies no bundled configuration"
                        +" (first found: "+LogSafe.text(pathname)+")", location, collector, hits.get(0));
                }
            return null;
            }
        URL ownHit = null;
        for (URL hit : hits)
            {
            if (org.metabit.platform.support.config.source.hardcoded.provider.ApplicationEntry.belongsTo(hit, own))
                {
                if (ownHit == null)
                    { ownHit = hit; }
                }
            else if (reported.add(hit.toString()))
                {
                reportIgnored("JAR_SHARED_LEVEL_DEPENDENCY_IGNORED",
                        "bundled configuration "+LogSafe.text(pathname)+" in "+LogSafe.text(hit)
                        +" is ignored: with "+setting+" the shared level .config/ is read from the application's own class path entry only",
                        location, collector, hit);
                }
            }
        return ownHit;
        }

    /**
     * a WARNING in the log and an {@code IGNORED} event, on the factory and, if given, the configuration being read.
     *
     * @param detailCode what was ignored and why
     * @param message    the message; outside text already escaped
     * @param location   the level's location
     * @param collector  the configuration being read; may be null
     * @param resource   the resource ignored, for the event's attribute {@code resource}
     */
    private void reportIgnored(String detailCode, String message, ConfigStorageLocation location, LayeredConfigurationInterface collector, URL resource)
        {
        String hint = "A library keeps its bundled configuration at .config/<company>/<app>/; the application's own goes there too, or into its own JAR.";
        logger.warn(message+". "+hint);
        if (ctx == null)
            { return; }
        org.metabit.platform.support.config.ConfigEvent event = org.metabit.platform.support.config.spi.ConfigEventBuilder.create()
                .severity(org.metabit.platform.support.config.ConfigEvent.Severity.WARNING)
                .domain(org.metabit.platform.support.config.ConfigEvent.Domain.DISCOVERY)
                .kind(org.metabit.platform.support.config.ConfigEvent.Kind.IGNORED)
                .detailCode(detailCode)
                .message(message)
                .configName((collector == null) ? null : collector.getConfigName())
                .location(location)
                .scope(location.getScope())
                .attributes(java.util.Collections.singletonMap("resource", String.valueOf(resource)))
                .remediation(org.metabit.platform.support.config.ConfigEvent.Remediation.ADJUST_SCOPE)
                .remediationMessage(hint)
                .build();
        if (collector != null)
            { org.metabit.platform.support.config.spi.EventRecorder.record(event, collector, ctx); }
        else
            { org.metabit.platform.support.config.spi.EventRecorder.record(event, ctx); }
        }

    /** the application's own class path entry, determined once; null if none */
    private String applicationPrefix()
        {
        if (!applicationPrefixKnown)
            {
            applicationPrefix = org.metabit.platform.support.config.source.hardcoded.provider.ApplicationEntry.detect(classLoader);
            applicationPrefixKnown = true;
            logger.debug("application's own class path entry: "+((applicationPrefix == null) ? "not identified" : LogSafe.text(applicationPrefix)));
            }
        return applicationPrefix;
        }

    private ConfigLayerInterface getConfigLayerInterfaceInner(String level, ConfigStorageLocation location, ConfigFileFormatInterface fileFormat, String pathname, LayeredConfigurationInterface cfgCollector)
        {
        URL url = resourceAt(location, level, pathname, cfgCollector);
        // ClassLoader.getResource searches in
        if (logger.isDebugEnabled())
            logger.debug(String.format("trying to read config from JAR resources: /%s at %s", LogSafe.text(pathname), LogSafe.text(location.toLocationString())));
        if (url == null)
            {
            logger.debug("config \""+LogSafe.text(pathname)+"\" not found within JAR");
            return null;
            }
        try
            {
            URLConnection conn = url.openConnection();
            if (conn instanceof JarURLConnection)
                {
                logger.trace("attempting to read config from JAR: "+LogSafe.text(url.toURI()));
                }
            else
                {
                logger.trace("config found via protocol "+LogSafe.text(url.getProtocol())+": "+LogSafe.text(url.toURI()));
                }
            // writeable is false for streams. We don't plan to write JARs from within.
            try (InputStream in = conn.getInputStream())
                {
                // the layer's own location names the resource; read-only, a resource is never written back
                return fileFormat.readStream(in, location.child(fileFormat, pathname));
                }
            }
        catch (ConfigParseException ex)
            {
            // bundled resources are no secret store; the schema decides whether the parser's text may be shown
            ParseProblemReporter.report(ex, location, cfgCollector, false);
            return null;
            }
        catch (IOException|URISyntaxException ex)
            {
            logger.error("unexpected issue while reading from inside JAR", ex);
            throw new ConfigException(ex);
            }
        }

    @Override
    public String toString()
        {
        return "JARConfigSource";
        }
    private boolean isGhostFile(String fileName)
        {
        if (fileName.endsWith("~") || fileName.endsWith(".bak") || fileName.endsWith(".swp") || fileName.endsWith(".tmp") || "Thumbs.db".equalsIgnoreCase(fileName))
            {
            return true;
            }
        return false;
        }

}
//___EOF___
