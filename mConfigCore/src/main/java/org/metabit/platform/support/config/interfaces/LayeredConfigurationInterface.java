package org.metabit.platform.support.config.interfaces;


import org.metabit.platform.support.config.ConfigEventList;
import org.metabit.platform.support.config.ConfigLocation;
import org.metabit.platform.support.config.schema.ConfigSchema;
import java.util.List;

/**
 * <p>LayeredConfigurationInterface interface.</p>
 *
 * 
 * @version $Id: $Id
 */
public interface LayeredConfigurationInterface extends BasicConfiguration
{
    /** {@inheritDoc} */
    void setConfigSchema(final ConfigSchema scheme);

    /**
     * add a config layer to this collection.
     *
     * @param singleConfig a {@link org.metabit.platform.support.config.interfaces.ConfigLayerInterface} object
     * @param location the location of the layer
     */
    void add(ConfigLayerInterface singleConfig, ConfigStorageLocation location);

    /** {@inheritDoc} */
    List<ConfigLocation> getSourceLocations();

    /**
     * the layers loaded so far, in resolution order (as {@link #getSourceLocations()}). For a storage that must not
     * load or create a second layer for content it has already delivered (e.g. one file). A configuration without
     * entry layers (blobs) returns an empty list.
     *
     * @return a snapshot; never null
     * @since 0.9.0
     */
    List<ConfigLayerInterface> getLayers();

    /**
     * get the context for this configuration.
     * @return the context
     */
    ConfigFactoryContext getContext();

    /**
     * the events of this configuration. Record events through {@code spi.EventRecorder} rather than adding directly.
     * @return the events
     * @since 0.9.0
     */
    ConfigEventList getEvents();

    /**
     * the schema of this configuration.
     * @return the schema; a null schema if there is none
     */
    ConfigSchema getConfigSchema();

    /**
     * whether this is a bootstrap lookup of a module (see {@code BootstrapConfigContext.getRestrictedConfig()}).
     * Bootstrap configurations of the cloud modules typically hold credentials without declaring them in a schema.
     * @return true for a bootstrap lookup
     */
    boolean isBootstrapLookup();
}
//___EOF___
