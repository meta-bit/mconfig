package org.metabit.platform.support.config.interfaces;

import org.metabit.platform.support.config.ConfigLocation;

import java.nio.file.Path;

/**
 * Storage-side view of a {@link ConfigLocation}; SPI, for storages and formats.
 * <p>
 * Applications get the read-only {@link ConfigLocation}. Storages and formats get this type, which adds the
 * storage and its opaque handle.
 * <p>
 * One location type covers two levels, linked by {@link #getParent()}:
 * <ul>
 *     <li>a <em>search location</em>, registered in the search list by a storage; it has no parent;</li>
 *     <li>a <em>layer location</em>, describing where one layer was read from (a specific file, for example);
 *     its parent is the search location it was found through.</li>
 * </ul>
 * A layer holds its location ({@link ConfigLayerInterface#getLocation()}); a location does not know its layer.
 * <p>
 * Implementations are immutable.
 * <p>
 * <b>Equality:</b> two storage locations are equal when they have the same storage and an equal handle. Scope,
 * format and parent are not part of equality: the same file found at two scopes is one location.
 *
 * @since 0.9.0
 */
public interface ConfigStorageLocation extends ConfigLocation
{
    /**
     * The storage instance this location belongs to.
     *
     * @return the instance, never null.
     */
    ConfigStorageInstance getStorage();

    /**
     * Storage-specific handle of this location, opaque to everyone but the storage.
     *
     * @return the handle; may be null. Each storage knows its own type for it.
     */
    Object getHandle();

    /**
     * Format used at this location, where known.
     *
     * @return the format, or null if the location has none or it is not known (yet).
     */
    ConfigFormatInterface getStorageFormat();

    /**
     * The search location this location was derived from.
     *
     * @return the parent location, or null for a search location.
     */
    ConfigStorageLocation getParent();

    /**
     * Create a location below this one, for a layer found through it.
     *
     * @param format format used at the new location; may be null.
     * @param handle storage-specific handle of the new location; may be null.
     * @return a new location with the same storage and scope, and this location as its parent.
     */
    ConfigStorageLocation child(ConfigFormatInterface format, Object handle);

    /**
     * Create a location for a file, relative to the same storage, scope and format.
     *
     * @param file file Path the new location points to
     * @return derived location, or null if not applicable/possible
     */
    ConfigStorageLocation derive(final Path file);
}
//___EOF___
