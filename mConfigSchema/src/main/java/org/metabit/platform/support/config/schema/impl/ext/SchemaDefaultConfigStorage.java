package org.metabit.platform.support.config.schema.impl.ext;

import org.metabit.platform.support.config.ConfigDiscoveryInfo;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface;
import org.metabit.platform.support.config.schema.ConfigSchema;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Set;

/**
 * the storage behind the default values a schema supplies. Not registered with the factory and never in the search
 * list: {@link ConfigSchemaImpl} builds the defaults layer itself, and the locations of its entries point here, so
 * they are traceable ("schema-defaults") like entries from any storage. Read-only; nothing to open or close.
 *
 * @since 0.9.0 a {@link ConfigStorageInstance} (MLIB-170); before, a {@code ConfigStorageInterface}
 */
public class SchemaDefaultConfigStorage implements ConfigStorageInstance
{
    static final String ID = "schema-defaults"; // distinct from core's "defaults" storage (since 0.9.0, MLIB-133 D20)

    @Override
    public String getProviderID() { return ID; }

    @Override
    public String getInstanceID() { return ID; }

    @Override
    public boolean init(ConfigFactoryContext ctx) { return true; }

    @Override
    public void close() { }

    @Override
    public boolean isGenerallyWriteable() { return false; }

    @Override
    public URI getURIforConfigLocation(ConfigStorageLocation configLocation, String key, String optionalFragment)
        {
        if (configLocation.getStorage() != this)
            throw new ConfigException(ConfigException.ConfigExceptionReason.CODE_LOGIC_ERROR);
        String keyString = (key == null) ? "" : URLEncoder.encode(key, StandardCharsets.UTF_8);
        String locationString = URLEncoder.encode(configLocation.toLocationString(), StandardCharsets.UTF_8);
        String uristring = String.format("mconfig:schemadefaults/%s/%s", locationString, keyString);
        if (optionalFragment != null)
            uristring += "#"+org.metabit.platform.support.config.spi.UriFragments.encode(optionalFragment);
        return URI.create(uristring);
        }

    /** {@inheritDoc} Never called: this storage is not in the search list; the schema builds its layer itself. */
    @Override
    public void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation location, LayeredConfigurationInterface layeredCfg)
        { throw new ConfigException(new UnsupportedOperationException()); }

    /** {@inheritDoc} Never called: schema defaults are not written. */
    @Override
    public ConfigLayerInterface createConfigurationLayer(String sanitizedConfigName, ConfigStorageLocation location, ConfigSchema schema, LayeredConfigurationInterface layeredCfg)
        { throw new ConfigException(ConfigException.ConfigExceptionReason.CODE_LOGIC_ERROR); }

    @Override
    public Set<ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location) { return Collections.emptySet(); }

    /** {@inheritDoc} Schemas are fixed for the factory's life. */
    @Override
    public boolean hasChangedSincePreviousCheck(Object handle) { return false; }

    @Override
    public void triggerChangeCheck(Object handle) { }
}
//___EOF___
