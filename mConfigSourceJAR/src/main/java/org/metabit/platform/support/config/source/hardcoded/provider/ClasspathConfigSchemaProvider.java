package org.metabit.platform.support.config.source.hardcoded.provider;

import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.schema.provider.ConfigSchemaProvider;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

/**
 * Finds the application's schemas on the class path: {@code <config>.mconfig-schema.json} at the levels the JAR storage
 * reads configuration files from, in the same order (MLIB-184): {@code .config/<company>/<application>/[sub/]},
 * {@code .config/<application>/[sub/]}, then {@code .config/} itself. The most specific level wins; schemas below other
 * companies' or applications' directories do not apply.
 * <p>
 * {@link #discoverSchemas} lists what it can find (it needs directory entries in JARs); {@link #findSchema} looks up
 * one configuration's schema by its exact name, which also works in a JAR without directory entries.
 * <p>
 * With {@code JAR_SHARED_LEVEL_APPLICATION_ONLY}, schemas at {@code .config/} itself come from the application's own
 * class path entry only, as the configuration files there do.
 */
public class ClasspathConfigSchemaProvider implements ConfigSchemaProvider
{
    public static final String CONFIG_RESOURCE_PATH_PREFIX = ".config/";
    public static final String SCHEMA_FILE_SUFFIX = ".mconfig-schema.json";
    private static final int   STREAM_READING_BUFFER_SIZE  = 4096;

    /** the application's own class path entry, determined on first use (null: none) */
    private volatile String  applicationPrefix;
    private volatile boolean applicationPrefixKnown;

    /**
     * the filter for one level: everything, or at the shared level with JAR_SHARED_LEVEL_APPLICATION_ONLY the
     * application's own class path entry only (nothing if it cannot be identified).
     */
    private java.util.function.Predicate<URL> levelFilter(String level, ConfigFactoryContext ctx)
        {
        boolean ownOnly = CONFIG_RESOURCE_PATH_PREFIX.equals(level)
                && Boolean.TRUE.equals(ctx.getSettings().getBoolean(org.metabit.platform.support.config.source.hardcoded.JarFeatures.SHARED_LEVEL_APPLICATION_ONLY));
        if (!ownOnly)
            { return url->true; }
        if (!applicationPrefixKnown)
            {
            applicationPrefix = ApplicationEntry.detect(ctx.getClassLoader());
            applicationPrefixKnown = true;
            }
        final String own = applicationPrefix;
        return url->ApplicationEntry.belongsTo(url, own);
        }

    /**
     * the resource directories a factory reads from the class path, most specific first. Shared with the JAR storage,
     * so that a schema is found exactly where its configuration file is.
     *
     * @param settings the factory's settings (company, application, sub path)
     * @return the directories, each ending in {@code /}
     */
    public static String[] searchPaths(FactorySettings settings)
        {
        String companyName = settings.getString(ConfigFeature.COMPANY_NAME);
        String applicationName = settings.getString(ConfigFeature.APPLICATION_NAME);
        String subDir = settings.getString(ConfigFeature.SUB_PATH);
        if (subDir == null)
            subDir = "";
        String companyAppPath = ((companyName == null) || companyName.trim().isEmpty())
                ? null : CONFIG_RESOURCE_PATH_PREFIX+companyName+"/"+applicationName+"/";
        String appPath = CONFIG_RESOURCE_PATH_PREFIX+applicationName+"/";
        if (!subDir.isEmpty())
            {
            if (companyAppPath != null)
                companyAppPath += subDir+"/";
            appPath += subDir+"/";
            }
        List<String> paths = new ArrayList<>();
        if (companyAppPath != null)
            paths.add(companyAppPath);
        paths.add(appPath);
        paths.add(CONFIG_RESOURCE_PATH_PREFIX);
        return paths.toArray(new String[0]);
        }

    @Override
    public Map<String, ConfigSchema> discoverSchemas(ConfigFactoryContext ctx)
        {
        Map<String, ConfigSchema> discovered = new HashMap<>();
        ConfigLoggingInterface logger = ctx.getLogger();
        ClassLoader classLoader = ctx.getClassLoader();
        String[] levels = searchPaths(ctx.getSettings());
        // least specific level first, so that a more specific one replaces it; within a level the first found wins
        for (int i = levels.length-1; i >= 0; i--)
            {
            Map<String, ConfigSchema> level = new HashMap<>();
            scanResources(classLoader, logger, levels[i], levelFilter(levels[i], ctx), (name, is)->
                {
                if (!name.endsWith(SCHEMA_FILE_SUFFIX))
                    { return; }
                String configName = extractConfigNameFromPath(name);
                try
                    {
                    Map<String, ConfigSchema> schemas = ConfigSchema.fromJSON(readStreamToString(is), ctx);
                    if (schemas.containsKey(""))
                        { level.putIfAbsent(configName, schemas.get("")); }
                    else
                        { schemas.forEach(level::putIfAbsent); }
                    logger.debug("Discovered schema for "+LogSafe.text(configName)+" in "+LogSafe.text(name));
                    }
                catch (ConfigCheckedException|IOException e)
                    {
                    logger.error("Failed to parse discovered schema "+LogSafe.text(name), e);
                    }
                });
            discovered.putAll(level);
            }
        return discovered;
        }

    /** {@inheritDoc} The first level (most specific) with a schema file of that exact name wins. */
    @Override
    public ConfigSchema findSchema(String configName, ConfigFactoryContext ctx)
        {
        if ((configName == null) || configName.isEmpty())
            { return null; }
        ConfigLoggingInterface logger = ctx.getLogger();
        ClassLoader classLoader = ctx.getClassLoader();
        if (classLoader == null)
            { return null; }
        for (String level : searchPaths(ctx.getSettings()))
            {
            String resource = level+configName+SCHEMA_FILE_SUFFIX;
            URL url = firstAccepted(classLoader, resource, levelFilter(level, ctx), logger);
            if (url == null)
                { continue; }
            try (InputStream is = url.openStream())
                {
                Map<String, ConfigSchema> schemas = ConfigSchema.fromJSON(readStreamToString(is), ctx);
                ConfigSchema schema = schemas.containsKey("") ? schemas.get("") : schemas.get(configName);
                if (schema != null)
                    { logger.debug("Found schema for "+LogSafe.text(configName)+" in "+LogSafe.text(resource)); }
                return schema;
                }
            catch (ConfigCheckedException|IOException e)
                {
                logger.error("Failed to parse schema "+LogSafe.text(resource), e);
                return null;
                }
            }
        return null;
        }

    /** the first resource of that name the filter accepts; null if none */
    private static URL firstAccepted(ClassLoader classLoader, String resource, java.util.function.Predicate<URL> filter, ConfigLoggingInterface logger)
        {
        try
            {
            Enumeration<URL> hits = classLoader.getResources(resource);
            while (hits.hasMoreElements())
                {
                URL url = hits.nextElement();
                if (filter.test(url))
                    { return url; }
                }
            }
        catch (IOException e)
            { logger.warn("could not list class path resources "+LogSafe.text(resource)+": "+LogSafe.text(e.getMessage())); }
        return null;
        }

    private void scanResources(ClassLoader classLoader, ConfigLoggingInterface logger, String resourcePath, java.util.function.Predicate<URL> filter, ResourceProcessor processor)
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
                if (!filter.test(url))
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
            logger.warn("Failed to scan resources at "+LogSafe.text(resourcePath)+": "+LogSafe.text(e.getMessage()));
            }
        }

    private void scanJarResources(URL jarUrl, String resourcePath, ResourceProcessor processor)
            throws IOException
        {
        try (java.util.jar.JarFile jarFile = JarResources.open(jarUrl))
            {
            Enumeration<java.util.jar.JarEntry> entries = jarFile.entries();
            while (entries.hasMoreElements())
                {
                java.util.jar.JarEntry entry = entries.nextElement();
                String name = entry.getName();
                // files directly in the level's directory only; deeper directories belong to other components
                if (name.startsWith(resourcePath) && !entry.isDirectory() && (name.indexOf('/', resourcePath.length()) < 0))
                    {
                    try (InputStream is = jarFile.getInputStream(entry))
                        {
                        processor.process(name, is);
                        }
                    }
                }
            }
        }

    private void scanDirectoryResources(File dir, String resourcePath, ResourceProcessor processor)
            throws IOException
        {
        File[] files = dir.listFiles();
        if (files != null)
            {
            for (File file : files)
                {
                if (file.isFile()) // files directly in the level's directory only
                    {
                    try (InputStream is = new java.io.FileInputStream(file))
                        {
                        processor.process(resourcePath+file.getName(), is);
                        }
                    }
                }
            }
        }

    private String extractConfigNameFromPath(String name)
        {
        String fileName = name;
        int lastSlash = name.lastIndexOf('/');
        if (lastSlash != -1)
            {
            fileName = name.substring(lastSlash+1);
            }
        if (fileName.endsWith(SCHEMA_FILE_SUFFIX))
            {
            return fileName.substring(0, fileName.length()-SCHEMA_FILE_SUFFIX.length());
            }
        return null;
        }

    private String readStreamToString(InputStream is)
            throws IOException
        {
        byte[] buffer = new byte[STREAM_READING_BUFFER_SIZE];
        int bytesRead;
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        while ((bytesRead = is.read(buffer)) != -1)
            {
            baos.write(buffer, 0, bytesRead);
            }
        return baos.toString(StandardCharsets.UTF_8);
        }

    private interface ResourceProcessor
    {
        void process(String name, InputStream inputStream)
                throws IOException;
    }
}
//___EOF___
