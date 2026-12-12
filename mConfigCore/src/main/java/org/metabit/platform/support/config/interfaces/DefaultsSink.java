package org.metabit.platform.support.config.interfaces;

import org.metabit.platform.support.config.ConfigEntry;

/**
 * where a schema puts its default values ({@code ConfigSchema.transferDefaults}): the lowest layer of a
 * configuration, read-only for the application.
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.0, replacing the internal {@code source.core.DefaultLayer} in the schema API (MLIB-93 phase B)
 */
public interface DefaultsSink
{
    /**
     * put a default value; replaces one already there for the key.
     *
     * @param fullKey       the entry's key, in mConfig form ({@code a/b/c})
     * @param preparedEntry the entry, with its metadata
     */
    void putEntry(String fullKey, ConfigEntry preparedEntry);

    /** remove all default values put so far (a schema that replaces the defaults instead of adding to them). */
    void clear();

    /** @return the location of the default values, for the metadata of the entries put here */
    ConfigStorageLocation getLocation();
}
//___EOF___
