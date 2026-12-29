package org.metabit.platform.support.config.source.core;

import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.impl.ConfigFactoryInstanceContext;
import org.metabit.platform.support.config.impl.ConfigLocationImpl;
import org.metabit.platform.support.config.spi.SecretConfigEntry;
import org.metabit.platform.support.config.spi.SecretConfigEntryLeaf;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.SecretValue;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

public class DefaultLayer implements ConfigLayerInterface, org.metabit.platform.support.config.interfaces.DefaultsSink
{
    private final ConfigLocationImpl       source;
    private final Map<String, ConfigEntry> map;

    public DefaultLayer(ConfigFactoryInstanceContext ctx)
        {
        this(ctx, null);
        }

    /**
     * @param ctx        the factory's context
     * @param configName name of the configuration; its location shows it ({@code config:[PRODUCT]:defaults:/<name>}),
     *                   so messages and traces say whose defaults they are. May be null.
     * @since 0.9.1
     */
    public DefaultLayer(ConfigFactoryInstanceContext ctx, String configName)
        {
        map = new HashMap<>();
        source = new ConfigLocationImpl(getScope(), new DefaultLayerStorage(), null, configName); // no storage, no format
        }

    @Override
    public ConfigEntry getEntry(String hierarchicalKey)
        { return SecretConfigEntryLeaf.forReader(map.get(hierarchicalKey)); } // a secret default as a copy (since 0.9.1)

    @Override
    public boolean isEmpty()
        { return map.isEmpty(); }

    @Override
    public ConfigScope getScope()
        {
        return ConfigScope.PRODUCT;
        }

    @Override
    public void writeEntry(ConfigEntry entryToWrite)
            throws ConfigCheckedException
        { throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.NOT_WRITEABLE); }

    /**
     * <p>
     * not writeable, so no cache flush here.
     */
    @Override
    public int flush()
        { return 0; }

    @Override
    public void erase()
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

    @Override
    public ConfigStorageLocation getLocation()
        {
        return source;
        }

    @Override
    public int compareTo(ConfigLayerInterface o)
        { return this.getScope().ordinal()-o.getScope().ordinal(); }

    @Override
    public Iterator<String> tryToGetKeyIterator()
        { return map.keySet().iterator(); }

    public boolean hasChangedSincePreviousCheck()
        { return false; } // the defaults don't change at runtime. They're defaults.

    @Override
    public boolean isWriteable() { return false; } // read-only defaults

    public void putEntry(final String fullKey, final ConfigEntry preparedEntry) { map.put(fullKey, preparedEntry); }

    public void clear()
        { map.clear(); }
}
//___EOF___
