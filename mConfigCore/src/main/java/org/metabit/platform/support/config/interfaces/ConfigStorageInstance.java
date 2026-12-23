package org.metabit.platform.support.config.interfaces;

import org.metabit.platform.support.config.ConfigDiscoveryInfo;
import org.metabit.platform.support.config.schema.ConfigSchema;

import java.net.URI;
import java.util.List;
import java.util.Set;

/**
 * one configured storage: the file system, one Vault server with one set of credentials, one ZooKeeper ensemble.
 * Created by its {@link ConfigStorageProvider}; the factory owns its life cycle, in this order:
 * {@link #init(ConfigFactoryContext)} → {@link #getDefaultLocations()} (default instances only) →
 * {@link #postInit(BootstrapConfigContext)} → data access → {@link #close()}.
 * <p>
 * The locations in a factory's search list point at instances ({@link ConfigStorageLocation#getStorage()}); a
 * location's handle is opaque to everyone but its instance.
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.0, replacing {@code ConfigStorageInterface} together with {@link ConfigStorageProvider} (MLIB-155 A)
 */
public interface ConfigStorageInstance extends AutoCloseable
{
    /** @return the ID of the provider that created this instance ({@code files}, {@code vault}, ...) */
    String getProviderID();

    /**
     * @return printable and stable for the factory's life, unique among the instances of its provider, e.g.
     * {@code files} or {@code vault@https://vault.example.com:8200}. Never contains credentials. Shown in
     * locations, traces and {@code mconfig modules}.
     */
    String getInstanceID();

    // ---- life cycle ----------------------------------------------------------------------------------------------

    /**
     * attach to the factory. No search-list side effects; no network access needed yet.
     *
     * @param ctx the factory's context
     * @return false if the instance can't be used; it is then closed and left out, with a WARNING
     */
    boolean init(ConfigFactoryContext ctx);

    /**
     * the locations of a default instance (search directories, the JAR's resource root, ...), with their scopes.
     * Called once, after {@link #init(ConfigFactoryContext)}; the factory sorts them into the search list with all others.
     * Not called for instances the application added with a location of its own.
     *
     * @return the locations; empty if none. Never null.
     */
    default List<ConfigStorageLocation> getDefaultLocations() { return List.of(); }

    /**
     * second phase: connect, authenticate, read the instance's own bootstrap configuration through the restricted
     * view (no self-reads).
     *
     * @param bootstrapCtx restricted view for reading bootstrap configuration
     */
    default void postInit(BootstrapConfigContext bootstrapCtx) { }

    /**
     * locations that depend on the instance's bootstrap configuration, so they are known only after
     * {@link #postInit(BootstrapConfigContext)} (e.g. a root path read there). Asked once, right after this instance's
     * postInit(); the factory ranks them within their scopes like the others. Default instances and instances for
     * added sources alike.
     * <p>
     * Until bootstrap configuration can be read when instances are chosen (0.9.3); then such locations become
     * ordinary default locations, and this method may be deprecated.
     *
     * @return the locations; empty if none. Never null.
     * @since 0.9.0
     */
    default List<ConfigStorageLocation> getPostInitLocations() { return List.of(); }

    /**
     * release connections, stop watchers, wipe credentials and secret values held in memory. Called once, when the
     * factory closes; must not throw.
     */
    @Override
    void close();

    // ---- data access ---------------------------------------------------------------------------------------------

    /**
     * read the layers of one configuration at one location and add them to {@code layeredCfg}. A location may give
     * several layers (e.g. one file per format).
     *
     * @param sanitizedConfigName the configuration's name
     * @param location            a location of this instance
     * @param layeredCfg          where the layers go
     */
    void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation location, LayeredConfigurationInterface layeredCfg);

    /**
     * create a new, empty layer for writing, e.g. a new file.
     *
     * @param sanitizedConfigName the configuration's name
     * @param location            a writable location of this instance
     * @param schema              the configuration's schema; a null schema if it has none
     * @param layeredCfg          the configuration the layer is for
     * @return the new layer; null if this instance can't create one there
     */
    ConfigLayerInterface createConfigurationLayer(String sanitizedConfigName, ConfigStorageLocation location, ConfigSchema schema, LayeredConfigurationInterface layeredCfg);

    /**
     * read binary configurations ({@code Configuration.getBlob...}) at one location.
     *
     * @param sanitizedConfigName the configuration's name
     * @param location            a location of this instance
     * @param blobs               where the blobs go
     */
    default void updateBlobConfigurations(String sanitizedConfigName, ConfigStorageLocation location, BlobSink blobs) { }

    /**
     * @param location a location of this instance
     * @return the configurations available there (for {@code listAvailableConfigurations()}, {@code mconfig list});
     * empty if this instance can't enumerate. Never null.
     */
    Set<ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location);

    /** @return false if nothing can ever be written through this instance */
    boolean isGenerallyWriteable();

    /**
     * @param location         a location of this instance
     * @param key              an entry's key; null for the location itself
     * @param optionalFragment a fragment from the format (JSON Pointer), or null
     * @return the URI of the entry or location
     */
    URI getURIforConfigLocation(ConfigStorageLocation location, String key, String optionalFragment);

    /**
     * @param handle a location handle of this instance
     * @return true if the data there changed since the previous call for that handle
     */
    boolean hasChangedSincePreviousCheck(Object handle);

    /**
     * check for changes at a handle now, or note a change already known (e.g. after a write).
     *
     * @param handle a location handle of this instance
     */
    void triggerChangeCheck(Object handle);

    /**
     * @param location a location of this instance
     * @return true if it is a test directory, preferred for writing in test mode
     */
    default boolean isPreferredTestLocation(ConfigStorageLocation location) { return false; }

    /**
     * Where new configurations of a scope are best created. When a write needs a new configuration, mConfig tries the
     * preferred locations of the scope first, then the other writable ones, highest-ranked first. A storage marks the
     * place its platform's conventions name for new files (for example {@code ~/.config/<company>/<app>} on Linux),
     * which need not be the highest-ranked one.
     *
     * @param location a search location of this instance
     * @return true if new configurations of its scope are best created here
     * @since 0.9.1
     */
    default boolean isPreferredCreationLocation(ConfigStorageLocation location) { return false; }
}
//___EOF___
