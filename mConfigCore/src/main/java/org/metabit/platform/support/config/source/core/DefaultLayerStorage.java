package org.metabit.platform.support.config.source.core;

import org.metabit.platform.support.config.ConfigDiscoveryInfo;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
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
 * the storage the default layers (schema {@code DEFAULT} values) belong to. It has no location of its own and reads
 * nothing; the defaults are attached to each configuration directly.
 */
public class DefaultLayerStorage implements ConfigStorageInstance
{
    /** the storage ID. */
    public static final String STORAGE_ID = "defaults";

    private ConfigLoggingInterface logger;

    @Override
    public String getProviderID() { return STORAGE_ID; }

    @Override
    public String getInstanceID() { return STORAGE_ID; }

    @Override
    public boolean init(ConfigFactoryContext ctx)
        {
        this.logger = ctx.getLogger();
        return true;
        }

    @Override
    public void close()
        { }

    @Override
    public boolean isGenerallyWriteable()
        {
        return false;
        }

    @Override
    public URI getURIforConfigLocation(ConfigStorageLocation configLocation, String key, String optionalFragment)
        {
        if (configLocation.getStorage() != this)
            throw new ConfigException(ConfigException.ConfigExceptionReason.CODE_LOGIC_ERROR);
        String keyString = (key == null) ? "" : URLEncoder.encode(key, StandardCharsets.UTF_8);
        String locationString = URLEncoder.encode(configLocation.toLocationString(), StandardCharsets.UTF_8);
        String uristring = String.format("mconfig:runtimedefaults/%s/%s", locationString, keyString); //@CHECK
        if (optionalFragment != null)
            uristring += "#"+org.metabit.platform.support.config.spi.UriFragments.encode(optionalFragment);
        return URI.create(uristring);
        }

    @Override
    public void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation possibleSource, LayeredConfigurationInterface layeredCfg)
        {
        if (logger != null)
            { logger.debug("default layer is not read"); }
        }

    @Override
    public ConfigLayerInterface createConfigurationLayer(String configName, ConfigStorageLocation location, ConfigSchema configScheme, LayeredConfigurationInterface layeredConfiguration)
        {
        if (logger != null)
            { logger.debug("trying to create inside default storage"); }
        return null;
        }

    @Override
    public Set<ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location)
        {
        return Collections.emptySet();
        }

    @Override
    public boolean hasChangedSincePreviousCheck(Object storageInstanceHandle)
        {
        return false; // defaults are not supposed to change at runtime
        }

    @Override
    public void triggerChangeCheck(Object storageInstanceHandle)
        {
        }
}
//___EOF___
