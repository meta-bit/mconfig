package org.metabit.platform.support.config.impl.source.mounted;

import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigEntry;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.spi.ConfigEntryMetadata;
import org.metabit.platform.support.config.spi.SecretConfigEntryLeaf;

import java.util.*;

/**
 * the values of one secret directory: one file is one entry, secret by source (no schema needed), never parsed.
 * Read-only. {@link #erase()} wipes the bytes; the storage calls it when the factory closes.
 */
public final class SecretDirectoryLayer implements ConfigLayerInterface
{
    private final ConfigStorageLocation location;
    private final Map<String, byte[]>   data; // sorted by key

    /**
     * @param location the layer's location (the configuration's directory)
     * @param data     key to file content; the arrays are taken over and wiped by {@link #erase()}
     */
    public SecretDirectoryLayer(ConfigStorageLocation location, SortedMap<String, byte[]> data)
        {
        this.location = location;
        this.data = Collections.synchronizedSortedMap(new TreeMap<>(data));
        }

    @Override
    public ConfigEntry getEntry(String hierarchicalKey)
        {
        byte[] value = data.get(hierarchicalKey);
        if (value == null)
            { return null; }
        return new Entry(hierarchicalKey, new MountedSecretValue(value), this);
        }

    @Override
    public void erase()
        {
        synchronized (data)
            {
            for (byte[] buffer : data.values())
                { Arrays.fill(buffer, (byte) 0); }
            data.clear();
            }
        }

    @Override public boolean isWriteable() { return false; }

    @Override public boolean isEmpty() { return data.isEmpty(); }

    @Override public ConfigScope getScope() { return location.getScope(); }

    @Override public void writeEntry(ConfigEntry entryToWrite) { throw new UnsupportedOperationException("mounted secrets are read-only"); }

    @Override public int flush() { return 0; }

    @Override public ConfigStorageLocation getLocation() { return location; }

    @Override
    public int compareTo(ConfigLayerInterface o)
        {
        return (o == null) ? 1 : getScope().compareTo(o.getScope());
        }

    @Override
    public Iterator<String> tryToGetKeyIterator()
        {
        synchronized (data)
            { return new ArrayList<>(data.keySet()).iterator(); }
        }

    @Override
    public String toString()
        {
        return "SecretDirectoryLayer{location="+location+", entries="+data.size()+"}";
        }

    /** a secret entry whose text view drops one trailing line end, as {@link MountedSecretValue} does. */
    private static final class Entry extends SecretConfigEntryLeaf
    {
        private final MountedSecretValue secret;

        Entry(String key, MountedSecretValue secret, ConfigLayerInterface layer)
            {
            super(key, secret, ConfigEntryMetadata.ofLayer(layer));
            this.secret = secret;
            }

        @Override
        public String getValueAsString() throws ConfigCheckedException
            {
            char[] chars = secret.getChars();
            try
                { return (chars == null) ? null : new String(chars); }
            finally
                { if (chars != null) Arrays.fill(chars, '\0'); }
            }

        @Override
        public char[] getValueAsChars() throws ConfigCheckedException
            {
            return secret.getChars();
            }
    }
}
//___EOF___
