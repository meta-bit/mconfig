package org.metabit.platform.support.config;

import java.net.URI;

/**
 * Where a configuration is located: read-only view for applications.
 * <p>
 * Handed to update listeners, returned by {@link ConfigEntry#getLocation()} and the search-list and source-location
 * queries. It tells where data comes from (scope, location string, URI), deliberately also for secret entries, so
 * data stays traceable; it does not give access to the storage.
 * <p>
 * Storages and formats work with the SPI subtype
 * {@link org.metabit.platform.support.config.interfaces.ConfigStorageLocation}.
 * <p>
 * Two locations compare equal only if they come from the same implementation and have the same storage and handle;
 * scope is not part of equality.
 *
 * @version $Id: $Id
 */
public interface ConfigLocation
{
    /**
     * Human-readable form of the location; same as {@link #toLocationString()}.
     *
     * @return the location as a string
     */
    String toString();

    /**
     * Location as a string, of the form {@code config:[SCOPE]:storage-name:/handle}.
     *
     * @return the location as a string
     */
    String toLocationString();

    /**
     * URI of a key at this location.
     *
     * @param key              the key to get the URI for
     * @param optionalFragment fragment to append; null for none
     * @return the URI
     */
    URI getURI(final String key, final String optionalFragment);

    /**
     * Scope this location belongs to.
     *
     * @return the scope
     */
    ConfigScope getScope();

    /**
     * Whether writing to this location may work.
     *
     * @return false if the location is known to be read-only; true otherwise ("not known to be read-only").
     */
    boolean isWriteable();
}
//___EOF___
