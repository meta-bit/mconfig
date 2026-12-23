package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.interfaces.BootstrapConfigContext;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.BlobSink;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.schema.NullConfigSchema;
import org.metabit.platform.support.config.schema.provider.ConfigSchemaProvider;
import org.metabit.platform.support.osdetection.OperatingSystem;

import java.lang.ref.WeakReference;
import java.util.*;

/**
 * <p>DefaultConfigFactory class.</p>
 *
 * @version $Id: $Id
 */
public class DefaultConfigFactory implements ConfigFactoryInternal, BootstrapConfigContext, ConfigFactoryDiagnostics
{
    public     ConfigFactoryInstanceContext                ctx;
    private       ConfigEventList                             events; // can be re-initialized at init time.
    private       Boolean                                     throwExceptionOnEmptyConfigsFlag;
    private final Map<String, WeakReference<Configuration>>   instantiatedConfigs;
    private final List<WeakReference<Configuration>>          uncachedConfigs; // getConfig() with a schema differing from the cached instance's
    private       ConfigLoggingInterface                      logger;
    private       boolean                                     closed;
    private final Set<String>                                 schemaLookedUp = java.util.concurrent.ConcurrentHashMap.newKeySet(); // names asked of the providers (MLIB-184)


    /**
     * <p>Constructor for DefaultConfigFactory.</p>
     */
    public DefaultConfigFactory()
        {
        this.events = new ConfigEventList(1000);
        this.instantiatedConfigs = new HashMap<>();
        this.uncachedConfigs = new ArrayList<>();
        this.closed = false;
        }

    /**
     * {@inheritDoc}
     * <p>
     * INCOMPLETE until {@code build()} has finished, e.g. when asked from a factory hook or {@code postInit()}.
     */
    @Override
    public ModuleReport getModuleReport()
        {
        final ConfigFactoryInstanceContext c = ctx;
        if (c == null) // not initialised yet
            { return new ModuleReport(ModuleReport.Status.INCOMPLETE, Collections.emptyList(), Collections.emptyList(), Collections.emptyList()); }
        return c.getReportRecorder().snapshot(c.getStorageProviders().keySet(), c.getStorageOrder());
        }

    /** {@inheritDoc} */
    @Override
    public org.metabit.platform.support.config.interfaces.FactorySettings getEffectiveSettings()
        {
        final ConfigFactoryInstanceContext c = ctx;
        if (c == null)
            { throw new IllegalStateException("the factory is not initialised yet"); }
        return c.getSettings().readOnly();
        }

    /** {@inheritDoc} */
    @Override
    public int evaluateRequirements(ConfigFactorySettings configFactorySettings)
        {
        throwExceptionOnEmptyConfigsFlag = configFactorySettings.getBoolean(ConfigFeature.EXCEPTION_WHEN_CONFIGURATION_NOT_FOUND);
        return 0;
        }

    /**
     * set up the factory-wide change distribution and checks, unless the context has them already.
     *
     * @param ctx the factory's context
     */
    protected static void installChangeTracking(ConfigFactoryInstanceContext ctx)
        {
        if (ctx.getSourceChangeNotifier() == null)
            { ctx.setSourceChangeNotifier(new SourceChangeNotifier(ctx)); }
        if (ctx.getSourceChangeChecker() == null)
            { ctx.setSourceChangeChecker(new SourceChangeChecker(ctx)); }
        }

    /** {@inheritDoc} */
    @Override
    public boolean initialize(ConfigFactoryInstanceContext ctx)
        {
        this.ctx = ctx;
        ctx.setFactory(this);
        this.logger = ctx.getLogger();

        // re-initialize events with correct size from settings
        int maxEvents = ctx.getSettings().getInteger(ConfigFeature.EVENTS_MAX_FACTORY);
        int dedupLimit = ctx.getSettings().getInteger(ConfigFeature.EVENTS_DEDUP_RECENT_LIMIT);
        
        // Preserve any events that occurred before re-init if they still fit
        ConfigEventList oldEvents = this.events;
        this.events = new ConfigEventList(maxEvents, dedupLimit);
        if (oldEvents != null && !oldEvents.isEmpty())
            {
            this.events.addAll(oldEvents);
            }
        
        installChangeTracking(ctx);

        // work our way through the settings we handle
        final ConfigFactorySettings settings = ctx.getSettings();

        // STORAGE_TYPE_ALLOW_ALL_STORAGES=false is applied by the builder: excluded storages never get here.
        // a context made without the builder (tests) has no categories: the list alone, then storage ID, as before 0.9.0
        List<String> priorityList = settings.getStrings(ConfigFeature.STORAGE_TYPE_PRIORITIES);
        StorageOrder storageOrder = (ctx.getStorageOrder() != null) ? ctx.getStorageOrder() : new StorageOrder(Collections.emptyMap(), priorityList);
        StorageInstances instances = ctx.getStorageInstances();
        if (instances == null) // a context made without the builder (tests): no storages
            {
            instances = new StorageInstances();
            ctx.setStorageInstances(instances);
            }
        if (instances.entries().isEmpty())
            { logger.warn("No config storages provided during initialization"); }

        // the default instances, in the order the builder created them (StorageOrder): init(), then their default
        // locations. Instances for sources the application added follow in the builder, after this method.
        for (StorageInstances.Entry entry : new ArrayList<>(instances.entries()))
            {
            if (!entry.defaultInstance)
                { continue; }
            boolean usable = entry.instance.init(ctx);
            if (!usable)
                {
                ctx.getLogger().warn("storage instance "+LogSafe.text(entry.instance.getInstanceID())+" not used: its init() refused");
                ctx.getReportRecorder().instance(entry.instance.getProviderID(), entry.instance.getInstanceID(), true, false, "its init() refused");
                instances.remove(entry);
                closeQuietly(entry.instance);
                continue;
                }
            ctx.getReportRecorder().instance(entry.instance.getProviderID(), entry.instance.getInstanceID(), true, true, null);
            List<ConfigStorageLocation> defaults = entry.instance.getDefaultLocations();
            for (ConfigStorageLocation location : (defaults != null) ? defaults : Collections.<ConfigStorageLocation>emptyList())
                {
                if ((location == null) || (location.getStorage() != entry.instance))
                    {
                    ctx.getLogger().warn("storage instance "+LogSafe.text(entry.instance.getInstanceID())+": a default location that is not its own was ignored");
                    continue;
                    }
                ctx.getSearchList().insertAtScopeEnd(location, location.getScope());
                }
            }

        // factory hooks (ConfigFactoryHook) are loaded and initialised once, by the builder, after this method.

        // Post-initialization: sort the search list to respect STORAGE_TYPE_PRIORITIES.
        // Higher scope ordinal comes first.
        // Within the same scope, later-added layers in LayeredConfiguration have higher priority.
        // Since getConfig loads from start to end of searchList, we want higher priority storages LATER in the list.
        List<ConfigStorageLocation> searchListEntries = ctx.getSearchList().getEntries();
        Collections.sort(searchListEntries, (a, b)->
            {
            if (a.getScope() != b.getScope())
                {
                return b.getScope().ordinal()-a.getScope().ordinal(); // Higher scope first
                }

            // the same storage: keep the order its locations were added in (stable sort)
            String idA = a.getStorage().getProviderID();
            String idB = b.getStorage().getProviderID();
            if (java.util.Objects.equals(idA, idB)) return 0;

            // higher rank (StorageOrder: explicit list, category, storage ID) goes LATER in the search list
            return storageOrder.compare(idB, idA);
            });
        // locations added from now on (addSource(), factory hooks) are inserted at their rank, not at the end of
        // their scope, which used to rank them highest regardless of category and STORAGE_TYPE_PRIORITIES (MLIB-169, A)
        ctx.getSearchList().rankLaterInsertions(storageOrder);

        // debug output
        if (ctx.getSettings().getBoolean(ConfigFeature.QUIET) == Boolean.FALSE)
            {
            logger = ctx.getLogger();
            Set<String> instanceIDs = new TreeSet<>();
            for (ConfigStorageInstance instance : instances.instances())
                { instanceIDs.add(String.valueOf(instance.getInstanceID())); }
            logger.info("mConfig initialised, using logger "+logger.getServiceModuleName()
                    +", storages "+instanceIDs
                    +", formats "+new TreeSet<>(ctx.getConfigFormats().keySet()));
            // debug-dump the settings here @DEBUG during development
            logger.debug("settings");
            ctx.getSettings().forEach((key, value)->
                    logger.debug(String.format("\t%s\t%s\t: %s", key, value.getClass().getCanonicalName(), value)));
            logger.debug("we're on "+ctx.getSettings().getObject(ConfigFeature.CURRENT_PLATFORM_OS, OperatingSystem.class));
            logger.debug("config storage instances");
            for (ConfigStorageInstance instance : instances.instances())
                { logger.debug(String.format("\t%s\t%s", LogSafe.text(String.valueOf(instance.getInstanceID())), instance.getClass().getSimpleName())); }
            logger.debug("config formats");
            ctx.getConfigFormats().forEach((key, value)->
                    logger.debug(String.format("\t%s\t%s", key, value.getClass().getSimpleName())));
            logger.debug("search list");
            ctx.getSearchList().getEntries().forEach((value)->
                    logger.debug("\t"+value.toLocationString()));
            }

        // the modules' bootstrap schemas first: any schema of the application for the same name replaces them (MLIB-183)
        final ModuleBootstrapSchemas bootstrapSchemas = ctx.getBootstrapSchemas();
        bootstrapSchemas.register(ctx);

        // process discovered schemas
        try {
            for (ConfigSchemaProvider provider : ctx.getSchemaProviders())
                {
                Map<String, ConfigSchema> discovered = provider.discoverSchemas(ctx);
                discovered.forEach((name, schema) ->
                    {
                    bootstrapSchemas.noteReplacement(name, "found by "+provider.getClass().getSimpleName(), ctx);
                    ctx.getSchemaRepository().registerSchema(name, schema);
                    });
                }
        } catch (Error | Exception t) {
            // If the provider package or service loader fails, we continue without discovered schemas.
            if (logger != null) logger.debug("Discovery of schemas skipped or failed.");
        }

        // an application schema for a module's bootstrap configuration that the listing missed (MLIB-184)
        for (String owned : bootstrapSchemas.ownedNames())
            {
            schemaLookedUp.add(owned);
            ConfigSchema found = findSchemaByName(owned);
            if (found != null)
                {
                bootstrapSchemas.noteReplacement(owned, "found by name", ctx);
                ctx.getSchemaRepository().registerSchema(owned, found);
                }
            }

        // process manually provided schemas from settings
        Map<String, ConfigSchema> manualSchemas = (Map<String, ConfigSchema>) settings.getObject(ConfigFeature.CONFIG_SCHEMA_LIST, Map.class);
        if (manualSchemas != null)
            {
            manualSchemas.forEach((name, schema) ->
                {
                bootstrapSchemas.noteReplacement(name, "set by the application", ctx);
                ctx.getSchemaRepository().registerSchema(name, schema);
                });
            }

        return true;
        }

    @Override
    public void addConfigSchema(String configName, String jsonFormattedConfigSchema)
            throws ConfigCheckedException
        {
        if (closed)
            { throw new ConfigException("ConfigFactory was closed."); }
        Map<String, ConfigSchema> schemas = ConfigSchema.fromJSON(jsonFormattedConfigSchema, this.ctx);
        if ((configName == null) || (configName.isEmpty()))
            {
            schemas.forEach((name, schema) ->
                {
                ctx.getBootstrapSchemas().noteReplacement(name, "added by the application", ctx);
                ctx.getSchemaRepository().registerSchema(name, schema);
                });
            }
        else
            {
            // normal case where we expect a single schema.
            if (schemas.size() != 1)
                throw new ConfigCheckedException(new IllegalArgumentException("content must be exactly one schema for a given name"));
            String sanitizedName = ConfigNameSanitizer.sanitize(configName);
            ctx.getBootstrapSchemas().noteReplacement(sanitizedName, "added by the application", ctx);
            ctx.getSchemaRepository().registerSchema(sanitizedName, schemas.values().iterator().next());
            }
        return;
        }

    @Override
    public java.util.Set<ConfigDiscoveryInfo> listAvailableConfigurations()
        {
        if (closed)
            { throw new ConfigException("ConfigFactory was closed."); }
        java.util.Set<ConfigDiscoveryInfo> allConfigs = new java.util.HashSet<>();
        for (ConfigStorageLocation location : this.ctx.getSearchList().getEntries())
            {
            allConfigs.addAll(location.getStorage().listAvailableConfigurations(location));
            }
        return allConfigs;
        }

    @Override
    public List<ConfigLocation> getSearchList()
        {
        if (closed)
            { throw new ConfigException("ConfigFactory was closed."); }
        return Collections.unmodifiableList(this.ctx.getSearchList().getEntries());
        }

    /** {@inheritDoc} */
    @Override
    public ConfigEventList getEvents()
        {
        return this.events;
        }


    @Override
    public void close()
        {
        if (closed)
            {
            return;
            }
        
        List<Configuration> toClose = new ArrayList<>();
        instantiatedConfigs.values().forEach(v -> {
            Configuration config = v.get();
            if (config != null) {
                toClose.add(config);
            }
        });
        uncachedConfigs.forEach(v -> {
            Configuration config = v.get();
            if (config != null) {
                toClose.add(config);
            }
        });

        for (Configuration config : toClose)
            {
            try
                {
                config.close();
                }
            catch (Exception e)
                {
                if (logger != null) logger.warn("close() failed for config instance of "+config.getConfigName());
                }
            }
        instantiatedConfigs.clear();
        uncachedConfigs.clear();

        if (ctx.getSourceChangeChecker() != null)
            {
            ctx.getSourceChangeChecker().exit();
            }
        if (ctx.getSourceChangeNotifier() != null)
            {
            ctx.getSourceChangeNotifier().exit();
            }

        // every instance, default or added, the last created first; then the credentials in their specs are erased
        if (ctx != null && ctx.getStorageInstances() != null)
            {
            ctx.getStorageInstances().closeAll(logger);
            }

        this.closed = true;
        return;
        }

    private void closeQuietly(ConfigStorageInstance instance)
        {
        try
            {
            instance.close();
            }
        catch (RuntimeException e)
            {
            if (logger != null)
                { logger.warn("close() failed for storage instance "+LogSafe.text(String.valueOf(instance.getInstanceID()))); }
            }
        }

    @Override
    public void notifyConfigurationClosed(String sanitizedConfigName)
        {
        // an uncached instance of the same name may be the one closing; keep the cached one then.
        WeakReference<Configuration> ref = instantiatedConfigs.get(sanitizedConfigName);
        Configuration cached = (ref != null) ? ref.get() : null;
        if (isGoneOrClosed(cached))
            {
            instantiatedConfigs.remove(sanitizedConfigName);
            }
        uncachedConfigs.removeIf(v -> isGoneOrClosed(v.get()));
        }

    private static boolean isGoneOrClosed(Configuration config)
        {
        return (config == null) || ((config instanceof LayeredConfiguration) && ((LayeredConfiguration) config).isClosed());
        }

    /**
     * the registered schema of a configuration; if none is registered, the schema providers are asked once for it by
     * name (MLIB-184): a schema the listing missed, e.g. in a JAR without directory entries, is still found.
     */
    private ConfigSchema schemaFor(final String sanitizedConfigName)
        {
        ConfigSchema schema = ctx.getSchemaRepository().getSchema(sanitizedConfigName);
        if ((schema != NullConfigSchema.INSTANCE) || !schemaLookedUp.add(sanitizedConfigName))
            { return schema; }
        ConfigSchema found = findSchemaByName(sanitizedConfigName);
        if (found == null)
            { return schema; }
        ctx.getSchemaRepository().registerSchema(sanitizedConfigName, found);
        return found;
        }

    /** asks each schema provider for the schema of that name; the first answer wins. */
    private ConfigSchema findSchemaByName(final String sanitizedConfigName)
        {
        for (ConfigSchemaProvider provider : ctx.getSchemaProviders())
            {
            try
                {
                ConfigSchema found = provider.findSchema(sanitizedConfigName, ctx);
                if (found != null)
                    { return found; }
                }
            catch (RuntimeException | LinkageError e)
                {
                if (logger != null)
                    { logger.warn("schema lookup for "+LogSafe.text(sanitizedConfigName)+" failed in "+provider.getClass().getSimpleName()+": "+e.getClass().getSimpleName()); }
                }
            }
        return null;
        }

    /** {@inheritDoc} */
    @Override
    public Configuration getConfig(final String configName)
            throws ConfigException
        {
        // find associated schema
        final ConfigSchema schema = schemaFor(ConfigNameSanitizer.sanitize(configName));
        return this.getConfig(configName, schema);
        }


    /** {@inheritDoc} */
    @Override
    public Configuration getConfig(final String configName, final ConfigSchema configSchema)
            throws ConfigException
        {
        return this.getConfig(configName, configSchema, EnumSet.allOf(ConfigScope.class));
        }

    /** {@inheritDoc} */
    @Override
    public Configuration getConfigSpecial(final String configName, final EnumSet<ConfigScope> scopes, final Map<String, String> wanted)
            throws ConfigCheckedException
        {
        if (configName == null)
            throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID);
        if (closed)
            throw new ConfigException("ConfigFactory was closed.");
        String sanitizedConfigName = ConfigNameSanitizer.sanitize(configName);

        if (wanted.isEmpty()) return null;
        if (!wanted.containsKey("type")) return null;
        // only type this function currently supports is "blob".
        if (!wanted.get("type").equalsIgnoreCase("blob")) return null;

        // 2. prepare
        BlobConfiguration blobConfig = new BlobConfiguration(sanitizedConfigName, ctx, this, scopes);

        // 3. go through the search list. For each entry, check with the location's ConfigStorage whether the combination SearchListEntry + configName yields results.
        // this is for finding existing BLOBs.
        for (ConfigStorageLocation searchLocation : ctx.getSearchList().getEntries())
            {
            // filtered at collection, like getRestrictedConfig(): reads, writes and getSourceLocations() then agree.
            if (!scopes.contains(searchLocation.getScope()))
                continue; // skip the scopes which we don't want
            ConfigStorageInstance storage = searchLocation.getStorage();
            storage.updateBlobConfigurations(sanitizedConfigName, searchLocation, (BlobSink) blobConfig);
            }
        /*
        // 4. check whether an exception is wanted for empty configs
        if (throwExceptionOnEmptyConfigsFlag)
            {
            if (layeredCfg.isEmpty())
                throw new ConfigException(ConfigException.ConfigExceptionReason.NO_CONFIGURATION_FOUND);
            }
        // 5. keep an instance in a map for future lookup, and for future cleanup!
        instantiatedConfigs.put(sanitizedConfigName, layeredCfg);
         */
        // 6. return it.
        return new BlobConfigurationFacade(blobConfig);
        }

    /*
    the actual configuration finding.
     */
    private Configuration getConfig(String configName, ConfigSchema configSchema, EnumSet<ConfigScope> scopes)
        {
        if (configName == null)
            { throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID); }
        if (closed)
            { throw new ConfigException("ConfigFactory was closed."); }
        String sanitizedConfigName = ConfigNameSanitizer.sanitize(configName);

        // check our map whether we have this instantiated already, and return the same instance if we do.
        WeakReference<Configuration> ref = instantiatedConfigs.get(sanitizedConfigName);
        if (ref != null)
            {
            Configuration config = ref.get();
            if (config != null)
                {
                // the cached instance only serves callers asking for the same schema. A different schema gets a
                // separate, uncached instance; the shared one is never changed underneath its other users.
                ConfigSchema wanted = (configSchema != null) ? configSchema : NullConfigSchema.INSTANCE;
                if (config.getConfigSchema() == wanted)
                    {
                    return config;
                    }
                LayeredConfiguration separateCfg = loadConfiguration(sanitizedConfigName, configSchema);
                uncachedConfigs.add(new WeakReference<>(separateCfg));
                return separateCfg;
                }
            else
                {
                instantiatedConfigs.remove(sanitizedConfigName);
                }
            }

        LayeredConfiguration layeredCfg = loadConfiguration(sanitizedConfigName, configSchema);
        // 5. keep an instance in a map for future lookup, and for future cleanup!
        instantiatedConfigs.put(sanitizedConfigName, new WeakReference<>(layeredCfg));
        // 6. return it.
        return layeredCfg;
        }

    /**
     * {@inheritDoc}
     * An open instance with the registered schema is validated in place, so its "reported once" state is shared.
     * For a configuration not open yet, a temporary instance is read, validated and closed again.
     * So calling this will use a noticeable amount of memory temporarily. In environments with tight memory constraints
     * (e.g. embedded) this should be considered carefully.
     */
    @Override
    public List<ConfigEvent> validateAll()
        {
        if (closed)
            { throw new ConfigException("ConfigFactory was closed."); }
        List<ConfigEvent> rejected = new ArrayList<>();
        for (String name : new TreeSet<>(ctx.getSchemaRepository().getRegisteredNames()))
            {
            ConfigSchema schema = ctx.getSchemaRepository().getSchema(name);
            if (schema == null || schema.isNullSchema() || name.isEmpty())
                { continue; }
            String sanitizedName = ConfigNameSanitizer.sanitize(name);
            WeakReference<Configuration> ref = instantiatedConfigs.get(sanitizedName);
            Configuration open = (ref != null) ? ref.get() : null;
            if (!isGoneOrClosed(open) && open.getConfigSchema() == schema)
                {
                rejected.addAll(open.validate());
                continue;
                }
            LayeredConfiguration temporary = new LayeredConfiguration(sanitizedName, schema, ctx, this, false);
            try
                {
                for (ConfigStorageLocation location : ctx.getSearchList().getEntries())
                    {
                    ConfigStorageInstance storage = location.getStorage();
                    storage.updateConfigurationLayers(sanitizedName, location, temporary);
                    }
                rejected.addAll(temporary.validate());
                }
            finally
                {
                try
                    { temporary.close(); } // erases the layers it read
                catch (Exception e)
                    { logger.debug("validateAll: closing the temporary instance of "+LogSafe.text(sanitizedName)+" failed"); }
                }
            }
        return rejected;
        }

    private LayeredConfiguration loadConfiguration(String sanitizedConfigName, ConfigSchema configSchema)
        {
        LayeredConfiguration layeredCfg = new LayeredConfiguration(sanitizedConfigName, configSchema, ctx, this); // which is a facade to the LayeredConfiguration.
        // 3. go through the search list. For each entry, check with the location's ConfigStorage whether the combination SearchListEntry + configName yields results.
        List<ConfigStorageLocation> searchList = ctx.getSearchList().getEntries();

        for (ConfigStorageLocation location : searchList)
            {
            ConfigStorageInstance storage = location.getStorage();
            storage.updateConfigurationLayers(sanitizedConfigName, location, layeredCfg);
            }

        // 4. check whether an exception is wanted for empty configs
        if (throwExceptionOnEmptyConfigsFlag)
            {
            if (layeredCfg.isEmpty())
                throw new ConfigException(ConfigException.ConfigExceptionReason.NO_CONFIGURATION_FOUND);
            }
        return layeredCfg;
        }


    // Planned: explicit creation improvements (derive scope/format from scheme, return writable layer).

    /**
     * <p>createConfig.</p>
     *
     * @param configName   a {@link java.lang.String} object
     * @param scope        a {@link org.metabit.platform.support.config.ConfigScope} object
     * @param configSchema a {@link ConfigSchema} object
     * @return a {@link org.metabit.platform.support.config.Configuration} object
     *
     * @throws org.metabit.platform.support.config.ConfigCheckedException if any.
     */
    @Deprecated
    public Configuration createConfig(final String configName, final ConfigScope scope, final ConfigSchema configSchema)
            throws ConfigCheckedException
        {
        throw new ConfigCheckedException(new UnsupportedOperationException("not implemented yet"));
        }


    // --- BootstrapConfigContext implementation ---

    /** {@inheritDoc} */
    @Override
    public Configuration getRestrictedConfig(final String configName, final EnumSet<ConfigScope> scopes)
        {
        if (configName == null)
            { throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID); }
        if (closed)
            { throw new ConfigException("ConfigFactory was closed."); }
        String sanitizedConfigName = ConfigNameSanitizer.sanitize(configName);
        // a bootstrap snapshot: not tracked or closed by the factory, so it must not start change checking.
        // It gets the registered schema like getConfig(): the module's bootstrap schema gives its defaults, types and
        // SECRET markings (before MLIB-183 it was read without any schema).
        ConfigSchema schema = schemaFor(sanitizedConfigName);
        LayeredConfiguration layeredCfg = new LayeredConfiguration(sanitizedConfigName, schema, ctx, this, false);
        for (ConfigStorageLocation location : ctx.getSearchList().getEntries())
            {
            if (!scopes.contains(location.getScope()))
                continue;
            ConfigStorageInstance storage = location.getStorage();
            storage.updateConfigurationLayers(sanitizedConfigName, location, layeredCfg);
            }
        return layeredCfg;
        }

    /** {@inheritDoc} */
    @Override
    public ConfigLoggingInterface getLogger()
        {
        return this.logger;
        }

    // Planned extensions here.
}
//___EOF___
