package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.spi.ConfigEventBuilder;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.spi.ConfigEntryFactory;
import org.metabit.platform.support.config.spi.EventRecorder;
import org.metabit.platform.support.config.impl.entry.SpecifiedConfigEntryWrapper;
import org.metabit.platform.support.config.interfaces.ConfigEntrySpecification;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.spi.BasicSecretValue;
import org.metabit.platform.support.config.spi.SecretConfigEntry;
import org.metabit.platform.support.config.spi.SecretRedaction;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.schema.InvalidValueHandling;
import org.metabit.platform.support.config.schema.ValidationResult;
import org.metabit.platform.support.config.interfaces.*;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.schema.NullConfigEntrySpecification;
import org.metabit.platform.support.config.schema.NullConfigSchema;
import org.metabit.platform.support.config.source.core.DefaultLayer;

import java.io.Closeable;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * facade combining hierarchical configuration layers into a combined configuration view.
 * It is the primary Configuration implementation type for mConfig.
 * 
 * @version $Id: $Id
 */
public class LayeredConfiguration extends AbstractConfiguration implements LayeredConfigurationInterface
{
    final String                                configName; // the name this goes by
    ConfigSchema                                configSchema; // the schema the contents of this configuration are to be validated by
    final List<ConfigLayerInterface>            configs; // the actual config data. sorted list, sort on insertion.
    final SourceChangeNotifier                  changeNotifier;
    final SourceChangeChecker                   changeChecker;
    final         ConfigFactoryInternal         configFactory; // parent, producing this
    final         boolean                       bootstrapLookup; // untracked snapshot for a module's bootstrap, see getRestrictedConfig()
    final         ConfigLoggingInterface        logger; // logging
    private final ConfigFactoryInstanceContext  ctx;
    private final DefaultLayer                  defaultLayer; // permanent default
    private final ConfigEventList               events;
    private final boolean                       descriptionOnCreateFlag;
    private final boolean                       lenientBooleanFlag; // ConfigFeature.LENIENT_BOOLEAN_CONVERSION
    private final boolean                       exceptionOnInvalidFlag; // ConfigFeature.EXCEPTION_ON_INVALID_ENTRY
    private       boolean                       closed = false;
    private final Consumer<ConfigLocation>      internalUpdateListener;
    // rejected values already reported, per location: one report per (location, key) until that location changes (MLIB-172 D1).
    // A HashMap, because a layer's location may be null; guarded by itself.
    private final Map<ConfigLocation, Set<String>> reportedRejections = new HashMap<>();
    private final Consumer<ConfigLocation>      rejectionResetListener = this::forgetReportedRejections;
    private static final int MAX_REPORTED_VALUE_LENGTH = 200;

    /**
     * <p>Constructor for LayeredConfiguration.</p>
     *
     * @param sanitizedConfigName a {@link java.lang.String} object
     * @param configSchema a {@link ConfigSchema} object
     * @param ctx a {@link org.metabit.platform.support.config.impl.ConfigFactoryInstanceContext} object
     * @param configFactory the factory producing this configuration; null for detached use
     */
    public LayeredConfiguration(String sanitizedConfigName, final ConfigSchema configSchema,
                                ConfigFactoryInstanceContext ctx, ConfigFactoryInternal configFactory)
        {
        this(sanitizedConfigName, configSchema, ctx, configFactory, true);
        }

    /**
     * <p>Constructor for LayeredConfiguration.</p>
     *
     * @param sanitizedConfigName a {@link java.lang.String} object
     * @param configSchema a {@link ConfigSchema} object
     * @param ctx a {@link org.metabit.platform.support.config.impl.ConfigFactoryInstanceContext} object
     * @param configFactory the factory producing this configuration; null for detached use
     * @param trackChanges false for snapshot configurations nobody closes, such as bootstrap lookups:
     *                     no change checker thread, no subscription to factory-wide location updates.
     */
    LayeredConfiguration(String sanitizedConfigName, final ConfigSchema configSchema,
                         ConfigFactoryInstanceContext ctx, ConfigFactoryInternal configFactory, boolean trackChanges)
        {
        this.logger = ctx.getLogger();
        // this.events = new ConfigEventList();
        this.exceptionOnNullFlag = ctx.getSettings().getBoolean(ConfigFeature.EXCEPTION_ON_MISSING_ENTRY);
        this.descriptionOnCreateFlag = ctx.getSettings().getBoolean(ConfigFeature.DESCRIPTION_ON_CREATE);
        this.lenientBooleanFlag = ctx.getSettings().getBoolean(ConfigFeature.LENIENT_BOOLEAN_CONVERSION);
        this.exceptionOnInvalidFlag = ctx.getSettings().getBoolean(ConfigFeature.EXCEPTION_ON_INVALID_ENTRY);
        // this.writeCommentsFlag = ctx.getSettings().getBoolean(ConfigFeature.COMMENTS_WRITING);
        this.configName = sanitizedConfigName;
        this.defaultLayer = new DefaultLayer(ctx);
        this.configFactory = configFactory;
        this.bootstrapLookup = !trackChanges; // only bootstrap lookups go without change tracking

        if (configSchema != null)
            {
            this.configSchema = configSchema;
            // @CHECK: who calls the scheme.init() ?
            // init defaults, if possible - transfer scheme entries to default layer
            this.setConfigSchema(configSchema);
            }
        else
            {
            this.configSchema = NullConfigSchema.INSTANCE;
            }
        configs = new ArrayList<>();
        configs.add(defaultLayer);    // needs to go at the lowest priority.
        int maxEvents = ctx.getSettings().getInteger(ConfigFeature.EVENTS_MAX_CONFIGURATION);
        int dedupLimit = ctx.getSettings().getInteger(ConfigFeature.EVENTS_DEDUP_RECENT_LIMIT);
        this.events = new ConfigEventList(maxEvents, dedupLimit);
        this.changeNotifier = new SourceChangeNotifier(ctx);
        this.changeChecker = new SourceChangeChecker(ctx, changeNotifier, trackChanges);
        this.ctx = ctx;

        this.internalUpdateListener = this::handleInternalUpdate;
        if (trackChanges && configFactory != null && ctx.getSourceChangeNotifier() != null)
            {
            for (ConfigStorageLocation location : ctx.getSearchList().getEntries())
                {
                ctx.getSourceChangeNotifier().subscribeToConfigLocationUpdates(location, internalUpdateListener);
                }
            }

        return;
        }

    private void handleInternalUpdate(ConfigLocation location)
        {
        if (closed)
            {
            return;
            }
        logger.debug("LayeredConfiguration notified about update in location: " + location);
        forgetReportedRejections(location);
        synchronized (configs)
            {
            // 1. remove old layers from this location
            configs.removeIf(layer -> location.equals(layer.getLocation()));

            // 2. try to read new layers from this location. Notifications carry the storage-side location.
            if (location instanceof ConfigStorageLocation)
                {
                ConfigStorageLocation storageLocation = (ConfigStorageLocation) location;
                storageLocation.getStorage().updateConfigurationLayers(configName, storageLocation, this);
                }
            }
        }

    @Override
    public ConfigEventList getEvents()
        {
        return this.events;
        }

    /** {@inheritDoc} */
    @Override
    public void add(ConfigLayerInterface singleConfig, ConfigStorageLocation location)
        {
        checkClosed();
        synchronized(configs)
            {
            ConfigScope targetScope = location.getScope();
            if (targetScope != singleConfig.getScope())
                logger.warn("insertion of configuration with scope "+singleConfig.getScope()+" at scope "+targetScope);
            // they are to be added ordered by scope.
            // higher priority (more specific scope) = lower index, lower priority (more generic scope) = higher index.
            int indexToInsertAt = configs.size();
            for (int i = 0; i < configs.size(); i++)
                {
                if (singleConfig.getScope().ordinal() >= configs.get(i).getScope().ordinal())
                    {
                    indexToInsertAt = i;
                    break;
                    }
                }
            configs.add(indexToInsertAt, singleConfig);
            }
        // a (re-)read layer may carry other values: report its rejected values anew, also after in-place changes.
        forgetReportedRejections(singleConfig.getLocation());
        if (!bootstrapLookup && singleConfig.getLocation() != null)
            { changeNotifier.subscribeToConfigLocationUpdates(singleConfig.getLocation(), rejectionResetListener); }

        changeChecker.updateConfigList(configs);
        return;
        }

    /**
     * {@inheritDoc}
     * <p>
     * Returns the active {@link ConfigLocation} for each loaded configuration layer in this stack,
     * in layer order (from lowest priority default/product layers to highest priority override layers).
     *
     * @see #getLayers()
     * @see org.metabit.platform.support.config.ConfigFactory#getSearchList()
     */
    @Override
    public List<ConfigLocation> getSourceLocations()
        {
        checkClosed();
        // config locations, including default layer.
        synchronized(configs)
            {
            return configs.stream().map(ConfigLayerInterface::getLocation).collect(Collectors.toList());
            }
        }

    /**
     * Returns a snapshot list of all active in-memory configuration layers backing this configuration stack.
     * <p>
     * Layers are ordered in resolution sequence according to their scope and insertion order.
     *
     * @return a list of all current {@link ConfigLayerInterface} instances in this configuration stack.
     * @see #getSourceLocations()
     * @see org.metabit.platform.support.config.ConfigFactory#getSearchList()
     */
    @Override
    public List<ConfigLayerInterface> getLayers()
        {
        checkClosed();
        synchronized(configs)
            {
            return new ArrayList<>(configs);
            }
        }

    /**
     * {@inheritDoc}
     *
     * Closes this resource, relinquishing any underlying resources.
     * This method is invoked automatically on objects managed by the
     * {@code try}-with-resources statement.
     *
     * <p>While this interface method is declared to throw {@code
     * Exception}, implementers are <em>strongly</em> encouraged to
     * declare concrete implementations of the {@code close} method to
     * throw more specific exceptions, or to throw no exception at all
     * if the close operation cannot fail.
     *
     * <p> Cases where the close operation may fail require careful
     * attention by implementers. It is strongly advised to relinquish
     * the underlying resources and to internally <em>mark</em> the
     * resource as closed, prior to throwing the exception. The {@code
     * close} method is unlikely to be invoked more than once and so
     * this ensures that the resources are released in a timely manner.
     * Furthermore it reduces problems that could arise when the resource
     * wraps, or is wrapped, by another resource.
     *
     * <p><em>Implementers of this interface are also strongly advised
     * to not have the {@code close} method throw {@link
     * InterruptedException}.</em>
     * <p>
     * This exception interacts with a thread's interrupted status,
     * and runtime misbehavior is likely to occur if an {@code
     * InterruptedException} is {@linkplain Throwable#addSuppressed
     * suppressed}.
     * <p>
     * More generally, if it would cause problems for an
     * exception to be suppressed, the {@code AutoCloseable.close}
     * method should not throw it.
     *
     * <p>Note that unlike the {@link Closeable#close close}
     * method of {@link Closeable}, this {@code close} method
     * is <em>not</em> required to be idempotent.  In other words,
     * calling this {@code close} method more than once may have some
     * visible side effect, unlike {@code Closeable.close} which is
     * required to have no effect if called more than once.
     * <p>
     * However, implementers of this interface are strongly encouraged
     * to make their {@code close} methods idempotent.
     */
    @Override
    public void close()
            throws Exception
        {
        if (closed)
            {
            return;
            }
        flush();
        closed = true;

        if (configFactory != null)
            {
            configFactory.notifyConfigurationClosed(configName);
            }
        if (changeChecker != null)
            {
            changeChecker.exit();
            }
        if (ctx.getSourceChangeNotifier() != null)
            {
            ctx.getSourceChangeNotifier().unsubscribeFromUpdates(internalUpdateListener);
            }
        
        synchronized (configs)
            {
            for (ConfigLayerInterface layer : configs)
                {
                layer.erase();
                }
            configs.clear();
            }
        }

    /** {@inheritDoc} */
    @Override
    public boolean isClosed()
        {
        return closed;
        }

    private void checkClosed()
        {
        if (closed)
            {
            throw new IllegalStateException("Configuration " + configName + " is closed");
            }
        }

    /** {@inheritDoc} */
    @Override
    public int flush()
            throws ConfigCheckedException
        {
        checkClosed();
        int collectedNumberOfChangesFlushed = 0;

        // iterate through all layers, no matter the scope, and try to flush() each.
        for (ConfigLayerInterface configLayer : configs)
            {
            int flushed = configLayer.flush();

            if (flushed > 0)
                {
                collectedNumberOfChangesFlushed += flushed;
                logger.trace("flushed "+flushed+" entries from "+configLayer);
                }
            }

        return collectedNumberOfChangesFlushed;
        }

    /** {@inheritDoc} */
    @Override
    public boolean reload()
            throws ConfigCheckedException
        {
        checkClosed();
        return false;
        }

    @Override
    public ConfigFactoryInstanceContext getContext()
    {
        return ctx;
    }

    /**
     * try to find a writeable config at the given scope.
     * If not possible, then - depending on flags - try to create a new one.
     *
     * @param scope   scope to look in
     * @param fullKey key of the entry
     * @return a writable config entry, or null if not possible
     * @throws org.metabit.platform.support.config.ConfigCheckedException on errors worse than "not possible".
     */
    @Override
    public ConfigEntry getConfigEntryForWriting(ConfigScope scope, String fullKey)
            throws ConfigCheckedException
        {
        checkClosed();
        synchronized(configs)
            {
            // Priority 1: Update existing entry in the scope (highest priority writeable layer first)
            for (ConfigLayerInterface configLayer : configs)
                {
                if (configLayer.getScope() != scope)
                    { continue; }
                if (!configLayer.isWriteable())
                    { continue; }

                ConfigEntry entry = configLayer.getEntry(fullKey);
                if (entry != null)
                    { return entry; }
                }

            // Priority 2: Return first existing writeable layer in the scope (highest priority first)
            for (ConfigLayerInterface configLayer : configs)
                {
                if (configLayer.getScope() != scope)
                    { continue; }
                if (!configLayer.isWriteable())
                    { continue; }

                return configLayer.getEntry(fullKey); // May return null, but this layer is writeable for this key
                }

            // Priority 3: Create a new configuration layer instance if none exists
            try
                {
                ConfigLayerInterface newLayer = tryToCreateConfigLayer(this.configName, scope, this.configSchema);
                if (newLayer != null)
                    {
                    return newLayer.getEntry(fullKey);
                    }
                }
            catch (ConfigCheckedException e)
                {
                if (e.getReason() == ConfigCheckedException.ConfigExceptionReason.NOT_WRITEABLE)
                    {
                    return null;
                    }
                throw e;
                }
            }

        return null;
        }

    @Override
    public String getConfigName()
        { return this.configName; }

    /**
     * {@inheritDoc}
     *
     * iterate through the list from most specific to most generic layer.
     * try to find a config which provides us with an entry matching the requested key.
     */
    @Override
    public ConfigEntry getConfigEntryFromFullKey(final String fullKey, EnumSet<ConfigScope> scopes)
        {
        return resolve(fullKey, scopes).entry;
        }

    /**
     * {@inheritDoc}
     * A rejected value, with nothing valid in its place, gives {@code INVALID_VALUE} instead of {@code NO_MATCHING_ENTRY}.
     */
    @Override
    protected ConfigEntry getEntryWithExceptionCheck(String fullKey)
        {
        Resolution resolution = resolve(fullKey, EnumSet.allOf(ConfigScope.class));
        if (resolution.entry == null && exceptionOnNullFlag)
            {
            if (!resolution.rejections.isEmpty())
                { throw invalidValueException(fullKey, resolution.rejections, InvalidValueHandling.FALLBACK); }
            throw new ConfigException(ConfigException.ConfigExceptionReason.NO_MATCHING_ENTRY);
            }
        return resolution.entry;
        }

    /** a value one layer delivered and the schema rejected. */
    private static final class Rejection
        {
        final ConfigLayerInterface layer;
        final ConfigEntry          entry;
        final ValidationResult     result;

        Rejection(ConfigLayerInterface layer, ConfigEntry entry, ValidationResult result)
            {
            this.layer = layer;
            this.entry = entry;
            this.result = result;
            }
        }

    /** the outcome of a lookup: the entry used (or null), and the values rejected on the way. */
    private static final class Resolution
        {
        final ConfigEntry     entry;
        final List<Rejection> rejections;

        Resolution(ConfigEntry entry, List<Rejection> rejections)
            {
            this.entry = entry;
            this.rejections = (rejections == null) ? Collections.emptyList() : rejections;
            }
        }

    private InvalidValueHandling effectiveHandling(ConfigEntrySpecification spec)
        {
        InvalidValueHandling perEntry = spec.getOnInvalid();
        if (perEntry != null)
            { return perEntry; }
        return exceptionOnInvalidFlag ? InvalidValueHandling.FAIL : InvalidValueHandling.FALLBACK;
        }

    private ConfigEntrySpecification specificationFor(String fullKey)
        {
        ConfigEntrySpecification spec = configSchema.getSpecification(fullKey);
        // schema implementations predating the never-null contract
        return (spec == null) ? NullConfigEntrySpecification.INSTANCE : spec;
        }

    private ValidationResult check(String fullKey, ConfigEntry entry)
        {
        ValidationResult result = configSchema.validateConfigEntry(fullKey, entry);
        return (result == null) ? ValidationResult.VALID : result;
        }

    private Resolution resolve(final String fullKey, EnumSet<ConfigScope> scopes)
        {
        checkClosed();
        ConfigEntrySpecification spec = specificationFor(fullKey);
        if (scopes == null)
            { scopes = EnumSet.allOf(ConfigScope.class); }   // may be limited by feature settings in future.

        // check for changes (periodically)
        changeChecker.updateConfigList(configs);
        // checks occurring async in the background via SourceChangeChecker thread.
        // Synchronous check only if requested or if we are not using the background thread.
        long now = System.currentTimeMillis();
        if (changeChecker.considerCheck(now))
            { changeChecker.checkAndNotify(configs, changeNotifier); }

        // iterate through all config layers, starting with the most specific
        List<Rejection> rejections = null;
        InvalidValueHandling handling = effectiveHandling(spec);
        for (ConfigLayerInterface configLayer : configs)
            {
            if (scopes != null && !scopes.contains(configLayer.getScope()))
                { continue; } // skip scopes outside of... scope.

            ConfigEntry entry = configLayer.getEntry(fullKey, spec);

            // returns first valid entry found across config layers
            if (entry != null)
                {
                logger.trace(entry.getKey()+" found in ["+entry.getScope()+"] at location "+configLayer.getLocation().toLocationString());
                if (!(spec instanceof NullConfigEntrySpecification))
                    { entry = new SpecifiedConfigEntryWrapper(entry, spec); }

                // if there is no schema, then there is no check.
                ValidationResult result = check(fullKey, entry);
                if (!result.isValid())
                    {
                    if (rejections == null)
                        { rejections = new ArrayList<>(2); }
                    rejections.add(new Rejection(configLayer, entry, result));
                    if (handling == InvalidValueHandling.FAIL)
                        {
                        reportRejections(fullKey, rejections, null, handling);
                        throw invalidValueException(fullKey, rejections, handling);
                        }
                    continue; // FALLBACK: as if not set
                    }
                if (rejections != null)
                    { reportRejections(fullKey, rejections, configLayer, handling); }
                return new Resolution(entry, rejections);
                }
            }

        // if provided, the defaults exist as a layer, so they'll be checked before the list ends.
        if (rejections != null)
            { reportRejections(fullKey, rejections, null, handling); }
        return new Resolution(null, rejections);    // no valid entry found, at all.
        }

    /**
     * {@inheritDoc}
     * The steps mirror {@link #putGeneric(String, Object, ConfigEntryType, ConfigScope)}; step 3 mirrors
     * {@code tryToCreateConfigLayer()} without calling the storage.
     */
    @Override
    public ConfigLocation findWriteTarget(final String fullKey, final ConfigScope scope)
        {
        checkClosed();
        if (scope == null)
            { return null; }
        List<ConfigLayerInterface> layers = getLayers();
        // 1: the layer in that scope that holds the key (highest priority first)
        for (ConfigLayerInterface layer : layers)
            {
            if (layer.getScope() == scope && layer.isWriteable() && layer.getEntry(fullKey) != null)
                { return layer.getLocation(); }
            }
        // 2: the first writable layer in that scope
        for (ConfigLayerInterface layer : layers)
            {
            if (layer.getScope() == scope && layer.isWriteable())
                { return layer.getLocation(); }
            }
        // 3: the search location where a new layer would be created
        for (ConfigStorageLocation location : ctx.getSearchList().getEntries())
            {
            if (location.getScope() == scope && location.getStorage().isGenerallyWriteable())
                { return location; }
            }
        return null;
        }

    /** {@inheritDoc} */
    @Override
    public List<ConfigEntry> getEntryTrace(final String fullKey, final EnumSet<ConfigScope> scopes)
        {
        checkClosed();
        ConfigEntrySpecification spec = specificationFor(fullKey);
        EnumSet<ConfigScope> wanted = (scopes == null) ? EnumSet.allOf(ConfigScope.class) : scopes;
        List<ConfigEntry> trace = new ArrayList<>();
        for (ConfigLayerInterface layer : getLayers())
            {
            if (!wanted.contains(layer.getScope()))
                { continue; }
            ConfigEntry entry = layer.getEntry(fullKey, spec);
            if (entry == null)
                { continue; }
            // the same checks as resolve(), so the trace agrees with what the getters return
            ConfigEntry candidate = (spec instanceof NullConfigEntrySpecification) ? entry : new SpecifiedConfigEntryWrapper(entry, spec);
            ValidationResult result = check(fullKey, candidate);
            if (!result.isValid())
                { candidate = new SpecifiedConfigEntryWrapper(entry, spec, result); }
            trace.add(candidate);
            }
        return trace;
        }

    /**
     * {@inheritDoc}
     * Checks every key the schema defines and every key a layer holds, in all layers.
     */
    @Override
    public List<ConfigEvent> validate()
        {
        checkClosed();
        Set<String> keys = new TreeSet<>(configSchema.getEntryKeys());
        keys.addAll(getAllConfigurationKeysFlattened(EnumSet.allOf(ConfigScope.class)));
        List<ConfigLayerInterface> layers = getLayers();
        List<ConfigEvent> found = new ArrayList<>();
        for (String fullKey : keys)
            {
            ConfigEntrySpecification spec = specificationFor(fullKey);
            InvalidValueHandling handling = effectiveHandling(spec);
            List<Rejection> rejections = new ArrayList<>(1);
            ConfigLayerInterface usedLayer = null;
            for (ConfigLayerInterface layer : layers)
                {
                ConfigEntry entry = layer.getEntry(fullKey, spec);
                if (entry == null)
                    { continue; }
                if (!(spec instanceof NullConfigEntrySpecification))
                    { entry = new SpecifiedConfigEntryWrapper(entry, spec); }
                ValidationResult result = check(fullKey, entry);
                if (result.isValid())
                    {
                    usedLayer = layer;
                    break;
                    }
                rejections.add(new Rejection(layer, entry, result));
                if (handling == InvalidValueHandling.FAIL)
                    { break; } // reading the key would throw here; nothing below is used
                }
            for (Rejection rejection : rejections)
                { found.add(report(fullKey, rejection, usedLayer, handling)); }
            }
        return found;
        }

    private void reportRejections(String fullKey, List<Rejection> rejections, ConfigLayerInterface usedLayer, InvalidValueHandling handling)
        {
        for (Rejection rejection : rejections)
            { report(fullKey, rejection, usedLayer, handling); }
        }

    /**
     * build the event for one rejected value; log and record it if this (location, key) was not reported since the
     * location last changed.
     */
    private ConfigEvent report(String fullKey, Rejection rejection, ConfigLayerInterface usedLayer, InvalidValueHandling handling)
        {
        ConfigEvent event = buildRejectionEvent(fullKey, rejection, usedLayer, handling);
        boolean isNew;
        synchronized (reportedRejections)
            {
            isNew = reportedRejections.computeIfAbsent(rejection.layer.getLocation(), k -> new HashSet<>()).add(fullKey);
            }
        if (isNew)
            {
            logger.warn(event.getMessage());
            EventRecorder.record(event, this, ctx);
            }
        return event;
        }

    private void forgetReportedRejections(ConfigLocation location)
        {
        synchronized (reportedRejections)
            {
            reportedRejections.remove(location);
            }
        }

    private ConfigEvent buildRejectionEvent(String fullKey, Rejection rejection, ConfigLayerInterface usedLayer, InvalidValueHandling handling)
        {
        ValidationResult result = rejection.result;
        ConfigLocation location = rejection.layer.getLocation();
        ConfigScope scope = rejection.layer.getScope();

        String usedInstead;
        String usedInsteadLocation = null;
        String usedInsteadText;
        if (handling == InvalidValueHandling.FAIL)
            {
            usedInstead = "NONE";
            usedInsteadText = "ON_INVALID is FAIL, so reading the key fails";
            }
        else if (usedLayer == null)
            {
            usedInstead = "NONE";
            usedInsteadText = "no valid value remains";
            }
        else if (usedLayer == defaultLayer)
            {
            usedInstead = "DEFAULT";
            usedInsteadText = "the schema DEFAULT is used instead";
            }
        else
            {
            usedInstead = "LOWER_LAYER";
            usedInsteadLocation = locationText(usedLayer);
            usedInsteadText = "the value from ["+usedLayer.getScope()+"] "+usedInsteadLocation+" is used instead";
            }

        String value = valueText(rejection.entry);
        String message = "configuration \""+LogSafe.text(configName)+"\": the value of key \""+LogSafe.text(fullKey)
                +"\" in ["+scope+"] "+locationText(rejection.layer)+" is rejected ("+ruleText(result)+"), value "+value
                +"; "+usedInsteadText+".";

        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("reason", result.getReason().name());
        if (result.getRule() != null)
            { attributes.put("rule", result.getRule()); }
        attributes.put("value", value);
        attributes.put("usedInstead", usedInstead);
        if (usedInsteadLocation != null)
            { attributes.put("usedInsteadLocation", usedInsteadLocation); }
        attributes.put("onInvalid", handling.name());

        return ConfigEventBuilder.create()
                .severity(ConfigEvent.Severity.WARNING)
                .domain(ConfigEvent.Domain.VALIDATION)
                .kind(ConfigEvent.Kind.VALUE_REJECTED)
                .detailCode("VALUE_REJECTED_"+result.getReason().name())
                .message(message)
                .configName(configName)
                .keyPath(fullKey)
                .scope(scope)
                .location(location)
                .attributes(attributes)
                .remediation(ConfigEvent.Remediation.FIX_VALUE)
                .remediationMessage("Correct the value at the location named, so that it meets the schema, or remove it.")
                .build();
        }

    private ConfigException invalidValueException(String fullKey, List<Rejection> rejections, InvalidValueHandling handling)
        {
        StringBuilder sb = new StringBuilder();
        sb.append("the value of key \"").append(LogSafe.text(fullKey)).append("\" in configuration \"")
          .append(LogSafe.text(configName)).append("\" is rejected");
        String separator = " at ";
        for (Rejection rejection : rejections)
            {
            sb.append(separator).append('[').append(rejection.layer.getScope()).append("] ")
              .append(locationText(rejection.layer)).append(" (").append(ruleText(rejection.result)).append(')');
            separator = ", and at ";
            }
        sb.append((handling == InvalidValueHandling.FAIL)
                ? "; ON_INVALID is FAIL, so neither lower locations nor the DEFAULT are used"
                : "; no valid value remains");
        return new ConfigException(ConfigException.ConfigExceptionReason.INVALID_VALUE, sb.toString());
        }

    private static String locationText(ConfigLayerInterface layer)
        {
        ConfigLocation location = layer.getLocation();
        if (location == null)
            { return "(unknown location)"; }
        return LogSafe.text(location.toLocationString());
        }

    private static String ruleText(ValidationResult result)
        {
        String rule = result.getRule();
        return (rule == null) ? result.getReason().name() : result.getReason().name()+" "+LogSafe.text(rule);
        }

    /** the value for log, event and nothing else: masked if confidential, escaped, shortened. Never for exceptions. */
    private static String valueText(ConfigEntry entry)
        {
        if (SecretRedaction.isConfidential(entry))
            { return SecretRedaction.REDACTED; }
        String raw;
        try
            { raw = entry.getValueAsString(); }
        catch (ConfigCheckedException | RuntimeException e)
            { return "(not readable as text)"; }
        if (raw == null)
            { return "null"; }
        if (raw.length() > MAX_REPORTED_VALUE_LENGTH)
            { raw = raw.substring(0, MAX_REPORTED_VALUE_LENGTH)+"…"; }
        return "\""+LogSafe.text(raw)+"\"";
        }

    /**
     * {@inheritDoc}
     * With {@link ConfigFeature#LENIENT_BOOLEAN_CONVERSION}, as {@link Boolean#parseBoolean(String)} does.
     */
    @Override
    public Boolean getBoolean(String fullKey) throws ConfigException
        {
        if (!lenientBooleanFlag)
            { return super.getBoolean(fullKey); }
        String value = getString(fullKey);
        return (value == null) ? null : Boolean.parseBoolean(value);
        }

    /** {@inheritDoc} */
    @Override
    public void setConfigSchema(final ConfigSchema schema)
        {
        if (schema != null)
            {
            this.configSchema = schema;
            // Cleaning handled by schema impl (SCHEMA_RESETS_DEFAULTS flag)
            schema.transferDefaults(defaultLayer);    // defaultLayer exists by ... default.
            }
        else
            { this.configSchema = NullConfigSchema.INSTANCE; }
        return;
        }

    /** {@inheritDoc} */
    @Override
    public boolean isEmpty()
        {
        checkClosed();
        for (ConfigLayerInterface cfg : configs)
            {
            if (!cfg.isEmpty())
                { return false; }
            }
        return true;
        }


    /**
     * {@inheritDoc}
     *
     * is this writeable
     */
    @Override
    public boolean isWriteable()
        {
        checkClosed();
        // Runtime check: any existing writable layer?
        synchronized(configs)
            {
            for (ConfigLayerInterface configLayer : configs)
                {
                if (configLayer.isWriteable())
                    { return true; }
                }
            }
        // Potential to create writable layer
        for (ConfigStorageLocation location : ctx.getSearchList().getEntries())
            {
            if (location.getStorage().isGenerallyWriteable())
                { return true; }
            }
        return false;
        }

    /**
     * <p>tryToCreateConfigLayer.</p>
     *
     * @param configName           the name of the configuration
     * @param scopeToCreateLayerAt the scope to create the layer at
     * @param configSchema         the config scheme to apply, if any.
     * @return the instance of the created layer
     * @throws org.metabit.platform.support.config.ConfigCheckedException on failure to create any such layer
     */
    protected ConfigLayerInterface tryToCreateConfigLayer(String configName, ConfigScope scopeToCreateLayerAt, ConfigSchema configSchema)
            throws ConfigCheckedException
        {
        return tryToCreateConfigLayer(configName, scopeToCreateLayerAt, configSchema, false);
        }

    protected ConfigLayerInterface tryToCreateConfigLayer(String configName, ConfigScope scopeToCreateLayerAt, ConfigSchema configSchema, boolean strictTestMode)
            throws ConfigCheckedException
        {
        // Exact scope only; fallback scopes planned for future.
        /*
        we have tried the layers for existing configs already before going here.
        now that we are trying to create one.
        No need to look for existing layers here - we look for writeable storages.
         */
        for (ConfigStorageLocation location : ctx.getSearchList().getEntries())
            {
            if (location.getScope() != scopeToCreateLayerAt)
                continue; // skip the scopes which we don't want

            if (strictTestMode)
                {
                if (!location.getStorage().isPreferredTestLocation(location))
                    continue;
                }

            ConfigStorageInstance storage = location.getStorage();
            if (!storage.isGenerallyWriteable())
                {
                logger.debug("config creation: skipped non-writeable ["+storage.getProviderID()+"] "+storage.getInstanceID());
                continue; // skip
                }

            ConfigLayerInterface instance = storage.createConfigurationLayer(configName, location, configSchema, this);
            if (instance != null)
                {
                // check if the storage already added the instance to our list
                boolean alreadyAdded = false;
                for (ConfigLayerInterface existing : configs)
                    {
                    if (existing == instance)
                        {
                        alreadyAdded = true;
                        break;
                        }
                    }
                if (!alreadyAdded)
                    this.add(instance, location);
                return instance;
                }
            // else try next
            }
        // OK, we tried all existing storages.
        throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.NOT_WRITEABLE); // can't create any such config.
        }


    @Override
    public void putGeneric(String fullKey, Object value, ConfigEntryType type, ConfigScope scope) throws ConfigCheckedException
        {
        // Validate against scheme before any write attempt (only when a real spec exists).
        ConfigEntrySpecification spec = (configSchema != null) ? configSchema.getSpecification(fullKey) : null;
        if (spec != null && !(spec instanceof org.metabit.platform.support.config.schema.NullConfigEntrySpecification))
            {
            ConfigEntry entryToValidate = ConfigEntryFactory.createEntry(fullKey, value, type, this.configSchema, null);
            if (!spec.validateEntry(entryToValidate))
                {
                throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.INPUT_INVALID);
                }
            }

        // Special handling in TEST_MODE with explicit directories: prefer creating a new layer in the designated test dir
        boolean preferCreateInTestMode = false;
        try {
            ConfigFactorySettings settings = ctx.getSettings();
            preferCreateInTestMode = settings.getBoolean(org.metabit.platform.support.config.ConfigFeature.TEST_MODE)
                    && settings.isSet(org.metabit.platform.support.config.ConfigFeature.TESTMODE_DIRECTORIES);
        } catch (Throwable t) {
            // ignore, fallback to normal flow
        }
        if (preferCreateInTestMode)
            {
            // Try to create the config layer at the intended test location first.
            // If creation is not possible (e.g., directory missing and CREATE_MISSING_PATHS is false),
            // fail fast with NOT_WRITEABLE to avoid accidentally writing into default test resources.
            try
                {
                ConfigLayerInterface created = tryToCreateConfigLayer(this.configName, scope, this.configSchema, true);
                if (created != null)
                    {
                    // proceed to normal write flow which will now hit the just-created highest-priority layer
                    }
                }
            catch (ConfigCheckedException e)
                {
                if (e.getReason() == ConfigCheckedException.ConfigExceptionReason.NOT_WRITEABLE)
                    { throw e; }
                // other reasons fall through to normal flow
                }
            }

        // Priority 1: Update existing entry in the scope (highest priority writeable layer first)
        synchronized(configs)
            {
            for (ConfigLayerInterface configLayer : configs)
                {
                if (configLayer.getScope() != scope)
                    { continue; }
                if (!configLayer.isWriteable())
                    { continue; }

                ConfigEntry entry = configLayer.getEntry(fullKey);
                if (entry != null)
                    {
                    // Update: do not auto-add description on update
                    ConfigEntry updatedEntry = ConfigEntryFactory.createEntryInLayer(fullKey, value, type, this.configSchema, configLayer);
                    configLayer.writeEntry(updatedEntry);
                    return;
                    }
                }

            // Priority 2: Add to an existing writeable layer in the scope (highest priority first)
            for (ConfigLayerInterface configLayer : configs)
                {
                if (configLayer.getScope() != scope)
                    { continue; }
                if (!configLayer.isWriteable())
                    { continue; }

                createAndWriteEntry(configLayer, fullKey, value, type, spec);
                return;
                }
            }

        // Priority 3: Create a new configuration layer instance
        ConfigLayerInterface newLayer = null;
        try
            {
            newLayer = tryToCreateConfigLayer(this.configName, scope, this.configSchema);
            }
        catch (ConfigCheckedException e)
            {
            if (e.getReason() == ConfigCheckedException.ConfigExceptionReason.NOT_WRITEABLE)
                {
                ConfigEvent event = ConfigEventBuilder.create()
                        .severity(ConfigEvent.Severity.WARNING)
                        .domain(ConfigEvent.Domain.WRITE)
                        .kind(ConfigEvent.Kind.REFUSED_NOT_WRITEABLE)
                        .detailCode("WRITE_REFUSED_NOT_WRITEABLE")
                        .message("write refused: no writeable layer found for scope " + scope)
                        .configName(this.configName)
                        .keyPath(fullKey)
                        .scope(scope)
                        .remediation(ConfigEvent.Remediation.ADJUST_SCOPE)
                        .remediationMessage("Try writing to a different scope or check if the configuration storage is writeable.")
                        .build();
                EventRecorder.record(event, this, ctx);
                }
            throw e;
            }
        createAndWriteEntry(newLayer, fullKey, value, type, spec);
        }

    private void createAndWriteEntry(ConfigLayerInterface layer, String fullKey, Object value, ConfigEntryType type, ConfigEntrySpecification spec)
            throws ConfigCheckedException
        {
        ConfigEntry newEntry = ConfigEntryFactory.createEntryInLayer(fullKey, value, type, this.configSchema, layer);
        if (descriptionOnCreateFlag && spec != null)
            {
            String desc = null;
            try { desc = spec.getDescription(java.util.Locale.getDefault()); } catch (Throwable t) { desc = spec.getDescription(); }
            if (desc == null || desc.isEmpty()) { desc = spec.getDescription(); }
            if (desc != null && !desc.isEmpty())
                {
                String existingComment = newEntry.getComment();
                newEntry.setComment(mergeDescriptionBeforeComment(desc, existingComment));
                }
            }
        layer.writeEntry(newEntry);
        }


    @Override
    public SecretValue getSecret(String fullKey) throws ConfigException
        {
        Resolution resolution = resolve(fullKey, EnumSet.allOf(ConfigScope.class));
        ConfigEntry entry = resolution.entry;
        if (entry == null)
            {
            if (exceptionOnNullFlag)
                {
                if (!resolution.rejections.isEmpty())
                    { throw invalidValueException(fullKey, resolution.rejections, InvalidValueHandling.FALLBACK); }
                throw new ConfigException(ConfigException.ConfigExceptionReason.NO_CONFIGURATION_FOUND);
                }
            return null;
            }
        if (entry instanceof SecretConfigEntry)
            {
            return ((SecretConfigEntry) entry).getSecretValue();
            }
        if (entry.isSecret())
            {
            try
                {
                if (entry.getType() == ConfigEntryType.BYTES)
                    return new BasicSecretValue(entry.getValueAsBytes(), SecretType.PLAIN_TEXT);

                byte[] tmpBytes = entry.getValueAsString().getBytes(StandardCharsets.UTF_8);
                SecretValue secretValue = new BasicSecretValue(tmpBytes, SecretType.PLAIN_TEXT);
                java.util.Arrays.fill(tmpBytes, (byte) 0); // the constructor copied it
                return secretValue;
                }
            catch (ConfigCheckedException e)
                {
                throw new ConfigException(e);
                }
            }
        throw new ConfigException(ConfigException.ConfigExceptionReason.CONVERSION_FAILURE);
        }

    @Override
    public ConfigSchema getConfigSchema()
        {
        return configSchema;
        }


    @Override
    public ConfigCursor getConfigCursor()
        {
        checkClosed();
        return new ConfigCursorImpl(this);
        }

    @Override
    public Iterator<String> getEntryKeyTreeIterator()
        {
        return getAllConfigurationKeysFlattened(EnumSet.allOf(ConfigScope.class)).iterator();
        }

    private String mergeDescriptionBeforeComment(String description, String comment)
        {
        if (comment == null || comment.isEmpty())
            { return description; }
        if (description == null || description.isEmpty())
            { return comment; }
        // Avoid duplicate lines exactly matching either set
        java.util.LinkedHashSet<String> lines = new java.util.LinkedHashSet<>();
        for (String dline : description.split("\n", -1))
            { lines.add(dline); }
        for (String cline : comment.split("\n", -1))
            { lines.add(cline); }
        return String.join("\n", lines);
        }

    /**
     * Retrieves all configuration keys from all configuration layers,
     * combining them into a single set with keys flattened into a string format.
     * The method collects keys recursively from each configuration layer.
     *
     * @return a {@link Set} containing all flattened configuration keys
     *         across all configuration layers.
     */
    @Override
    public List<String> getListOfStrings(String fullKey)
            throws ConfigException
        {
        ConfigEntry entry = this.getConfigEntryFromFullKey(fullKey, EnumSet.allOf(ConfigScope.class));
        if (entry == null)
            {
            return null;
            }
        try
            {
            return entry.getValueAsStringList();
            }
        catch (ConfigCheckedException e)
            {
            throw new ConfigException(e);
            }
        }

    /**
     * Retrieves all configuration keys from all configuration layers,
     * combining them into a single set with keys flattened into a string format.
     * The method collects keys recursively from each configuration layer.
     *
     * @return a {@link Set} containing all flattened configuration keys
     *         across all configuration layers.
     */
    @Override
    public Set<String> getAllConfigurationKeysFlattened(EnumSet<ConfigScope> scopes)
        {
        checkClosed();
        Set<String> allKeys = new HashSet<>();
        synchronized(configs)
            {
            for (ConfigLayerInterface configLayer : configs)
                {
                if (scopes.contains(configLayer.getScope()))
                    collectKeysRecursive(configLayer, "", allKeys);
                }
            }
        return allKeys;
        }

    /**
     * Retrieves all configuration keys from all configuration layers,
     * along with their corresponding schema entries.
     *
     * @param scopes the scopes to retrieve keys from.
     * @return a {@link Map} with flattened keys as keys and their {@link ConfigEntrySpecification} as values.
     *         Values are never null: keys without a matching schema entry map to
     *         {@link org.metabit.platform.support.config.schema.NullConfigEntrySpecification#INSTANCE}.
     *         (Up to 0.8.14, such values could be null, or such keys could be missing.)
     */
    @Override
    public Map<String, ConfigEntrySpecification> getAllConfigurationKeysWithSchemasFlattened(EnumSet<ConfigScope> scopes)
        {
        checkClosed();
        Set<String> allKeys = getAllConfigurationKeysFlattened(scopes);
        Map<String, ConfigEntrySpecification> result = new HashMap<>();

        for (String key : allKeys)
            {
            ConfigEntrySpecification spec = configSchema.getSpecification(key);
            result.put(key, (spec != null) ? spec : NullConfigEntrySpecification.INSTANCE);
            }
        return result;
        }

    /* we may want to make something like this public: get all keys, to a set */
    private void collectKeysRecursive(ConfigLayerInterface layer, String prefix, Set<String> keys)
        {
        Iterator<String> layerKeys = layer.tryToGetKeyIterator();
        if (layerKeys != null)
            { layerKeys.forEachRemaining(keys::add); }
        }


    /**
     * get notified when the configuration changes.
     * Note: The scopes for which notifications are sent exclude RUNTIME by default.
     * You can set the scope filter globally with the parameter UPDATE_CHECK_SCOPES
     *
     * @param listener the listener to be executed upon an update.
     */
    public void subscribeToUpdates(Consumer<ConfigLocation> listener)
        {
        checkClosed();
        // Subscribe to all current layers
        synchronized(configs)
            {
            for (ConfigLayerInterface config : configs)
                { changeNotifier.subscribeToConfigLocationUpdates(config.getLocation(), listener); }
            }
        // Planned: subscribe to dynamically added layers
        }

    /**
     * subscribe to updates for individual entries
     *
     * @param fullKey  full key of the configuration entry to which receive update notifications for
     * @param listener the listener to be executed upon an update.
     */
    public void subscribeToUpdates(String fullKey, Consumer<ConfigLocation> listener)
        {
        checkClosed();
        changeNotifier.subscribeToEntryUpdates(fullKey, listener);
        }

    /**
     * Remove subscription for all updates where this listener might be called
     *
     * @param listener listener to unsubscribe.
     */
    public void unsubscribeFromUpdates(Consumer<ConfigLocation> listener)
        {
        checkClosed();
        changeNotifier.unsubscribeFromUpdates(listener);
        }

    @Override
    public boolean isBootstrapLookup()
        {
        return bootstrapLookup;
        }
}

//___EOF___
