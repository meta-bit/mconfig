package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigLocation;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * the factory's distribution of location changes: a storage, or the {@link SourceChangeChecker}, reports a changed
 * location; the configurations reading from it are told, after a short debounce, and read it anew. Also runs the
 * callbacks of the configurations' subscribers ({@link #dispatch}), so no configuration needs threads of its own.
 * One per factory.
 */
public class SourceChangeNotifier
{
    private final ExecutorService                                    notifierExec;
    private final ScheduledExecutorService                           scheduler;
    private final Map<ConfigLocation, Set<Consumer<ConfigLocation>>> locationMap;
    private final Map<ConfigLocation, ScheduledFuture<?>>            pendingNotifications;
    private final int                                                debounceDelayMs;

    SourceChangeNotifier(ConfigFactoryInstanceContext ctx)
        {
        notifierExec = Executors.newWorkStealingPool();
        scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread t = new Thread(runnable, "mConfig-Notifier-Scheduler");
            t.setDaemon(true);
            return t;
        });
        locationMap = new HashMap<>();
        pendingNotifications = new HashMap<>();
        Integer freq = ctx.getSettings().getInteger(ConfigFeature.UPDATE_CHECK_FREQUENCY_MS);
        if (freq == null || freq <= 0) freq = 50;
        // half the check interval, between 10 and 100 ms: several reports of one change become one
        debounceDelayMs = Math.max(10, Math.min(100, freq / 2));
        }

    void exit()
        {
        notifierExec.shutdown();
        scheduler.shutdown();
        }

    public void subscribeToConfigLocationUpdates(ConfigLocation location, Consumer<ConfigLocation> listener)
        {
        synchronized(locationMap)
            {
            locationMap.computeIfAbsent(location, l -> new HashSet<>()).add(listener); // a Set: no duplicates
            }
        }

    void unsubscribeFromUpdates(Consumer<ConfigLocation> listener)
        {
        synchronized(locationMap)
            {
            locationMap.values().forEach(set->set.remove(listener));
            }
        }

    public void sendNotificationsAboutChangeInConfigLocation(ConfigLocation changedLocation)
        {
        synchronized(pendingNotifications)
            {
            ScheduledFuture<?> existing = pendingNotifications.get(changedLocation);
            if (existing != null)
                {
                existing.cancel(false);
                }
            ScheduledFuture<?> future = scheduler.schedule(() -> {
                synchronized(pendingNotifications)
                    {
                    pendingNotifications.remove(changedLocation);
                    }
                executeLocationNotifications(changedLocation);
            }, debounceDelayMs, TimeUnit.MILLISECONDS);
            pendingNotifications.put(changedLocation, future);
            }
        }

    private void executeLocationNotifications(ConfigLocation changedLocation)
        {
        Set<Consumer<ConfigLocation>> configLocationSubscribers;
        synchronized(locationMap)
            {
            configLocationSubscribers = locationMap.get(changedLocation);
            if (configLocationSubscribers == null || configLocationSubscribers.isEmpty()) // no-one reads from there. normal case.
                return;
            configLocationSubscribers = new HashSet<>(configLocationSubscribers);
            }
        configLocationSubscribers.forEach(listener -> notifierExec.submit(() -> listener.accept(changedLocation)));
        }

    /**
     * run a subscriber callback on the notification pool.
     *
     * @param callback the callback, which handles its own exceptions
     */
    void dispatch(Runnable callback)
        {
        notifierExec.submit(callback);
        }
}
//___EOF___
