package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigEntry;
import org.metabit.platform.support.config.ConfigEntryType;
import org.metabit.platform.support.config.ConfigLocation;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.SecretValue;
import org.metabit.platform.support.config.spi.SecretConfigEntry;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.*;

/**
 * what the layers of one configuration held when its subscribers were last told, to tell them what changed after a
 * layer is read anew (since 0.9.1).
 * <p>
 * Keeps a digest of each value, never the value: HMAC-SHA-256 under a random key of this instance, so a secret is not
 * kept as a {@code String} and its digest can't be compared with one computed elsewhere. Not thread-safe; the owning
 * configuration calls it with the lock on its layer list held.
 */
final class ChangeDigests
{
    private static final byte[] UNREADABLE = {0}; // a value that could not be read; differs from every digest

    private final Mac mac;
    private final Map<ConfigLayerInterface, LayerDigest> byLayer = new IdentityHashMap<>();

    /** the digests of one layer's values; for a layer that can't list its keys, those of the keys asked for. */
    static final class LayerDigest
    {
        final ConfigLocation      location;
        final Map<String, byte[]> values;
        final boolean             complete;

        LayerDigest(ConfigLocation location, Map<String, byte[]> values, boolean complete)
            {
            this.location = location;
            this.values = values;
            this.complete = complete;
            }
    }

    /** a change to tell subscribers about: where, and which keys. */
    static final class Change
    {
        final ConfigLocation location;
        final Set<String>    keys;

        Change(ConfigLocation location, Set<String> keys)
            {
            this.location = location;
            this.keys = keys;
            }
    }

    ChangeDigests()
        {
        try
            {
            byte[] key = new byte[32];
            new SecureRandom().nextBytes(key);
            mac = Mac.getInstance("HmacSHA256"); // every Java SE implementation has it
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            Arrays.fill(key, (byte) 0);
            }
        catch (GeneralSecurityException e)
            {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
            }
        }

    /**
     * note what a layer holds now.
     *
     * @param layer      the layer
     * @param wantedKeys keys subscribed to; looked up also where the layer can't list its keys
     */
    void capture(ConfigLayerInterface layer, Set<String> wantedKeys)
        {
        byLayer.put(layer, digestOf(layer, wantedKeys));
        }

    /** a key was subscribed to: note its value in the layers that can't list their keys. */
    void addKey(String key)
        {
        for (Map.Entry<ConfigLayerInterface, LayerDigest> e : byLayer.entrySet())
            {
            LayerDigest d = e.getValue();
            if (!d.complete && !d.values.containsKey(key))
                {
                byte[] digest = digest(e.getKey().getEntry(key));
                if (digest != null)
                    { d.values.put(key, digest); }
                }
            }
        }

    /**
     * stop tracking layers, handing out what they held when last noted.
     *
     * @param layers layers removed from the configuration
     * @return their digests, in the order given; a layer never noted is left out
     */
    List<LayerDigest> release(Collection<ConfigLayerInterface> layers)
        {
        List<LayerDigest> released = new ArrayList<>();
        for (ConfigLayerInterface layer : layers)
            {
            LayerDigest d = byLayer.remove(layer);
            if (d != null)
                { released.add(d); }
            }
        return released;
        }

    /**
     * compare layers read anew with what the layers they replace held. A layer is matched with the one from the same
     * location; one without a match appeared or disappeared, so all its keys changed.
     *
     * @param before what the replaced layers held ({@link #release})
     * @param after  the layers read anew, already {@link #capture captured}
     * @return the changes, per location; empty if nothing changed
     */
    List<Change> compare(List<LayerDigest> before, List<ConfigLayerInterface> after)
        {
        List<Change> changes = new ArrayList<>();
        List<LayerDigest> unmatched = new ArrayList<>(before);
        for (ConfigLayerInterface layer : after)
            {
            LayerDigest now = byLayer.get(layer);
            if (now == null)
                { continue; }
            LayerDigest then = null;
            for (Iterator<LayerDigest> it = unmatched.iterator(); it.hasNext(); )
                {
                LayerDigest candidate = it.next();
                if (Objects.equals(candidate.location, now.location))
                    {
                    then = candidate;
                    it.remove();
                    break;
                    }
                }
            Set<String> keys = (then == null) ? new TreeSet<>(now.values.keySet()) : differingKeys(then, now);
            // a layer that can't list its keys may have changed in keys nobody subscribed to: its location counts
            boolean unknown = (then != null) && (!then.complete || !now.complete);
            if (!keys.isEmpty() || unknown || (then == null))
                { changes.add(new Change(now.location, keys)); }
            }
        for (LayerDigest gone : unmatched)
            { changes.add(new Change(gone.location, new TreeSet<>(gone.values.keySet()))); }
        return changes;
        }

    /**
     * @param layer a layer just {@link #capture captured} that appeared on its own, not by reading a location anew
     * @return the change: all its keys, at its location
     */
    Change appeared(ConfigLayerInterface layer)
        {
        LayerDigest now = byLayer.get(layer);
        return (now == null) ? null : new Change(now.location, new TreeSet<>(now.values.keySet()));
        }

    private static Set<String> differingKeys(LayerDigest then, LayerDigest now)
        {
        Set<String> keys = new TreeSet<>();
        Set<String> all = new HashSet<>(then.values.keySet());
        all.addAll(now.values.keySet());
        for (String key : all)
            {
            if (!Arrays.equals(then.values.get(key), now.values.get(key)))
                { keys.add(key); }
            }
        return keys;
        }

    private LayerDigest digestOf(ConfigLayerInterface layer, Set<String> wantedKeys)
        {
        Map<String, byte[]> values = new HashMap<>();
        Iterator<String> keys = layer.tryToGetKeyIterator();
        boolean complete = (keys != null);
        if (complete)
            {
            while (keys.hasNext())
                { put(values, keys.next(), layer); }
            }
        else
            {
            for (String key : wantedKeys)
                { put(values, key, layer); }
            }
        return new LayerDigest(layer.getLocation(), values, complete);
        }

    private void put(Map<String, byte[]> values, String key, ConfigLayerInterface layer)
        {
        byte[] digest = digest(layer.getEntry(key));
        if (digest != null)
            { values.put(key, digest); }
        }

    /** @return the digest of the entry's value; null for no entry */
    byte[] digest(ConfigEntry entry)
        {
        if (entry == null)
            { return null; }
        try
            {
            byte[] raw = null;
            if ((entry instanceof SecretConfigEntry) && entry.isSecret())
                {
                SecretValue secret = ((SecretConfigEntry) entry).getSecretValue();
                if (secret != null)
                    { raw = secret.getValue(); } // the store's own array: read, never wiped here
                }
            if (raw == null)
                {
                if (entry.getType() == ConfigEntryType.BYTES)
                    { raw = entry.getValueAsBytes(); }
                else
                    {
                    String text = entry.getValueAsString();
                    raw = (text == null) ? null : text.getBytes(StandardCharsets.UTF_8);
                    }
                }
            return mac.doFinal((raw == null) ? new byte[0] : raw);
            }
        catch (Exception e) // ConfigCheckedException, or a conversion refused at run time
            {
            mac.reset();
            return UNREADABLE.clone();
            }
        }
}
//___EOF___
