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
import org.metabit.platform.support.config.source.core.InMemoryLayerStorage;

import java.io.Closeable;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * facade combining hierarchical configuration layers into a combined configuration view.
 * It is the primary Configuration implementation type for mConfig.
 */
public class LayeredConfiguration extends AbstractConfiguration implements LayeredConfigurationInterface
{
    final String                                configName; // the name this goes by
    ConfigSchema                                configSchema; // the schema the contents of this configuration are to be validated by
    final List<ConfigLayerInterface>            configs; // the actual config data. sorted list, sort on insertion.
    // the location each layer was added with (guarded by configs): gives its rank, and finds it when its location changes
    private final Map<ConfigLayerInterface, ConfigStorageLocation> addedFrom = new IdentityHashMap<>();
    private final SourceChangeChecker           changeChecker; // the factory's; null if this is not tracked
    // subscribers (since 0.9.1 held here, not per layer location, so layers appearing later notify them too)
    private final Set<Consumer<ConfigLocation>>              locationSubscribers = new CopyOnWriteArraySet<>();
    private final Map<String, Set<Consumer<ConfigLocation>>> entrySubscribers    = new ConcurrentHashMap<>();
    private       ChangeDigests                 digests; // what the layers held when subscribers were last told; null without subscribers (guarded by configs)
    private       List<ConfigLayerInterface>    addedDuringUpdate; // layers add()ed while a location is read anew (guarded by configs)
    final         ConfigFactoryInternal        configFactory; // parent, producing this
    final         boolean                       bootstrapLookup; // untracked snapshot for a module's bootstrap, see getRestrictedConfig()
    final         ConfigLoggingInterface        logger; // logging
    private final ConfigFactoryInstanceContext  ctx;
    private final DefaultLayer                  defaultLayer; // permanent default
    private final ConfigEventList               events;
    private final boolean                       descriptionOnCreateFlag;
    private final boolean                       lenientBooleanFlag; // ConfigFeature.LENIENT_BOOLEAN_CONVERSION
    private final boolean                       exceptionOnInvalidFlag; // ConfigFeature.EXCEPTION_ON_INVALID_ENTRY
    private final boolean                       strictSchemaFlag; // ConfigFeature.SCHEMA_STRICT_MODE
    private       boolean                       closed = false;
    private final Consumer<ConfigLocation>      internalUpdateListener;
    // rejected values already reported, per location: one report per (location, key) until that location changes (MLIB-172 D1).
    // A HashMap, because a layer's location may be null; guarded by itself.
    private final Map<ConfigLocation, Set<String>> reportedRejections = new HashMap<>();
    private static final int MAX_REPORTED_VALUE_LENGTH = 200;

    /**
     * @param configFactory the factory producing this configuration; null for detached use
     */
    public LayeredConfiguration(String sanitizedConfigName, final ConfigSchema configSchema,
                                ConfigFactoryInstanceContext ctx, ConfigFactoryInternal configFactory)
        {
        this(sanitizedConfigName, configSchema, ctx, configFactory, true);
        }

    /**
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
        this.strictSchemaFlag = ctx.getSettings().getBoolean(ConfigFeature.SCHEMA_STRICT_MODE);
        // this.writeCommentsFlag = ctx.getSettings().getBoolean(ConfigFeature.COMMENTS_WRITING);
        this.configName = sanitizedConfigName;
        this.defaultLayer = new DefaultLayer(ctx, sanitizedConfigName);
        this.configFactory = configFactory;
        this.bootstrapLookup = !trackChanges; // only bootstrap lookups go without change tracking

        if (configSchema != null)
            {
            this.configSchema = configSchema;
            // transfer the schema's defaults to the default layer
            this.setConfigSchema(configSchema);
            }
        else
            {
            this.configSchema = NullConfigSchema.INSTANCE;
            }
        configs = new CopyOnWriteArrayList<>(); // reads take no lock; changed rarely, under the lock on it (since 0.9.1)
        configs.add(defaultLayer);    // needs to go at the lowest priority.
        int maxEvents = ctx.getSettings().getInteger(ConfigFeature.EVENTS_MAX_CONFIGURATION);
        int dedupLimit = ctx.getSettings().getInteger(ConfigFeature.EVENTS_DEDUP_RECENT_LIMIT);
        this.events = new ConfigEventList(maxEvents, dedupLimit);
        this.ctx = ctx;

        this.internalUpdateListener = this::locationChanged;
        boolean tracked = trackChanges && (configFactory != null) && (ctx.getSourceChangeNotifier() != null);
        this.changeChecker = tracked ? ctx.getSourceChangeChecker() : null;
        if (tracked)
            {
            for (ConfigStorageLocation location : ctx.getSearchList().getEntries())
                {
                ctx.getSourceChangeNotifier().subscribeToConfigLocationUpdates(location, internalUpdateListener);
                }
            if (changeChecker != null)
                { changeChecker.watch(this); }
            }

        return;
        }

    /**
     * a location changed: read its layers anew, then tell the subscribers what changed. Called by the factory's change
     * distribution, whether a storage reported the change itself or the change checker found it.
     *
     * @param location the changed location; the search location a layer was found through, or the layer's own
     */
    void locationChanged(ConfigLocation location)
        {
        if (closed)
            {
            return;
            }
        logger.debug("LayeredConfiguration notified about update in location: " + location);
        forgetReportedRejections(location);
        List<ChangeDigests.Change> changes = Collections.emptyList();
        synchronized (configs)
            {
            // 1. the layers from this location. A notification names the search location (a directory, for example),
            //    the layers carry their own (a file): match both, or the old layers would stay.
            List<ConfigLayerInterface> old = new ArrayList<>();
            for (ConfigLayerInterface layer : configs)
                {
                if (location.equals(layer.getLocation()) || location.equals(addedFrom.get(layer)))
                    { old.add(layer); }
                }
            List<ChangeDigests.LayerDigest> before = (digests == null) ? null : digests.release(old);

            // 2. read the location anew. add() puts the new layers above the old ones from the same location, so a read
            //    meanwhile (reads take no lock) finds the old values, never none; a slow or failing remote read included.
            List<ConfigLayerInterface> added = new ArrayList<>();
            addedDuringUpdate = added;
            try
                {
                if (location instanceof ConfigStorageLocation)
                    {
                    ConfigStorageLocation storageLocation = (ConfigStorageLocation) location;
                    storageLocation.getStorage().updateConfigurationLayers(configName, storageLocation, this);
                    }
                }
            catch (RuntimeException e)
                {
                // a storage that failed without handling it, or close() meanwhile. Nothing new: the old layers stay,
                // as they were; otherwise what did arrive replaces them, as below.
                logger.warn("reading "+LogSafe.text(location.toLocationString())+" anew failed: "+e.getClass().getName());
                if (added.isEmpty())
                    {
                    if (digests != null)
                        {
                        for (ConfigLayerInterface layer : old)
                            { digests.capture(layer, entrySubscribers.keySet()); }
                        }
                    return;
                    }
                }
            finally
                {
                addedDuringUpdate = null;
                }

            // 3. then the old layers go; one the storage handed out again (the in-memory storage does) stays
            for (ConfigLayerInterface layer : old)
                {
                if (indexOfIdentical(added, layer) < 0)
                    {
                    configs.removeIf(l->l == layer);
                    addedFrom.remove(layer);
                    }
                }

            // 4. compare with what the replaced layers held (add() captured the new ones)
            if (digests != null)
                { changes = digests.compare(before, added); }
            }
        tellSubscribers(changes);
        }

    /** tell the subscribers about changes, on the factory's notification pool; outside any lock. */
    private void tellSubscribers(List<ChangeDigests.Change> changes)
        {
        for (ChangeDigests.Change change : changes)
            {
            for (Consumer<ConfigLocation> subscriber : locationSubscribers)
                { callSubscriber(subscriber, change.location); }
            for (String key : change.keys)
                {
                Set<Consumer<ConfigLocation>> subscribers = entrySubscribers.get(key);
                if (subscribers != null)
                    {
                    for (Consumer<ConfigLocation> subscriber : subscribers)
                        { callSubscriber(subscriber, change.location); }
                    }
                }
            }
        }

    private void callSubscriber(Consumer<ConfigLocation> subscriber, ConfigLocation location)
        {
        Runnable call = ()->
            {
            try
                { subscriber.accept(location); }
            catch (RuntimeException e)
                { logger.warn("update subscriber of configuration "+configName+" failed: "+e.getClass().getName()); }
            };
        SourceChangeNotifier notifier = ctx.getSourceChangeNotifier();
        if (notifier == null)
            { call.run(); return; } // a context made by hand (tests): no pool
        try
            { notifier.dispatch(call); }
        catch (java.util.concurrent.RejectedExecutionException e)
            { /* the factory is closing: nobody to tell any more */ }
        }

    /** @return the position of that very layer object in the list, or -1 (layers are compared as objects, not by equals) */
    private static int indexOfIdentical(List<ConfigLayerInterface> layers, ConfigLayerInterface layer)
        {
        for (int i = 0; i < layers.size(); i++)
            {
            if (layers.get(i) == layer)
                { return i; }
            }
        return -1;
        }

    /** @return the layers as they are now, most specific first; for the change checker */
    List<ConfigLayerInterface> layersSnapshot()
        { return new ArrayList<>(configs); } // a copy-on-write list: no lock, so a slow re-read elsewhere never blocks this

    @Override
    public ConfigEventList getEvents()
        {
        return this.events;
        }

    @Override
    public void add(ConfigLayerInterface singleConfig, ConfigStorageLocation location)
        {
        checkClosed();
        ChangeDigests.Change appeared = null;
        synchronized(configs)
            {
            ConfigScope targetScope = location.getScope();
            if (targetScope != singleConfig.getScope())
                logger.warn("insertion of configuration with scope "+singleConfig.getScope()+" at scope "+targetScope);
            // ordered by scope: higher priority (more specific scope) = lower index.
            // Within a scope, by the position of the location in the search list, so a layer created or read anew while
            // the program runs ranks as it will after a restart (MLIB-191). Layers from the same location: the one
            // added later ranks higher, as when they are read at start-up.
            int ordinal = singleConfig.getScope().ordinal();
            int position = ctx.getSearchList().positionOf(location);
            if (indexOfIdentical(configs, singleConfig) < 0) // a layer handed out again keeps its place (since 0.9.1)
                {
                int indexToInsertAt = configs.size();
                for (int i = 0; i < configs.size(); i++)
                    {
                    ConfigLayerInterface existing = configs.get(i);
                    int existingOrdinal = existing.getScope().ordinal();
                    if (ordinal > existingOrdinal)
                        {
                        indexToInsertAt = i;
                        break;
                        }
                    if ((ordinal == existingOrdinal) && ((position < 0) || (rankPosition(existing) <= position)))
                        {
                        indexToInsertAt = i;
                        break;
                        }
                    }
                configs.add(indexToInsertAt, singleConfig);
                }
            addedFrom.put(singleConfig, location);
            if (digests != null)
                {
                digests.capture(singleConfig, entrySubscribers.keySet());
                if (addedDuringUpdate == null) // a layer appearing on its own (put() creating a file): a change
                    { appeared = digests.appeared(singleConfig); }
                }
            if (addedDuringUpdate != null)
                { addedDuringUpdate.add(singleConfig); }
            }
        // a (re-)read layer may carry other values: report its rejected values anew, also after in-place changes.
        forgetReportedRejections(singleConfig.getLocation());
        if (appeared != null)
            { tellSubscribers(Collections.singletonList(appeared)); }
        }

    /** test mode with explicit test directories: put() creates new layers in those only (and findWriteTarget() says so) */
    private boolean createsInTestDirectoriesOnly()
        {
        try
            {
            ConfigFactorySettings settings = ctx.getSettings();
            return settings.getBoolean(ConfigFeature.TEST_MODE) && settings.isSet(ConfigFeature.TESTMODE_DIRECTORIES);
            }
        catch (Throwable t)
            { return false; } // fall back to the normal flow
        }

    /**
     * the rank of a layer within its scope, for {@link #add}: the position of its location in the search list. The
     * defaults rank lowest; a layer whose location is not listed ranks highest, as it was put in front when added.
     * Call with the lock on {@code configs} held.
     */
    private int rankPosition(ConfigLayerInterface layer)
        {
        if (layer == defaultLayer)
            { return Integer.MIN_VALUE; }
        int position = ctx.getSearchList().positionOf(addedFrom.get(layer));
        return (position < 0) ? Integer.MAX_VALUE : position;
        }

    /**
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
            changeChecker.unwatch(this);
            }
        locationSubscribers.clear();
        entrySubscribers.clear();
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
            addedFrom.clear();
            digests = null;
            }
        }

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
        boolean testDirectoriesOnly = writesOnlyToTestDirectories(scope);
        synchronized(configs)
            {
            // Priority 1: Update existing entry in the scope (highest priority writeable layer first)
            for (ConfigLayerInterface configLayer : configs)
                {
                if (configLayer.getScope() != scope)
                    { continue; }
                if (!isWriteTarget(configLayer, testDirectoriesOnly))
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
                if (!isWriteTarget(configLayer, testDirectoriesOnly))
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
     * iterate through the list from most specific to most generic layer.
     * try to find a config which provides us with an entry matching the requested key.
     */
    @Override
    public ConfigEntry getConfigEntryFromFullKey(final String fullKey, EnumSet<ConfigScope> scopes)
        {
        return resolve(fullKey, scopes).entry;
        }

    /**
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

    /**
     * the schema check of a value, on every read path. With SCHEMA_STRICT_MODE, a key the schema does not declare is
     * rejected; a configuration without a schema is not affected (since 0.9.1: the setting belongs to the factory, so
     * it is applied here, for every kind of schema; before, it had no effect).
     */
    private ValidationResult check(String fullKey, ConfigEntry entry)
        {
        if (isUndeclaredInStrictMode(fullKey))
            { return ValidationResult.invalid(ValidationResult.Reason.UNDEFINED_KEY, null); }
        ValidationResult result = configSchema.validateConfigEntry(fullKey, entry);
        return (result == null) ? ValidationResult.VALID : result;
        }

    private boolean isUndeclaredInStrictMode(String fullKey)
        {
        return strictSchemaFlag && !configSchema.isNullSchema()
                && (specificationFor(fullKey) instanceof NullConfigEntrySpecification);
        }

    private Resolution resolve(final String fullKey, EnumSet<ConfigScope> scopes)
        {
        checkClosed();
        ConfigEntrySpecification spec = specificationFor(fullKey);
        if (scopes == null)
            { scopes = EnumSet.allOf(ConfigScope.class); }   // may be limited by feature settings in future.

        // changes are checked in the background; without a background thread (UPDATE_CHECK_FREQUENCY_MS 0), here
        if (changeChecker != null)
            { changeChecker.checkIfDue(this); }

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
                    { entry = SpecifiedConfigEntryWrapper.of(entry, spec); }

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
        boolean testDirectoriesOnly = writesOnlyToTestDirectories(scope);
        // 1: the layer in that scope that holds the key (highest priority first)
        for (ConfigLayerInterface layer : layers)
            {
            if (layer.getScope() == scope && isWriteTarget(layer, testDirectoriesOnly) && layer.getEntry(fullKey) != null)
                { return layer.getLocation(); }
            }
        // 2: the first writable layer in that scope
        for (ConfigLayerInterface layer : layers)
            {
            if (layer.getScope() == scope && isWriteTarget(layer, testDirectoriesOnly))
                { return layer.getLocation(); }
            }
        // 3: the search location where a new layer would be created, in the order put() tries them; in test mode with
        //    test directories, only those, as put() creates there first
        for (ConfigStorageLocation location : creationCandidates(scope, createsInTestDirectoriesOnly()))
            {
            if (location.getStorage().isGenerallyWriteable() && location.isWriteable())
                { return location; }
            }
        return null;
        }

    /**
     * The search locations of a scope in the order a new layer is tried there (MLIB-191): the storages' preferred
     * creation locations first, then the others; each group highest-ranked first, as steps 1 and 2 of a write go.
     * Before 0.9.1 the order was lowest-ranked first, which put new files into legacy locations such as /etc/<app>.
     *
     * @param scope           the scope written to
     * @param testLocationsOnly only locations the storages prefer in test mode
     */
    private List<ConfigStorageLocation> creationCandidates(ConfigScope scope, boolean testLocationsOnly)
        {
        List<ConfigStorageLocation> preferred = new ArrayList<>();
        List<ConfigStorageLocation> others = new ArrayList<>();
        for (ConfigStorageLocation location : ctx.getSearchList().getEntries())
            {
            if (location.getScope() != scope)
                { continue; }
            if (testLocationsOnly && !location.getStorage().isPreferredTestLocation(location))
                { continue; }
            if (location.getStorage().isPreferredCreationLocation(location))
                { preferred.add(0, location); } // within a scope, a later entry ranks higher
            else
                { others.add(0, location); }
            }
        preferred.addAll(others);
        return preferred;
        }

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
            ConfigEntry candidate = (spec instanceof NullConfigEntrySpecification) ? entry : SpecifiedConfigEntryWrapper.of(entry, spec);
            ValidationResult result = check(fullKey, candidate);
            if (!result.isValid())
                { candidate = SpecifiedConfigEntryWrapper.of(entry, spec, result); }
            trace.add(candidate);
            }
        return trace;
        }

    /**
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
                    { entry = SpecifiedConfigEntryWrapper.of(entry, spec); }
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

    @Override
    public void setConfigSchema(final ConfigSchema schema)
        {
        // a replaced or removed schema takes its defaults along (since 0.9.1; SCHEMA_RESETS_DEFAULTS had no effect)
        defaultLayer.clear();
        if (schema != null)
            {
            this.configSchema = schema;
            schema.transferDefaults(defaultLayer);    // defaultLayer exists by ... default.
            }
        else
            { this.configSchema = NullConfigSchema.INSTANCE; }
        return;
        }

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
                if (isWriteTarget(configLayer))
                    { return true; }
                }
            }
        // Potential to create writable layer
        for (ConfigStorageLocation location : ctx.getSearchList().getEntries())
            {
            if (location.getStorage().isGenerallyWriteable() && location.isWriteable())
                { return true; }
            }
        return false;
        }

    /**
     * The one rule for writing into an existing layer: its format can write the content back, and its location may be
     * written to (read-only marks, storage). Formats report only the first part (MLIB-197).
     */
    private static boolean isWriteTarget(final ConfigLayerInterface layer)
        {
        if (!layer.isWriteable())
            { return false; }
        ConfigLocation location = layer.getLocation();
        return (location != null) && location.isWriteable();
        }

    /**
     * {@link #isWriteTarget(ConfigLayerInterface)}, and in test mode with explicit test directories for the scope,
     * only a layer from one of those: a developer who names test directories wants writes to land there, never in a
     * bundled test file of the source tree (MLIB-191). Scopes without explicit test directories are not restricted,
     * so a directory the test adds as a source stays writable.
     *
     * @param testDirectoriesOnly the result of {@link #writesOnlyToTestDirectories(ConfigScope)} for the scope
     */
    private boolean isWriteTarget(final ConfigLayerInterface layer, final boolean testDirectoriesOnly)
        {
        if (!isWriteTarget(layer))
            { return false; }
        if (!testDirectoriesOnly)
            { return true; }
        ConfigStorageLocation addedWith;
        synchronized(configs)
            { addedWith = addedFrom.get(layer); }
        return isExplicitTestDirectory(addedWith);
        }

    /** @return true if a layer of the scope can be written to and was found through a location storages prefer in test mode */
    private boolean hasTestLocationWriteTarget(final ConfigScope scope)
        {
        synchronized(configs)
            {
            for (ConfigLayerInterface layer : configs)
                {
                ConfigStorageLocation addedWith = addedFrom.get(layer);
                if ((layer.getScope() == scope) && isWriteTarget(layer) && (addedWith != null)
                        && addedWith.getStorage().isPreferredTestLocation(addedWith))
                    { return true; }
                }
            }
        return false;
        }

    /** test mode with explicit test directories, and one of them is for this scope */
    private boolean writesOnlyToTestDirectories(final ConfigScope scope)
        {
        if (!createsInTestDirectoriesOnly())
            { return false; }
        for (ConfigStorageLocation location : ctx.getSearchList().getEntries())
            {
            if ((location.getScope() == scope) && isExplicitTestDirectory(location))
                { return true; }
            }
        return false;
        }

    /** a test directory the developer named; in-memory storage also counts as a test location, but is not one */
    private static boolean isExplicitTestDirectory(final ConfigStorageLocation location)
        {
        return (location != null) && !(location.getStorage() instanceof InMemoryLayerStorage)
                && location.getStorage().isPreferredTestLocation(location);
        }

    /**
     * @param configName           the name of the configuration
     * @param scopeToCreateLayerAt the scope to create the layer at
     * @param configSchema         the config schema to apply, if any.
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
        for (ConfigStorageLocation location : creationCandidates(scopeToCreateLayerAt, strictTestMode))
            {
            ConfigStorageInstance storage = location.getStorage();
            if (!storage.isGenerallyWriteable())
                {
                logger.debug("config creation: skipped non-writeable ["+storage.getProviderID()+"] "+storage.getInstanceID());
                continue; // skip
                }
            if (!location.isWriteable())
                {
                logger.debug("config creation: skipped read-only location "+LogSafe.text(location.toLocationString()));
                continue; // marked read-only by its storage (since 0.9.1)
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


    /**
     * the locations of a scope that were not written to for a stated reason (keyed by a fact that is not STABLE, in
     * shared storage; MLIB-158), for the refusal message.
     *
     * @return "; not written to: location (reason), ..." or an empty string
     */
    private String skippedWriteLocations(final ConfigScope scope)
        {
        StringBuilder sb = new StringBuilder();
        for (ConfigStorageLocation location : ctx.getSearchList().getEntries())
            {
            if ((location.getScope() != scope) || !(location instanceof ConfigLocationImpl))
                { continue; }
            String reason = ((ConfigLocationImpl) location).readOnlyReason();
            if (reason != null)
                { sb.append(sb.length() == 0 ? "; not written to: " : ", ").append(LogSafe.text(location.toLocationString())).append(" (").append(reason).append(')'); }
            }
        return sb.toString();
        }

    @Override
    public ConfigWriteResult putGeneric(String fullKey, Object value, ConfigEntryType type, ConfigScope scope) throws ConfigCheckedException
        {
        // the layers before the write, to tell whether the one written to was created for it (also in test mode)
        Set<ConfigLayerInterface> layersBefore = Collections.newSetFromMap(new IdentityHashMap<>());
        layersBefore.addAll(getLayers());

        // a key the schema does not declare is not written in strict mode: no read would return it
        if (isUndeclaredInStrictMode(fullKey))
            { throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.INPUT_INVALID); }
        // Validate against schema before any write attempt (only when a real spec exists).
        ConfigEntrySpecification spec = (configSchema != null) ? configSchema.getSpecification(fullKey) : null;
        if (spec != null && !(spec instanceof org.metabit.platform.support.config.schema.NullConfigEntrySpecification))
            {
            ConfigEntry entryToValidate = ConfigEntryFactory.createEntry(fullKey, value, type, this.configSchema, null);
            boolean valid;
            try
                { valid = spec.validateEntry(entryToValidate); }
            finally
                {
                // a secret entry holds its own copy of the value: wipe it, the entry is thrown away
                if (entryToValidate instanceof org.metabit.platform.support.config.spi.SecretConfigEntryLeaf)
                    {
                    org.metabit.platform.support.config.interfaces.SecretValue copy = ((org.metabit.platform.support.config.spi.SecretConfigEntryLeaf) entryToValidate).getSecretValue();
                    if (copy != null && copy != value)
                        { copy.erase(); }
                    }
                }
            if (!valid)
                {
                throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.INPUT_INVALID);
                }
            }

        // Special handling in TEST_MODE with explicit directories: prefer creating a new layer in the designated test dir,
        // once; before 0.9.1 every write created one more, each hiding the ones below and the storage keeping only the last
        if (createsInTestDirectoriesOnly() && !hasTestLocationWriteTarget(scope))
            {
            // Try to create the config layer at the intended test location first.
            // If creation is not possible (e.g., directory missing and CREATE_MISSING_PATHS is false),
            // fail fast with NOT_WRITEABLE to avoid accidentally writing into default test resources.
            try
                {
                tryToCreateConfigLayer(this.configName, scope, this.configSchema, true);
                // the normal flow below then hits the layer in the test directory: explicit test directories rank
                // highest in their scope (MLIB-191)
                }
            catch (ConfigCheckedException e)
                {
                if (e.getReason() == ConfigCheckedException.ConfigExceptionReason.NOT_WRITEABLE)
                    { throw e; }
                // other reasons fall through to normal flow
                }
            }

        // Priority 1: Update existing entry in the scope (highest priority writeable layer first)
        boolean testDirectoriesOnly = writesOnlyToTestDirectories(scope);
        ConfigLayerInterface written = null;
        synchronized(configs)
            {
            for (ConfigLayerInterface configLayer : configs)
                {
                if (configLayer.getScope() != scope)
                    { continue; }
                if (!isWriteTarget(configLayer, testDirectoriesOnly))
                    { continue; }

                ConfigEntry entry = configLayer.getEntry(fullKey);
                if (entry != null)
                    {
                    // Update: do not auto-add description on update
                    ConfigEntry updatedEntry = ConfigEntryFactory.createEntryInLayer(fullKey, value, type, this.configSchema, configLayer);
                    configLayer.writeEntry(updatedEntry);
                    written = configLayer;
                    break;
                    }
                }

            // Priority 2: Add to an existing writeable layer in the scope (highest priority first)
            if (written == null)
                {
                for (ConfigLayerInterface configLayer : configs)
                    {
                    if (configLayer.getScope() != scope)
                        { continue; }
                    if (!isWriteTarget(configLayer, testDirectoriesOnly))
                        { continue; }

                    createAndWriteEntry(configLayer, fullKey, value, type, spec);
                    written = configLayer;
                    break;
                    }
                }
            }
        if (written != null)
            {
            return finishWrite(fullKey, written, scope, !layersBefore.contains(written));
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
                String skipped = skippedWriteLocations(scope);
                ConfigEvent event = ConfigEventBuilder.create()
                        .severity(ConfigEvent.Severity.WARNING)
                        .domain(ConfigEvent.Domain.WRITE)
                        .kind(ConfigEvent.Kind.REFUSED_NOT_WRITEABLE)
                        .detailCode("WRITE_REFUSED_NOT_WRITEABLE")
                        .message("write refused: no writeable layer found for scope " + scope + skipped)
                        .configName(this.configName)
                        .keyPath(fullKey)
                        .scope(scope)
                        .remediation(ConfigEvent.Remediation.ADJUST_SCOPE)
                        .remediationMessage(skipped.isEmpty()
                                ? "Try writing to a different scope or check if the configuration storage is writeable."
                                : "Assert the fact in code (ConfigFactoryBuilder.setFact) if this instance's identity is stable, or write to a different scope.")
                        .build();
                EventRecorder.record(event, this, ctx);
                }
            throw e;
            }
        createAndWriteEntry(newLayer, fullKey, value, type, spec);
        return finishWrite(fullKey, newLayer, scope, !layersBefore.contains(newLayer));
        }

    /**
     * After a write into {@code written}: if a higher-ranked layer holds a valid value for the key, reads return that
     * one, not the value just written. Report it (MLIB-191 F2): WARNING if that layer is in the scope written to,
     * INFO if it is in a higher scope. Names locations only, never a value.
     *
     * @param created whether the layer written to was created for this write
     * @return what was written where, for the caller of {@code put()}
     */
    private ConfigWriteResult finishWrite(String fullKey, ConfigLayerInterface written, ConfigScope scope, boolean created)
        {
        ConfigEntrySpecification spec = specificationFor(fullKey);
        for (ConfigLayerInterface layer : getLayers())
            {
            if (layer == written)
                { break; } // reads return the value written
            ConfigEntry entry = layer.getEntry(fullKey, spec);
            if (entry == null)
                { continue; }
            ConfigEntry candidate = (spec instanceof NullConfigEntrySpecification) ? entry : SpecifiedConfigEntryWrapper.of(entry, spec);
            if (!check(fullKey, candidate).isValid())
                { continue; } // reads skip it too
            boolean sameScope = (layer.getScope() == scope);
            String shadowingLocation = locationText(layer);
            String message = "configuration \""+LogSafe.text(configName)+"\": the value of key \""+LogSafe.text(fullKey)
                    +"\" was written to ["+scope+"] "+locationText(written)+", but ["+layer.getScope()+"] "+shadowingLocation
                    +" holds the key and ranks higher, so reading it returns that value.";
            Map<String, String> attributes = new LinkedHashMap<>();
            attributes.put("shadowingLocation", shadowingLocation);
            attributes.put("shadowingScope", layer.getScope().name());
            ConfigEvent event = ConfigEventBuilder.create()
                    .severity(sameScope ? ConfigEvent.Severity.WARNING : ConfigEvent.Severity.INFO)
                    .domain(ConfigEvent.Domain.WRITE)
                    .kind(ConfigEvent.Kind.SHADOWED)
                    .detailCode("WRITE_SHADOWED")
                    .message(message)
                    .configName(configName)
                    .keyPath(fullKey)
                    .scope(scope)
                    .location(written.getLocation())
                    .attributes(attributes)
                    .remediation(ConfigEvent.Remediation.ADJUST_SCOPE)
                    .remediationMessage(sameScope
                            ? "Change or remove the value at the location named, or write to a higher scope."
                            : "Write to the scope named, or remove the value there, if the written value is to take effect.")
                    .build();
            if (sameScope)
                { logger.warn(message); }
            else
                { logger.info(message); }
            EventRecorder.record(event, this, ctx);
            return new WriteResult(written.getLocation(), scope, created, layer.getLocation(), event);
            }
        return new WriteResult(written.getLocation(), scope, created, null, null);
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
     * get notified when the configuration changes: once per changed layer, with its location, after it has been read
     * anew. Layers that appear later (a file created after subscribing) notify too.
     * The scopes checked for changes are set factory-wide with UPDATE_CHECK_SCOPES (default: all).
     *
     * @param listener the listener to be executed upon an update.
     */
    public void subscribeToUpdates(Consumer<ConfigLocation> listener)
        {
        checkClosed();
        synchronized (configs)
            {
            startTracking();
            locationSubscribers.add(listener);
            }
        }

    /**
     * subscribe to updates for individual entries: called with the location of each layer in which the entry's value
     * changed, appeared or disappeared, after that layer has been read anew.
     *
     * @param fullKey  full key of the configuration entry to which receive update notifications for
     * @param listener the listener to be executed upon an update.
     */
    public void subscribeToUpdates(String fullKey, Consumer<ConfigLocation> listener)
        {
        checkClosed();
        synchronized (configs)
            {
            startTracking();
            entrySubscribers.computeIfAbsent(fullKey, k->new CopyOnWriteArraySet<>()).add(listener);
            digests.addKey(fullKey);
            }
        }

    /** note what the layers hold now, if not done yet: the baseline subscribers are told changes against. */
    private void startTracking()
        {
        if (digests == null)
            {
            digests = new ChangeDigests();
            for (ConfigLayerInterface layer : configs)
                { digests.capture(layer, entrySubscribers.keySet()); }
            }
        }

    /**
     * Remove subscription for all updates where this listener might be called
     *
     * @param listener listener to unsubscribe.
     */
    public void unsubscribeFromUpdates(Consumer<ConfigLocation> listener)
        {
        checkClosed();
        synchronized (configs)
            {
            locationSubscribers.remove(listener);
            entrySubscribers.values().forEach(set->set.remove(listener));
            entrySubscribers.values().removeIf(Set::isEmpty);
            if (locationSubscribers.isEmpty() && entrySubscribers.isEmpty())
                { digests = null; } // nobody to tell: no need to keep track
            }
        }

    @Override
    public boolean isBootstrapLookup()
        {
        return bootstrapLookup;
        }
}

//___EOF___
