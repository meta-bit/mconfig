package org.metabit.platform.support.config.source.core;

import org.metabit.platform.support.config.ConfigDiscoveryInfo;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.impl.ConfigLocationImpl;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.spi.InMemoryLayer;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * in-memory storage: one layer per configuration in one fixed scope, not persisted. Core contributes two:
 * {@code RAM-RUNTIME} and {@code RAM-SESSION}.
 */
public class InMemoryLayerStorage implements ConfigStorageInstance
{
    private       ConfigLoggingInterface            logger;
    private       ConfigFactoryContext              ctx;
    private       ConfigStorageLocation             ourLocation;
    private final Map<String, ConfigLayerInterface> configInstances;
    private final AtomicBoolean                     hasChanged = new AtomicBoolean(); // set by writers, taken by the change check
    private final ConfigScope                       fixedScope;

    /** an in-memory storage for the RUNTIME scope. */
    public InMemoryLayerStorage()
        {
        this(ConfigScope.RUNTIME);
        }

    /**
     * @param scope the scope of its one location
     */
    public InMemoryLayerStorage(ConfigScope scope)
        {
        this.configInstances = new HashMap<>();
        this.fixedScope = scope;
        }

    /**
     * @param scope a scope
     * @return the storage ID of the in-memory storage for that scope, e.g. {@code RAM-RUNTIME}
     */
    public static String storageID(ConfigScope scope) { return "RAM-"+scope.name(); }

    @Override
    public String getProviderID() { return storageID(fixedScope); }

    @Override
    public String getInstanceID() { return storageID(fixedScope); }

    @Override
    public boolean init(ConfigFactoryContext ctx)
        {
        this.ctx = ctx;
        this.logger = ctx.getLogger();
        //@TODO if we make a separate convert-from-and-to-string format, we might use it here.
        ourLocation = new ConfigLocationImpl(fixedScope, this, null, fixedScope);
        return true;
        }

    /** {@inheritDoc} Its one location, in its scope. */
    @Override
    public List<ConfigStorageLocation> getDefaultLocations()
        {
        return Collections.singletonList(ourLocation);
        }

    @Override
    public void close()
        { }

    @Override
    public boolean isGenerallyWriteable()
        {
        return true;
        }

    @Override
    public URI getURIforConfigLocation(ConfigStorageLocation configLocation, String key, String optionalFragment)
        {
        if (configLocation.getStorage() != this)
            throw new ConfigException(ConfigException.ConfigExceptionReason.CODE_LOGIC_ERROR);
        // NB this allows empty keys for safety and debug only
        String keyString = (key == null) ? "" : URLEncoder.encode(key, StandardCharsets.UTF_8);
        String locationString = URLEncoder.encode(configLocation.toLocationString(), StandardCharsets.UTF_8);
        String uristring = String.format("mconfig:memory/%s/%s", locationString, keyString);
        if (optionalFragment != null)
            uristring += "#"+org.metabit.platform.support.config.spi.UriFragments.encode(optionalFragment);
        return URI.create(uristring);
        }

    @Override
    public void updateConfigurationLayers(final String sanitizedConfigName, final ConfigStorageLocation possibleSource, LayeredConfigurationInterface cfgCollector)
        {
        logger.debug("trying to create config \""+sanitizedConfigName+"\" from memory storage at scope "+possibleSource.getScope());
        ConfigLayerInterface cfgInstance = this.configInstances.get(sanitizedConfigName);
        if (cfgInstance == null)
            {
            cfgInstance = new InMemoryLayer(ctx, possibleSource, possibleSource.getScope());
            this.configInstances.put(sanitizedConfigName, cfgInstance);
            }
        logger.debug("memory config "+sanitizedConfigName+" found for scope "+possibleSource.getScope());
        cfgCollector.add(cfgInstance, possibleSource); //@CHECK
        }

    @Override
    public ConfigLayerInterface createConfigurationLayer(String sanitizedConfigName, ConfigStorageLocation location, ConfigSchema configScheme, LayeredConfigurationInterface layeredConfiguration)
        {
        logger.debug("trying to create config \""+sanitizedConfigName+"\" inside memory storage for scope "+location.getScope());
        ConfigLayerInterface existing = this.configInstances.get(sanitizedConfigName);
        if (existing != null)
            { return existing; } // one layer per configuration: replacing it would lose what was written to it
        InMemoryLayer instance = new InMemoryLayer(ctx, location, location.getScope());
        this.configInstances.put(sanitizedConfigName, instance);
        return instance;
        }

    // updateBlobConfigurations: the default (nothing). Blobs in memory are possible, but complete blobs only, so of no use.

    @Override
    public Set<ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location)
        {
        return Collections.emptySet();
        }

    @Override
    public boolean hasChangedSincePreviousCheck(Object storageInstanceHandle)
        {
        return hasChanged.getAndSet(false); // one location: the factory's change check is the only one asking
        }

    @Override
    public void triggerChangeCheck(Object storageInstanceHandle)
        {
        hasChanged.set(true);
        }

    @Override
    public boolean isPreferredTestLocation(ConfigStorageLocation location)
        {
        // In-memory locations are always preferred in test mode because they are isolated and safe.
        return (ctx != null) && Boolean.TRUE.equals(ctx.getSettings().getBoolean(ConfigFeature.TEST_MODE));
        }

    @Override
    public String toString()
        {
        return "In-Memory Storage";
        }
}
//___EOF___
