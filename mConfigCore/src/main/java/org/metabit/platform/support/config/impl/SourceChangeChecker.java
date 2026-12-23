package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.spi.LogSafe;

import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * asks the storages whether the locations of the factory's configurations changed, one question per location and
 * check, however many configurations read from it (since 0.9.1; before, each configuration asked on its own, and the
 * first one to ask took the answer from the others).
 * <p>
 * How a storage knows is its own business: a file watch, a watch stream, a cache listener, or its own polling. On a
 * change, the location goes the way of a change a storage reports itself ({@code notifyLocationChanged}): every
 * configuration reading from it reads it anew and then tells its subscribers what changed.
 * <p>
 * One background thread per factory, every {@link ConfigFeature#UPDATE_CHECK_FREQUENCY_MS}; with 0, no thread, and
 * a configuration checks when it is read ({@link #checkIfDue}).
 */
public class SourceChangeChecker implements Runnable
{
    private final ConfigLoggingInterface        logger;
    private final ConfigFactoryInstanceContext  ctx;
    private final ScheduledExecutorService      executor;
    private final EnumSet<ConfigScope>          checkedScopes;
    // configurations to check for; weak, so one nobody closes can still go (guarded by itself)
    private final Set<LayeredConfiguration>     watched = Collections.newSetFromMap(new WeakHashMap<>());

    /**
     * @param ctx the factory's context; {@link ConfigFeature#UPDATE_CHECK_FREQUENCY_MS} and
     *            {@link ConfigFeature#UPDATE_CHECK_SCOPES} are read from it
     */
    SourceChangeChecker(ConfigFactoryInstanceContext ctx)
        {
        this.ctx = ctx;
        this.logger = ctx.getLogger();
        Integer frequency = ctx.getSettings().getInteger(ConfigFeature.UPDATE_CHECK_FREQUENCY_MS);
        long delta = (frequency == null || frequency < 0) ? 0 : frequency;
        this.checkedScopes = EnumSet.noneOf(ConfigScope.class);
        try
            {
            for (String s : ctx.getSettings().getStrings(ConfigFeature.UPDATE_CHECK_SCOPES))
                { checkedScopes.add(ConfigScope.valueOf(s)); }
            }
        catch (IllegalArgumentException ex)
            {
            logger.error("invalid scope for UPDATE_CHECK_SCOPES: "+ex.getMessage());
            // considered a severe error because the behaviour would be significantly different from what's intended
            throw new ConfigException(ConfigException.ConfigExceptionReason.CONFIG_FEATURE_VALUE_INVALID);
            }
        if (delta > 0)
            {
            this.executor = Executors.newSingleThreadScheduledExecutor(r->
                {
                Thread t = new Thread(r, "mconfig-change-checker");
                t.setDaemon(true);
                return t;
                });
            this.executor.scheduleAtFixedRate(this, delta, delta, TimeUnit.MILLISECONDS);
            }
        else
            {
            this.executor = null;
            logger.info("background update checks are off; configurations check when read");
            }
        }

    /** stop the background checks. */
    void exit()
        {
        if (executor != null)
            { executor.shutdownNow(); }
        synchronized (watched)
            { watched.clear(); }
        }

    /** @param configuration a configuration whose layers are to be checked, until {@link #unwatch} */
    void watch(LayeredConfiguration configuration)
        {
        synchronized (watched)
            { watched.add(configuration); }
        }

    /** @param configuration a configuration no longer to be checked (closed) */
    void unwatch(LayeredConfiguration configuration)
        {
        synchronized (watched)
            { watched.remove(configuration); }
        }

    /** the background check. Never throws: an exception would end the schedule for good. */
    @Override
    public void run()
        {
        try
            {
            for (ConfigStorageLocation changed : findChanges())
                { ctx.notifyLocationChanged(changed); }
            }
        catch (RuntimeException e)
            {
            logger.warn("change check failed: "+e.getClass().getName());
            }
        }

    /**
     * without a background thread: check now, on a read, and read the reading configuration's changed locations
     * anew before it answers. The others read them anew as usual, in the background.
     *
     * @param reader the configuration being read
     */
    void checkIfDue(LayeredConfiguration reader)
        {
        if (executor != null)
            { return; } // the background thread checks
        for (ConfigStorageLocation changed : findChanges())
            {
            reader.locationChanged(changed);
            ctx.notifyLocationChanged(changed);
            }
        }

    /** check now, as the background thread does; for tests. */
    void checkNow()
        { run(); }

    /**
     * ask each storage once per location: the search locations, and the locations of the watched configurations' layers.
     *
     * @return the locations to read anew: the search location a changed layer was found through, else its own
     */
    List<ConfigStorageLocation> findChanges()
        {
        List<LayeredConfiguration> configurations;
        synchronized (watched)
            { configurations = new ArrayList<>(watched); }
        Set<ConfigStorageLocation> locations = new LinkedHashSet<>();
        // the search locations too: one without a layer (a resource missing at start, deleted, or refused) must be asked
        // as well, or what appears there later would never be read
        if (!configurations.isEmpty())
            {
            for (ConfigStorageLocation location : ctx.getSearchList().getEntries())
                {
                if (checkedScopes.contains(location.getScope()))
                    { locations.add(location); }
                }
            }
        for (LayeredConfiguration configuration : configurations)
            {
            for (ConfigLayerInterface layer : configuration.layersSnapshot())
                {
                ConfigStorageLocation location = layer.getLocation();
                if ((location != null) && checkedScopes.contains(layer.getScope()))
                    { locations.add(location); }
                }
            }
        List<ConfigStorageLocation> changed = new ArrayList<>();
        for (ConfigStorageLocation location : locations)
            {
            boolean hasChanged;
            try
                {
                hasChanged = location.getStorage().hasChangedSincePreviousCheck(location.getHandle());
                }
            catch (RuntimeException e)
                {
                logger.warn("change check failed for "+LogSafe.text(location.toLocationString())+": "+e.getClass().getName());
                continue;
                }
            if (hasChanged)
                {
                ConfigStorageLocation target = (location.getParent() != null) ? location.getParent() : location;
                logger.debug("change detected at "+LogSafe.text(location.toLocationString()));
                if (!changed.contains(target))
                    { changed.add(target); }
                }
            }
        return changed;
        }
}
//___EOF___
