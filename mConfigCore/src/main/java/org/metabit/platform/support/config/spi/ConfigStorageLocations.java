package org.metabit.platform.support.config.spi;

import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.impl.ConfigLocationImpl;
import org.metabit.platform.support.config.impl.DetachedFileInstance;
import org.metabit.platform.support.config.interfaces.ConfigFormatInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;

import java.nio.file.Path;

/**
 * Creates locations for storages. Locations below one are made with {@link ConfigStorageLocation#child} and
 * {@link ConfigStorageLocation#derive}.
 * <p>
 * Locations are immutable. Two are equal when they have the same storage and an equal handle; scope, format and
 * parent do not count.
 */
public final class ConfigStorageLocations
{
    private ConfigStorageLocations() { }

    /**
     * A search location of a storage: a place where the storage looks for configurations, e.g. a directory.
     *
     * @param scope   scope of the location; not null.
     * @param storage the storage the location belongs to; not null.
     * @param format  format used at the location; null if the storage decides per configuration.
     * @param handle  the storage's own handle for the place (a {@code Path}, {@code URI}, name, ...); may be null.
     *                {@code Path} and {@code URI} handles give the location's URI directly; for others the storage
     *                is asked ({@link ConfigStorageInstance#getURIforConfigLocation}).
     * @return the location.
     * @throws org.metabit.platform.support.config.ConfigException {@code ARGUMENT_INVALID} if scope or storage is null.
     */
    public static ConfigStorageLocation of(ConfigScope scope, ConfigStorageInstance storage, ConfigFormatInterface format, Object handle)
        { return new ConfigLocationImpl(scope, storage, format, handle); }

    /**
     * A search location that is read, but never written to, even where its storage could write: its
     * {@link ConfigStorageLocation#isWriteable()} and that of every location found through it is false, and no
     * configuration is created there. For places an operating system reserves to its own interfaces (the
     * Preferences directories on macOS), or that are meant to stay as deployed.
     *
     * @param scope   scope of the location; not null.
     * @param storage the storage instance the location belongs to; not null.
     * @param format  the format used at the location; may be null.
     * @param handle  the storage's own handle for the place; may be null.
     * @return the location.
     * @throws org.metabit.platform.support.config.ConfigException {@code ARGUMENT_INVALID} if scope or storage is null.
     * @since 0.9.1
     */
    public static ConfigStorageLocation readOnly(ConfigScope scope, ConfigStorageInstance storage, ConfigFormatInterface format, Object handle)
        { return new ConfigLocationImpl(scope, storage, format, handle, true); }

    /**
     * A location for a file outside any factory, e.g. one a tool exports to or imports from. It belongs to no search
     * list and has no change checks; its storage only supports what a format needs to create, read and write the
     * file through the location ({@code createFile(path, location)}, {@code readStream(stream, location.child(format,
     * path))}, {@code writeFile(layer)}). Its URI is the file's URI, with the entry's fragment where the format has one.
     *
     * @param scope  scope the file's entries report; not null.
     * @param file   the file; not null.
     * @param format the file's format; may be null if the caller hands it to the format itself.
     * @return the location; its handle is {@code file}.
     * @throws org.metabit.platform.support.config.ConfigException {@code ARGUMENT_INVALID} if scope or file is null.
     * @since 0.9.0
     */
    public static ConfigStorageLocation detached(ConfigScope scope, Path file, ConfigFormatInterface format)
        {
        if (file == null)
            { throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID, "file"); }
        return new ConfigLocationImpl(scope, DetachedFileInstance.INSTANCE, format, file);
        }
}
//___EOF___
