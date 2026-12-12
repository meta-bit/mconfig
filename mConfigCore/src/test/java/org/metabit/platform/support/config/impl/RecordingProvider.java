package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigDiscoveryInfo;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.StorageInstanceSpec;
import org.metabit.platform.support.config.interfaces.BootstrapConfigContext;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.ConfigStorageProvider;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;

import java.net.URI;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * a storage provider for tests on the new SPI (MLIB-170): writes every life-cycle call into a shared log. Its default
 * instance has no parameters and one SESSION location with the handle {@code "default"}. An instance whose spec has
 * the parameter {@code refuse=true} refuses init(); a spec with {@code reject=true} is rejected by createInstance().
 */
final class RecordingProvider implements ConfigStorageProvider
{
    private final String       id;
    private final List<String> log;
    boolean testResult        = true;
    boolean triesBootstrapRead = false;
    boolean refuseDefault     = false;

    RecordingProvider(String id, List<String> log)
        {
        this.id = id;
        this.log = log;
        }

    @Override
    public String getStorageID() { return id; }

    @Override
    public String getStorageName() { return "recording "+id; }

    @Override
    public boolean test(FactorySettings settings, ConfigLoggingInterface logger)
        {
        log.add("test "+id);
        return testResult;
        }

    @Override
    public List<StorageInstanceSpec> defaultInstances(BootstrapConfigContext bootstrapCtx)
        {
        if (triesBootstrapRead)
            {
            try
                {
                bootstrapCtx.getRestrictedConfig(id, EnumSet.of(ConfigScope.PRODUCT));
                log.add("read allowed");
                }
            catch (ConfigException e)
                {
                log.add("read refused");
                }
            }
        StorageInstanceSpec.Builder b = StorageInstanceSpec.builder(id);
        if (refuseDefault)
            { b.parameter("refuse", true); }
        return Collections.singletonList(b.build());
        }

    @Override
    public ConfigStorageInstance createInstance(StorageInstanceSpec spec, ConfigFactoryContext ctx)
        {
        if (Boolean.TRUE.equals(spec.getParameter("reject")))
            { throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID, "rejected by the test provider"); }
        log.add("create "+spec);
        Instance instance = new Instance(spec.toString(), log);
        instance.refuseInit = Boolean.TRUE.equals(spec.getParameter("refuse"));
        return instance;
        }

    /** the instance. */
    static final class Instance implements ConfigStorageInstance
    {
        private final String       instanceID;
        private final List<String> log;
        boolean refuseInit;

        Instance(String instanceID, List<String> log)
            {
            this.instanceID = instanceID;
            this.log = log;
            }

        @Override
        public String getProviderID() { return instanceID.split(" ")[0]; }

        @Override
        public String getInstanceID() { return instanceID; }

        @Override
        public boolean init(ConfigFactoryContext ctx)
            {
            log.add("init "+instanceID);
            return !refuseInit;
            }

        @Override
        public List<ConfigStorageLocation> getDefaultLocations()
            {
            log.add("defaultLocations "+instanceID);
            return Collections.singletonList(ConfigStorageLocations.of(ConfigScope.SESSION, this, null, "default"));
            }

        @Override
        public void postInit(BootstrapConfigContext bootstrapCtx) { log.add("postInit "+instanceID); }

        @Override
        public List<ConfigStorageLocation> getPostInitLocations()
            {
            if (!instanceID.contains("late=true"))
                { return Collections.emptyList(); }
            log.add("postInitLocations "+instanceID);
            return Collections.singletonList(ConfigStorageLocations.of(ConfigScope.SESSION, this, null, "late"));
            }

        @Override
        public void close() { log.add("close "+instanceID); }

        @Override
        public void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation location, LayeredConfigurationInterface layeredCfg) { }

        @Override
        public ConfigLayerInterface createConfigurationLayer(String sanitizedConfigName, ConfigStorageLocation location, ConfigSchema schema, LayeredConfigurationInterface layeredCfg)
            { return null; }

        @Override
        public Set<ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location) { return Collections.emptySet(); }

        @Override
        public boolean isGenerallyWriteable() { return false; }

        @Override
        public URI getURIforConfigLocation(ConfigStorageLocation location, String key, String optionalFragment)
            { return URI.create("recording:"+location.getHandle()); }

        @Override
        public boolean hasChangedSincePreviousCheck(Object handle) { return false; }

        @Override
        public void triggerChangeCheck(Object handle) { }
    }
}
//___EOF___
