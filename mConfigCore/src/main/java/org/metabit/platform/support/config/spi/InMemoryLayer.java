package org.metabit.platform.support.config.spi;

import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.SecretValue;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;

import java.util.HashMap;
import java.util.Iterator;

/// A writeable layer held in memory, thread-safe. Storages that read all entries at once (registry, Kubernetes)
/// fill it with [#putEntry] or extend it. [#erase()] wipes the values of [SecretConfigEntry] entries and empties it.
public class InMemoryLayer implements ConfigLayerInterface
{
    private final HashMap<String, ConfigEntry> map;
    private final ConfigScope            scope;
    private final ConfigStorageLocation  source;
    private final ConfigLoggingInterface logger;
    private final Object                       lock;

    /**
     * @param ctx        factory context
     * @param location   the location this layer was found through; the layer's own location is a child of it,
     *                   with the same handle.
     * @param scopeToUse scope of the layer
     */
    public InMemoryLayer(ConfigFactoryContext ctx, ConfigStorageLocation location, ConfigScope scopeToUse)
        {
        this.source = location.child(null, location.getHandle());
        scope = scopeToUse;
        map = new HashMap<>();
        logger = ctx.getLogger();
        lock = map; // using the map itself as the lock, as it is thread-safe.
        }

    @Override
    public ConfigEntry getEntry(String hierarchicalKey)
        {
        synchronized(lock)
            {
            // a secret is handed out as a copy: a reader's erase() must not wipe it for the next (since 0.9.1)
            return SecretConfigEntryLeaf.forReader(map.get(hierarchicalKey));
            }
        }

    @Override
    public boolean isEmpty()
        {
        synchronized(lock)
            {
            return map.isEmpty();
            }
        }

    @Override
    public ConfigScope getScope()
        { return scope; }

    @Override
    public void writeEntry(ConfigEntry entryToWrite)
            throws ConfigCheckedException
        {
        synchronized(lock)
            {
            if (entryToWrite == null)
                {
                logger.error("memory storage write for null entry");
                throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.INPUT_INVALID);
                }
            this.map.put(entryToWrite.getKey(), entryToWrite);

            // Automatically trigger change check in the storage when writing
            source.getStorage().triggerChangeCheck(source.getHandle());
            }
        }

    @Override
    public int flush()
        {
        synchronized(lock)
            {
            map.clear();
            logger.debug("inMemory layer: cleared");
            return 0;
            }
        }

    @Override
    public void erase()
        {
        synchronized(lock)
            {
            for (ConfigEntry entry : map.values())
                {
                if (entry instanceof SecretConfigEntry)
                    {
                    SecretValue secretValue = ((SecretConfigEntry) entry).getSecretValue();
                    if (secretValue != null)
                        {
                        secretValue.erase();
                        }
                    }
                }
            map.clear();
            }
        }

    @Override
    public ConfigStorageLocation getLocation()
        { return source; }

    @Override
    public int compareTo(ConfigLayerInterface o)
        { return this.getScope().compareTo(o.getScope()); }

    @Override
    public Iterator<String> tryToGetKeyIterator()
        {
        synchronized(lock)
            {
            return new HashMap<>(map).keySet().iterator();
            }
        }

    @Override
    public boolean isWriteable() { return true; }

    public void putEntry(final String fullKey, final ConfigEntry preparedEntry)
        {
        synchronized(lock)
            {
            map.put(fullKey, preparedEntry);
            }
        }

    public void clear()
        {
        synchronized(lock)
            {
            map.clear();
            }
        }
}
//___EOF___
