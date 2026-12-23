package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.schema.NullConfigSchema;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.metabit.platform.support.config.spi.ConfigEntryMetadata;
import org.metabit.platform.support.config.spi.GenericConfigEntryLeaf;

/**
 * Configuration type for accessing BLOBs.
 * <br/>
 * Special handling, different from regular Configuration instances:
 * 1. It has just a single entry, named "" (empty string). This entry can be accessed as byte[] or String.
 * String is using UTF-8 conversion.
 * 2. by default, the configuration name is used as full file name when accessing files, so it should include any extensions.
 * 3. It buffers the contents in RAM. Keep in mind where the "L" in BLOB matters.
 * <p>
 * NB: This is not a big great feature of mConfig. This is a sideline, to allow
 * for some useful functionality without breaking the overall thing. Use only
 * where necessary.
 *
 * @version $Id: $Id
 */
public class BlobConfiguration implements LayeredConfigurationInterface, org.metabit.platform.support.config.interfaces.BlobSink
{
    private static final List<ConfigScope>         fromSpecificToGeneric;
    private final        String                    name;
    private final        ConfigLoggingInterface    logger;
    private final        EnumSet<ConfigScope>      scopes;
    private final        List<BlobConfigInternal>  configs;
    private final        Map<ConfigLocation, Path> paths;
    private final        ConfigFactoryInstanceContext ctx;
    private final        ConfigEventList              events;
    private              boolean                   closed = false;

    static
        {
        // prepare scope
        fromSpecificToGeneric = Arrays.asList(ConfigScope.values());
        Collections.reverse(fromSpecificToGeneric);
        }


    /**
     * <p>Constructor for BlobConfiguration.</p>
     *
     * @param sanitizedConfigName a {@link String} object
     * @param ctx                 a {@link ConfigFactoryInstanceContext} object
     * @param configFactory       a {@link ConfigFactory} object
     */
    public BlobConfiguration(String sanitizedConfigName, ConfigFactoryInstanceContext ctx, ConfigFactory configFactory, EnumSet<ConfigScope> scopes)
        {
        this.name = sanitizedConfigName;
        // prepared
        this.logger = ctx.getLogger();
        this.ctx = ctx;
        this.events = new ConfigEventList(ctx.getSettings().getInteger(ConfigFeature.EVENTS_MAX_CONFIGURATION),
                ctx.getSettings().getInteger(ConfigFeature.EVENTS_DEDUP_RECENT_LIMIT));
        this.scopes = scopes;
        this.configs = new ArrayList<>();
        this.paths = new HashMap<>();
        // Future auto-discovery planned
/*
        take the configName
        iterate/add some extensions, if the settings contain any
        go and check the config sources for a file of matching name
        collect matching files, keep them, sortable by scopes
        find the most specific scope
*/
        // if we don't have any existing match that's OK to! So we can create it
        // when there is write access. (remember dummy byte[0] contents)
        // there is always ONE entry we pick and prefer; writing to a different
        // scope than the one it has may cause that to switch, though.

        // maybe use a WeakReference or something for storing the blob?
        }

    private void checkClosed()
        {
        if (closed)
            {
            throw new IllegalStateException("Configuration " + name + " is closed");
            }
        }

    @Override
    public boolean isClosed()
        {
        return closed;
        }

    @Override
    public ConfigSchema getConfigSchema()
        {
        return NullConfigSchema.INSTANCE; // BLOBs are not parsed into entries
        }

    @Override
    public boolean isBootstrapLookup()
        {
        return false;
        }

    @Override
    public String getConfigName()
        {
        return this.name;
        }

    /**
     * {@inheritDoc}
     * <p>
     * get a config entry.
     */
    @Override
    public ConfigEntry getConfigEntryFromFullKey(String fullKey, EnumSet<ConfigScope> scopes)
        {
        checkClosed();
        if (fullKey == null) throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID);
        // "" empty string is the only one we know/accept here.
        if (!fullKey.isEmpty()) throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_REFUSED);
        // preconditions checked.

        try {
            byte[] blobData = getBlob(scopes);
            if (blobData == null) {
                throw new ConfigException(ConfigException.ConfigExceptionReason.NO_MATCHING_ENTRY);
            }
            return new GenericConfigEntryLeaf(fullKey, blobData, ConfigEntryType.BYTES, new ConfigEntryMetadata(null));
        } catch (ConfigCheckedException e) {
            logger.warn("Failed to read blob entry: " + e.getMessage(), e);
            throw new ConfigException(ConfigException.ConfigExceptionReason.NO_MATCHING_ENTRY);
        }
        }

    /** {@inheritDoc} */
    @Override
    public void setConfigSchema(ConfigSchema scheme)
        {
        logger.warn("no config schemes for BLOBs");
        // ignore the attempt.
        }

    /**
     * {@inheritDoc}
     * <p>
     * check whether this configuration is writable
     */
    @Override
    public boolean isWriteable()
        {
        // is at least one of the configs we've found writeable?
        for (BlobConfigInternal cfg : configs)
            {
            if (cfg.isWriteable()) return true; // at least one writeable
            }
        // next: is at least one of the *directories* (paths) writeable?
        for (Map.Entry<ConfigLocation, Path> entry : paths.entrySet())
            {
            if (entry.getValue().toFile().canWrite())
                return true;
            }
        // no existing file, none of the directories can be written to?
        return false;
        }

    /**
     * {@inheritDoc}
     * <p>
     * flush all write caches, if write-buffering is activated
     */
    @Override
    public int flush()
            throws ConfigCheckedException
        {
        checkClosed();
        return 0;
        }

    /**
     * {@inheritDoc}
     * <p>
     * flush all read caches, so subsequent reads get the most recent state of
     * configuration source contents
     */
    @Override
    public boolean reload()
            throws ConfigCheckedException
        {
        // No persistent cache; reads fresh from sources on access.
        return false;
        }

    /**
     * {@inheritDoc}
     * <p>
     * check for empty configurations
     */
    @Override
    public boolean isEmpty()
        { return configs.isEmpty(); // across all scopes
        }

/*
with normal LayeredConfiguration,
this is called from the Storage instances, function "updateConfigurationLayers"
which, in turn, is called from line ~258 in the DefaultConfigFactory:
            ConfigStorageInstance storage = location.getStorage();
            storage.updateConfigurationLayers(sanitizedConfigName, location, layeredCfg);
within the     private Configuration getConfig(String configName, ConfigSchema configSchema, EnumSet<ConfigScope> scopes)
function.

so, for blobs, we need a corresponding getConfig() thing which calls corresponding
    //            storage.updateBlobConfigurations(sanitizedConfigName,location, blobCfg);

 */

    /** {@inheritDoc} */
    @Override
    public void add(ConfigLayerInterface singleConfig, ConfigStorageLocation location)
        {
        logger.warn("ConfigLayerInterface add() not to be used with BLOBs?");
        return;
        }

    /**
     * {@inheritDoc}
     * <p>
     * Returns the list of active {@link ConfigLocation}s from which BLOB configurations were loaded.
     *
     * @see org.metabit.platform.support.config.ConfigFactory#getSearchList()
     */
    @Override
    public List<ConfigLocation> getSourceLocations()
        {
        List<ConfigLocation> locations = new ArrayList<>();
        for (BlobConfigInternal config : configs)
            { locations.add(config.getLocation()); }
        return locations;
        }

    /** blobs are no entry layers: none. */
    @Override
    public List<ConfigLayerInterface> getLayers()
        {
        return new ArrayList<>();
        }

    @Override
    public ConfigFactoryInstanceContext getContext()
    {
        return ctx;
    }

    /** {@inheritDoc} */
    @Override
    public ConfigEventList getEvents()
    {
        return events;
    }

    @Override
    public void close()
            throws Exception
        {
        if (closed)
            {
            return;
            }
        flush();
        closed = true;
        }

    /**
     * <p>Getter for the field <code>logger</code>.</p>
     *
     * @return a {@link ConfigLoggingInterface} object
     */
    public ConfigLoggingInterface getLogger() { return logger; }

    public byte[] getBlob()
            throws ConfigCheckedException
        {
        return this.getBlob(this.scopes);
        }

    /**
     * get a BLOB, filtered by scope.
     *
     * @return the byte[] contents, or null if no match is found.
     */
    public byte[] getBlob(final EnumSet<ConfigScope> acceptableScopes)
            throws ConfigCheckedException
        {
        checkClosed();
        // ConfigScope.values() is ordered from most generic to most specific.
        // for our first-match approach here, we want the opposide direction.
        for (ConfigScope scope : fromSpecificToGeneric)
            {
            if (!acceptableScopes.contains(scope)) continue; // skip if the scope is not wanted.
            // "scope" is the most specific, acceptable scope now. try to find a matching entry
            for (BlobConfigInternal config : configs)
                {
                if (config.getScope() == scope)
                    {
                    // now we try to read it, according to type.
                    byte[] inMemory = config.getBytes();
                    if (inMemory != null)
                        {
                        return inMemory;
                        }
                    if (config.isFile())
                        {
                        try // try to read BLOB from file.
                            {
                            Path file = config.getFilePath();
                            // isWriteable...
                            return Files.readAllBytes(file);
                            }
                        catch (IOException ex)
                            {
                            logger.error(ex.getMessage(), ex);
                            // and continue with the next possible entry!
                            }
                        }
                    else // is URL stream
                        {
                        try
                            {
                            URL url = config.getURL();
                            InputStream inStream = url.openStream();
                            //JDK9: byte[] result = inStream.readAllBytes();
                            byte[] result = inputStreamReadAllBytes(inStream);
                            inStream.close();
                            return result;
                            }
                        catch (IOException ex)
                            {
                            logger.error(ex.getMessage(), ex);
                            // and continue with the next possible entry!
                            }
                        }
                    }
                }
            }
        return null;
        }

    // for JDK8 compatibility.
    public static byte[] inputStreamReadAllBytes(InputStream in)
            throws IOException
        {
        try (ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream())
            {
            byte[] buffer = new byte[1024]; // Buffer size, usual default
            int bytesRead;
            while ((bytesRead = in.read(buffer)) != -1)
                { byteArrayOutputStream.write(buffer, 0, bytesRead); }
            return byteArrayOutputStream.toByteArray();
            }
        // exception return here.
        }

    /**
     * <p>putBlob.</p>
     *
     * @param bytes the blob content as a {@code byte[]}
     * @param scope a {@link ConfigScope} object
     * @return where the blob was written
     * @throws ConfigException {@code NOT_WRITEABLE} if it could not be written in that scope
     */
    public ConfigWriteResult putBlob(final byte[] bytes, ConfigScope scope)
        {
        return this.putBlob(bytes, EnumSet.of(scope));
        }

    /**
     * writes the blob into the first writable existing blob of the most specific scope given, or creates one there.
     *
     * @param bytes  the blob content as a {@code byte[]}
     * @param scopes a {@link EnumSet} object
     * @return where the blob was written (since 0.9.1; before, true/false)
     * @throws ConfigException {@code NOT_WRITEABLE} if it could not be written in any of the scopes (since 0.9.1;
     *                         before, false was returned and ignored)
     */
    public ConfigWriteResult putBlob(final byte[] bytes, EnumSet<ConfigScope> scopes)
        {
        checkClosed();
        for (ConfigScope scope : fromSpecificToGeneric)
            {
            if (!scopes.contains(scope)) continue; // skip if the scope is not wanted.

            for (BlobConfigInternal config : configs)
                {
                if (!(config.getScope() == scope))
                    continue; // skipping because scope does not match
                if (!config.writeable)
                    {
                    logger.debug("BLOB in matching scope found, but not writeable");
                    continue;  // skip
                    }
                if (config.isFile())
                    {
                    try
                        {
                        Files.write(config.getFilePath(), bytes);
                        logger.debug("successfully written BLOB");
                        }
                    catch (IOException e)
                        {
                        throw new ConfigException(e);
                        }
                    // the first one written is the result; before 0.9.1 it went on, also creating a new file
                    return new WriteResult(config.location, scope, false, shadowingBlobLocation(config), null);
                    }
                else
                    {
                    logger.warn("writing to URLs is not supported");
                    }

                }
            // no existing entry found. let's try to create a new entry at this scope
            for (Map.Entry<ConfigLocation, Path> entry : paths.entrySet())
                {
                if (entry.getKey().getScope() != scope)
                    continue;

                File directory = entry.getValue().toFile();
                if (directory.canWrite())
                    {
                    logger.debug("BLOB creating for scope "+scope+" at "+directory.getAbsolutePath()+"seems possible.");
                    Path newFile = entry.getValue().resolve(name);
                    try
                        {
                        Files.write(newFile, bytes);
                        }
                    catch (IOException e)
                        {
                        throw new ConfigException(e);
                        }
                    return new WriteResult(entry.getKey(), scope, true, shadowingBlobLocation(null, scope), null);
                    }
                }
            }
        logger.debug("failed to write BLOB, no matching scope found");
        throw new ConfigException(ConfigException.ConfigExceptionReason.NOT_WRITEABLE);
        }

    /** the blob reads return instead of {@code written}: the first one of a more specific scope, or null */
    private ConfigLocation shadowingBlobLocation(BlobConfigInternal written)
        {
        return shadowingBlobLocation(written, written.getScope());
        }

    private ConfigLocation shadowingBlobLocation(BlobConfigInternal written, ConfigScope writtenScope)
        {
        for (ConfigScope scope : fromSpecificToGeneric)
            {
            for (BlobConfigInternal config : configs)
                {
                if (config.getScope() != scope)
                    { continue; }
                if (config == written)
                    { return null; }
                return config.location; // read first, as getBlob() does
                }
            if (scope == writtenScope)
                { return null; } // nothing more specific; the written one is read first
            }
        return null;
        }


    /**
     * {@inheritDoc}
     * <p>
     * iterator to get all valid keys. Will do a tree walk over all
     * config sources which permit iteration; all content from sources
     * which do not will be invisible for this, but still effective.
     */
    @Override
    public Iterator<String> getEntryKeyTreeIterator()
        {
        return null;
        }

    public List<String> getFilenameExtensions()
        {
        return Arrays.asList("", ".bin"); // JDK9+: List.of("");
        }

    public void addFile(final ConfigLocation location, Path file, boolean writeable)
        {
        // source contains Scope
        logger.info("BLOB\t"+location.getScope()+"\tin file "+file);
        this.configs.add(new BlobConfigInternal(location, file, writeable));
        }

    public void addURLstream(final URL url, ConfigLocation location)
        {
        logger.info("BLOB\t"+location.getScope()+"\t, URL at "+url);
        this.configs.add(new BlobConfigInternal(location, url, false));
        }

    public void addPath(ConfigLocation location, Path locationPath)
        {
        this.paths.put(location, locationPath);
        }

    /** {@inheritDoc} */
    @Override
    public void addBytes(ConfigLocation location, byte[] bytes)
        {
        if ((location == null) || (bytes == null))
            { return; }
        logger.info("BLOB\t"+location.getScope()+"\tin memory, "+bytes.length+" bytes");
        this.configs.add(new BlobConfigInternal(location, bytes));
        }


    private static class BlobConfigInternal
    {
        private final ConfigScope    scope;
        private final ConfigLocation location;
        private final Path           filepath;
        private final URL            url;
        private final boolean        writeable;
        private final byte[]         bytes;     // in-memory content, or null

        public BlobConfigInternal(ConfigLocation location, Path file, boolean writeable)
            {
            this.scope = location.getScope();
            this.location = location;
            this.filepath = file;
            this.url = null;
            this.writeable = writeable;
            this.bytes = null;
            }

        public BlobConfigInternal(ConfigLocation location, URL url, boolean writeable)
            {
            this.scope = location.getScope();
            this.location = location;
            this.filepath = null;
            this.url = url;
            this.writeable = writeable;
            this.bytes = null;
            }

        /** content a storage instance holds in memory; read-only. */
        BlobConfigInternal(ConfigLocation location, byte[] bytes)
            {
            this.scope = location.getScope();
            this.location = location;
            this.filepath = null;
            this.url = null;
            this.writeable = false;
            this.bytes = bytes.clone();
            }

        ConfigScope getScope() { return scope; }

        ConfigLocation getLocation() { return location; }

        /** @return a copy of the in-memory content; null if this is a file or URL */
        byte[] getBytes() { return (bytes == null) ? null : bytes.clone(); }

        public boolean isFile() { return (filepath != null); } // else URL or in-memory

        public Path getFilePath() { return filepath; }

        public URL getURL() { return url; }

        public boolean isWriteable() { return writeable; }
    }
}
//___EOF___
