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
 * mConfig Source for configurations "hardcoded" to the JAR file the Java program is running from.
 * This assumes the program is inside a JAR and checks specific paths in the resource/ directory of the JAR.
 * <br/>
 * Nota Bene:
 * a single JAR may combine contents of several other JARs.
 * Thus, it is desirable to check first for application-specific subdirectories
 * and fall back to general ones only if there was nothing specific.
 * 1. src/main/resources/ .config/COMPANY/APPLICATION/CONFIGNAME.EXTENSION
 * 2. src/main/resources/ .config/APPLICATION/CONFIGNAME.EXTENSION
 * only if both fail
 * 3. src/main/resources/ .config/CONFIGNAME.EXTENSION
 * which is usually good enough.
 */
public class JARConfigSource implements ConfigStorageInstance
{
    public static final String                 CONFIG_RESOURCE_PATH_PREFIX = ".config/";
    /** the storage ID. */
    public static final String                 STORAGE_ID = "JAR";
    private             ConfigLoggingInterface logger;
    private ArrayList<ConfigFormatInterface>   fileFormats;
    private             ClassLoader            classLoader;
    private             String[]               searchPaths;
    private             List<ConfigStorageLocation> defaultLocations = new ArrayList<>();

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


        //@TODO format really null?
        List<ConfigStorageLocation> locations = new ArrayList<>();
        locations.add(ConfigStorageLocations.of(ConfigScope.PRODUCT, this, null, this)); // or the JAR handle instead of null

        // Also add locations for the specific search paths so discovery can find them if it iterates locations
        for (String path : searchPaths)
            {
            String displayPath = path;
            if (displayPath.startsWith("/"))
                {
                displayPath = displayPath.substring(1);
                }
            locations.add(ConfigStorageLocations.of(ConfigScope.PRODUCT, this, null, displayPath));
            }
        this.defaultLocations = locations;
        return true;
        }

    /** {@inheritDoc} The JAR root, then one location per resource search path; all PRODUCT scope. */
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

        try
            {
            Enumeration<URL> resources = classLoader.getResources(resourcePath);
            while (resources.hasMoreElements())
                {
                URL url = resources.nextElement();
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
        String jarPath = jarUrl.getPath();
        if (jarPath.startsWith("file:"))
            {
            jarPath = jarPath.substring(5);
            }
        int bangIndex = jarPath.indexOf('!');
        if (bangIndex != -1)
            {
            jarPath = jarPath.substring(0, bangIndex);
            }
        jarPath = URLDecoder.decode(jarPath, StandardCharsets.UTF_8);

        try (JarFile jarFile = new JarFile(jarPath))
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
        Object handle = location.getHandle();
        
        List<String> pathsToScan = new ArrayList<>();
        if (handle instanceof String)
            {
            pathsToScan.add((String) handle);
            }
        else if (handle == this)
            {
            for (String path : searchPaths)
                {
                pathsToScan.add(path);
                }
            }
        
        for (String resourcePath : pathsToScan)
            {
            final String currentScanPath = resourcePath;
            scanResources(resourcePath, (name, inputStreamSupplier) ->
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
        // for reading resources from within JARs, using the thread-own class loader by default.
        ClassLoader cl = this.classLoader;
        List<String> extensions = blobConfig.getFilenameExtensions();
        for (final String extension : extensions)
            {
            final String combinedConfigName = sanitizedConfigName+extension;

            for (String path : searchPaths)
                {
                URL url = cl.getResource(path + combinedConfigName);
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
        // for reading resources from within JARs, using the thread-own class loader by default.
        ClassLoader cl = this.classLoader;


        // iterate through all locations
        for (ConfigFormatInterface format : fileFormats)
            {
            ConfigFileFormatInterface fileFormat = (ConfigFileFormatInterface) format;
            List<String> extensions = fileFormat.getFilenameExtensions();
            for (final String extension : extensions)
                {
                ConfigLayerInterface cfg = attemptToReadConfigOrReturnNull(cl, location, fileFormat, sanitizedConfigName+extension, cfgCollector);
                if (cfg != null)
                    cfgCollector.add(cfg, location);
                }
            }
        return;
        }

    private ConfigLayerInterface attemptToReadConfigOrReturnNull(ClassLoader cl, final ConfigStorageLocation location, ConfigFileFormatInterface fileFormat, final String combinedConfigName, LayeredConfigurationInterface cfgCollector)
        {
        for (String path : searchPaths)
            {
            ConfigLayerInterface cli = getConfigLayerInterfaceInner(cl, location, fileFormat, path + combinedConfigName, cfgCollector);
            if (cli != null)
                {
                return cli;
                }
            }
        return null;
        }

    private ConfigLayerInterface getConfigLayerInterfaceInner(ClassLoader cl, ConfigStorageLocation location, ConfigFileFormatInterface fileFormat, String pathname, LayeredConfigurationInterface cfgCollector)
        {
        //@TODO change to a list of patterns?
        URL url = cl.getResource(pathname);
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
                // the layer's own location; no handle, a resource is never written back
                return fileFormat.readStream(in, location.child(fileFormat, null));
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

/* code attic, for removal
private String extractConfigNameFromPath(String name)
    {
    String fileName = name;
    int lastSlash = name.lastIndexOf('/');
    if (lastSlash != -1)
        {
        fileName = name.substring(lastSlash + 1);
        }
    if (fileName.endsWith(".scheme.json"))
        {
        return fileName.substring(0, fileName.length() - ".scheme.json".length());
        }
    return null;
    }

private String readStreamToString(InputStream is) throws IOException
    {
    byte[] buffer = new byte[4096];
    int bytesRead;
    java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
    while ((bytesRead = is.read(buffer)) != -1)
        {
        baos.write(buffer, 0, bytesRead);
        }
    return baos.toString(StandardCharsets.UTF_8);
    }
*/
//___EOF___
