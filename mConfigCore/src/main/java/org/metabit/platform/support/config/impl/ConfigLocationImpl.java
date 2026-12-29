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
    private final boolean                shared;   // others see it too (MLIB-157 D11c); set at registration, never taken back
    private final String                 readOnlyReason; // why a bound keyed location is read-only; null if not
    private final boolean                ownWriteability; // false: a layer location, writeable as its parent is
    private final String                 origin;   // why the storage registered it (e.g. "systemd ConfigurationDirectory="); null if ordinary

    enum StorageInstanceType { FILE, URI, OTHER }

    private ConfigLocationImpl(ConfigScope scope, ConfigStorageInstance storage, ConfigFormatInterface format, Object handle, ConfigStorageLocation parent,
                               boolean readOnly, boolean shared, String readOnlyReason, boolean ownWriteability, String origin)
        {
        this.scope = scope;
        this.storage = storage;
        this.handle = handle;
        this.handleType = typeOf(handle);
        this.storageFormat = format;
        this.parent = parent;
        this.readOnly = readOnly;
        this.shared = shared;
        this.readOnlyReason = readOnlyReason;
        this.ownWriteability = ownWriteability;
        this.origin = origin;
        }

    /**
     * a search location bound from a keyed one (MLIB-158): parent is the keyed location; scope, storage, format and
     * sharedness come from it; writeable by its own rule (the write rule decided at binding), not by its parent's.
     *
     * @param keyed          the keyed location
     * @param handle         the storage's handle for one key form
     * @param readOnlyReason why it must not be written to (shared location, fact not STABLE); null if it may be
     * @return the bound location
     */
    static ConfigLocationImpl boundFrom(ConfigStorageLocation keyed, Object handle, String readOnlyReason)
        {
        return new ConfigLocationImpl(keyed.getScope(), keyed.getStorage(), keyed.getStorageFormat(), handle, keyed,
                readOnlyReason != null, keyed.isShared(), readOnlyReason, true, null);
        }

    /**
     * @return this search location marked shared: an equal copy, or this if it is shared already
     */
    public ConfigLocationImpl withShared()
        {
        if (isShared())
            { return this; }
        return new ConfigLocationImpl(scope, storage, storageFormat, handle, parent, readOnly, true, readOnlyReason, ownWriteability, origin);
        }

    /**
     * @param origin why the storage registered this search location, for diagnostics; not null
     * @return an equal copy carrying the origin
     */
    public ConfigLocationImpl withOrigin(String origin)
        {
        return new ConfigLocationImpl(scope, storage, storageFormat, handle, parent, readOnly, shared, readOnlyReason, ownWriteability, requireArgument(origin));
        }

    @Override
    public String getOrigin()
        {
        return (origin != null) ? origin : ((parent != null) ? parent.getOrigin() : null);
        }

    /**
     * @return why this location, or the bound location it was found through, must not be written to, for messages;
     * null if there is no such reason (it may still be read-only for others, e.g. a storage's mark)
     */
    String readOnlyReason()
        {
        if (readOnlyReason != null)
            { return readOnlyReason; }
        if (!ownWriteability && (parent instanceof ConfigLocationImpl))
            { return ((ConfigLocationImpl) parent).readOnlyReason(); }
        return null;
        }

    @Override
    public boolean isShared()
        {
        return shared || ((parent != null) && parent.isShared());
        }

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
        this(requireArgument(scope), requireArgument(storageThisIsFrom), formatUsedInStorage, handleUsedByStorage, null, readOnly, false, null, true, null);
        }

    private static <T> T requireArgument(T value)
        {
        if (value == null) throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID);
        return value;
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
        // the parent's mark and sharedness apply, asked live in isWriteable() and isShared()
        this(requireArgument(parent).getScope(), parent.getStorage(), format, handle, parent, false, false, null, false, null);
        }

    private static StorageInstanceType typeOf(Object handle)
        {
        if (handle instanceof URI)  return StorageInstanceType.URI;
        if (handle instanceof Path) return StorageInstanceType.FILE;
        return StorageInstanceType.OTHER;
        }

    @Override
    public ConfigStorageLocation child(ConfigFormatInterface format, Object handle)
        { return new ConfigLocationImpl(this, format, handle); }

    @Override
    public ConfigStorageLocation derive(final Path file)
        { return new ConfigLocationImpl(this, this.storageFormat, file); }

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

    @Override
    public String toString()
        {
        return toLocationString();
        }

    /**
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

    @Override
    public ConfigScope getScope() { return scope; }

    @Override
    public ConfigStorageInstance getStorage() { return storage; }

    /** the instance's name in the location string */
    private String storageName()
        {
        return storage.getInstanceID();
        }

    @Override
    public Object getHandle() { return handle; }

    @Override
    public ConfigFormatInterface getStorageFormat() { return storageFormat; }

    @Override
    public ConfigStorageLocation getParent() { return parent; }

    /**
     * False if this location or one it was found through is marked read-only; otherwise what the storage says now
     * (a storage may become writeable after the location was made, e.g. once a secret store is opened).
     */
    @Override
    public boolean isWriteable()
        {
        if (readOnly) return false;
        return (!ownWriteability && (parent != null)) ? parent.isWriteable() : storage.isGenerallyWriteable();
        }
}
//___EOF___
