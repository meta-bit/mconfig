package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigFormatInterface;
import org.metabit.platform.support.config.spi.UriFragments;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;

import java.net.URI;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Immutable implementation of {@link ConfigStorageLocation}, and so of the public
 * {@link org.metabit.platform.support.config.ConfigLocation}.
 * <p>
 * Equality: same storage and equal handle; scope, format and parent are not part of it. An instance compares equal
 * only to another {@code ConfigLocationImpl}.
 *
 * @version $Id: $Id
 */
public final class ConfigLocationImpl implements ConfigStorageLocation
{
    private final ConfigScope            scope;
    private final ConfigStorageInstance  storage;
    private final Object                 handle;
    private final StorageInstanceType    handleType;
    private final ConfigFormatInterface  storageFormat;
    private final ConfigStorageLocation  parent;
    private final boolean                readOnly; // marked read-only by its storage; otherwise asked live

    enum StorageInstanceType { FILE, URI, OTHER }

    /**
     * Constructor for a search location (no parent).
     *
     * @param scope               scope this location is located in
     * @param storageThisIsFrom   storage this location is in/from.
     * @param formatUsedInStorage the format used in the storage. optional - may be null.
     * @param handleUsedByStorage handle used by the storage internally, optional - may be null.
     * @throws ConfigException if scope or storage is null
     */
    public ConfigLocationImpl(ConfigScope scope, ConfigStorageInstance storageThisIsFrom, ConfigFormatInterface formatUsedInStorage, Object handleUsedByStorage)
        {
        this(scope, storageThisIsFrom, formatUsedInStorage, handleUsedByStorage, false);
        }

    /**
     * Constructor for a search location (no parent), optionally marked read-only.
     *
     * @param scope               scope this location is located in
     * @param storageThisIsFrom   storage this location is in/from.
     * @param formatUsedInStorage the format used in the storage. optional - may be null.
     * @param handleUsedByStorage handle used by the storage internally, optional - may be null.
     * @param readOnly            true if nothing may be written here, even where the storage could write
     * @throws ConfigException if scope or storage is null
     * @since 0.9.1
     */
    public ConfigLocationImpl(ConfigScope scope, ConfigStorageInstance storageThisIsFrom, ConfigFormatInterface formatUsedInStorage, Object handleUsedByStorage, boolean readOnly)
        {
        if ((scope == null)||(storageThisIsFrom == null)) throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID);
        this.scope = scope;
        this.storage = storageThisIsFrom;
        this.handle = handleUsedByStorage;
        this.handleType = typeOf(handleUsedByStorage);
        this.storageFormat = formatUsedInStorage;
        this.parent = null;
        this.readOnly = readOnly;
        }

    /**
     * Constructor for a location below a parent (a layer location found through a search location).
     * Storage, scope and writeability are taken from the parent.
     *
     * @param parent the location this one was found through; not null.
     * @param format the format used at the new location; may be null.
     * @param handle the storage-specific handle of the new location; may be null.
     * @throws ConfigException if parent is null
     */
    public ConfigLocationImpl(final ConfigStorageLocation parent, ConfigFormatInterface format, Object handle)
        {
        if (parent == null) throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID);
        this.scope = parent.getScope();
        this.storage = parent.getStorage();
        this.handle = handle;
        this.handleType = typeOf(handle);
        this.storageFormat = format;
        this.parent = parent;
        this.readOnly = false; // the parent's mark applies, asked live in isWriteable()
        }

    private static StorageInstanceType typeOf(Object handle)
        {
        if (handle instanceof URI)  return StorageInstanceType.URI;
        if (handle instanceof Path) return StorageInstanceType.FILE;
        return StorageInstanceType.OTHER;
        }

    /** {@inheritDoc} */
    @Override
    public ConfigStorageLocation child(ConfigFormatInterface format, Object handle)
        { return new ConfigLocationImpl(this, format, handle); }

    /** {@inheritDoc} */
    @Override
    public ConfigStorageLocation derive(final Path file)
        { return new ConfigLocationImpl(this, this.storageFormat, file); }

    /** {@inheritDoc} */
    @Override
    public String toLocationString()
        {
        StringBuilder stringBuilder = new StringBuilder();
        stringBuilder.append("config:[").append(scope.toString()).append("]:").append(storageName()).append(":");
        if (handle != null)
            {
            String handleStr = handle.toString();
            switch (handleType)
                {
                case FILE:
                case URI:
                    // prevent unintentional double slashes at start
                    if (!handleStr.startsWith("/") && !handleStr.startsWith("\\") && !handleStr.contains(":"))
                        {
                        stringBuilder.append("/");
                        }
                    stringBuilder.append(handleStr);
                    break;
                case OTHER:
                    if (handle == storage)
                        {
                        stringBuilder.append("/").append(handleStr);
                        }
                    else if (handle instanceof String)
                        {
                        // prevent unintentional double slashes at start
                        if (!handleStr.startsWith("/") && !handleStr.startsWith("\\"))
                            {
                            stringBuilder.append("/");
                            }
                        stringBuilder.append(handleStr);
                        }
                    else
                        {
                        stringBuilder.append("/").append(handle.getClass().getSimpleName());
                        }
                    break;
                default:
                    throw new ConfigException(ConfigException.ConfigExceptionReason.CODE_LOGIC_ERROR);
                }
            }
        else
            {
            stringBuilder.append("/");
            }
        return stringBuilder.toString();
        }

    /** {@inheritDoc} */
    @Override
    public String toString()
        {
        return toLocationString();
        }

    /**
     * {@inheritDoc}
     * <p>
     * get the URI for a given key in this location.
     *
     * @param key              the key to get the URI for
     * @param optionalFragment an optional fragment, unencoded; null or empty for none. File and URI handles
     *                         carry it as the URI fragment, encoded per RFC 3986 (since 0.9.0); other handles pass
     *                         it to their storage.
     */
    @Override
    public URI getURI(String key, String optionalFragment)
        {
        switch (handleType)
            {
            case FILE:
                return withFragment(((Path) handle).toUri(), optionalFragment);
            case URI:
                return withFragment((URI) handle, optionalFragment);
            case OTHER:
                return storage.getURIforConfigLocation(this, key, optionalFragment);
            default:
                throw new ConfigException(ConfigException.ConfigExceptionReason.CODE_LOGIC_ERROR);
            }
        }

    /** the URI with the given fragment instead of any it had; unchanged for a null or empty fragment. */
    private static URI withFragment(final URI base, final String fragment)
        {
        if (fragment == null || fragment.isEmpty())
            { return base; }
        String raw = base.toString();
        int hash = raw.indexOf('#');
        if (hash >= 0)
            { raw = raw.substring(0, hash); }
        return URI.create(raw+"#"+UriFragments.encode(fragment));
        }

    /**
     * Same storage and equal handle; scope, format and parent are ignored.
     * Only another {@code ConfigLocationImpl} can be equal.
     */
    @Override
    public boolean equals(Object o)
        {
        if (this == o) return true;
        if (!(o instanceof ConfigLocationImpl)) return false;
        ConfigLocationImpl that = (ConfigLocationImpl) o;
        return Objects.equals(storage, that.storage) && Objects.equals(handle, that.handle);
        }

    @Override
    public int hashCode()
        {
        return Objects.hash(storage, handle);
        }

    /** {@inheritDoc} */
    @Override
    public ConfigScope getScope() { return scope; }

    /** {@inheritDoc} */
    @Override
    public ConfigStorageInstance getStorage() { return storage; }

    /** the instance's name in the location string */
    private String storageName()
        {
        return storage.getInstanceID();
        }

    /** {@inheritDoc} */
    @Override
    public Object getHandle() { return handle; }

    /** {@inheritDoc} */
    @Override
    public ConfigFormatInterface getStorageFormat() { return storageFormat; }

    /** {@inheritDoc} */
    @Override
    public ConfigStorageLocation getParent() { return parent; }

    /**
     * {@inheritDoc}
     * False if this location or one it was found through is marked read-only; otherwise what the storage says now
     * (a storage may become writeable after the location was made, e.g. once a secret store is opened).
     */
    @Override
    public boolean isWriteable()
        {
        if (readOnly) return false;
        return (parent != null) ? parent.isWriteable() : storage.isGenerallyWriteable();
        }
}
//___EOF___
