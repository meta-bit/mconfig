package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigDiscoveryInfo;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface;
import org.metabit.platform.support.config.schema.ConfigSchema;

import java.net.URI;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Set;

/**
 * the storage of a detached file location ({@code ConfigStorageLocations.detached(...)}): a file written or read
 * outside any factory, e.g. an export by the Mapper. No search list, no discovery, no change checks; a format reads and
 * writes the file through the location's {@code Path} handle. Stateless, so one instance serves every such location.
 * <p>
 * Internal implementation class (MLIB-170, Q6).
 */
public final class DetachedFileInstance implements ConfigStorageInstance
{
    /** provider and instance ID; not a storage contributed by any module. */
    public static final String ID = "detached-file";

    /** the one instance. */
    public static final DetachedFileInstance INSTANCE = new DetachedFileInstance();

    private DetachedFileInstance() { }

    @Override
    public String getProviderID() { return ID; }

    @Override
    public String getInstanceID() { return ID; }

    @Override
    public boolean init(ConfigFactoryContext ctx) { return true; }

    @Override
    public void close() { }

    /** a detached location belongs to no factory: nothing is discovered through it. */
    @Override
    public void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation location, LayeredConfigurationInterface layeredCfg) { }

    /** layers come from the format ({@code createFile}, {@code readStream}), not from this storage. */
    @Override
    public ConfigLayerInterface createConfigurationLayer(String sanitizedConfigName, ConfigStorageLocation location, ConfigSchema schema, LayeredConfigurationInterface layeredCfg)
        {
        throw new ConfigException(ConfigException.ConfigExceptionReason.NOT_WRITEABLE, "a detached file location creates no layers; use its format");
        }

    @Override
    public Set<ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location) { return Collections.emptySet(); }

    @Override
    public boolean isGenerallyWriteable() { return true; }

    /** only asked for handles other than {@code Path} and {@code URI}, which a detached location never has. */
    @Override
    public URI getURIforConfigLocation(ConfigStorageLocation location, String key, String optionalFragment)
        {
        Object handle = location.getHandle();
        if (handle instanceof Path)
            { return ((Path) handle).toUri(); }
        throw new ConfigException(ConfigException.ConfigExceptionReason.CODE_LOGIC_ERROR);
        }

    @Override
    public boolean hasChangedSincePreviousCheck(Object handle) { return false; }

    /** no change checks for a detached file. */
    @Override
    public void triggerChangeCheck(Object handle) { }

    @Override
    public String toString() { return "detached file"; }
}
//___EOF___
