package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.StorageInstanceSpec;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageProvider;
import org.metabit.platform.support.config.interfaces.SecretValue;
import org.metabit.platform.support.config.spi.LogSafe;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * the storage instances of one factory, in the order they were created; the factory owns their life cycle
 * (MLIB-155 A, MLIB-170).
 * <p>
 * <b>Sharing (rule D):</b> specs without an instance name share an instance when provider ID and all parameters are
 * equal, credentials included ({@link StorageInstanceSpec#equals(Object)}, constant time for secrets). Specs with an
 * instance name share by provider ID and name; differing parameters under one name are a {@link ConfigException}.
 * So an application's source with the same parameters as a default instance reads through that default instance.
 * <p>
 * Not thread-safe: used by the builder and, at close, by the factory.
 */
final class StorageInstances
{
    /** one instance, with where it came from. */
    static final class Entry
    {
        final ConfigStorageProvider provider;   // null: adopted (created by the application)
        final StorageInstanceSpec   spec;       // null: adopted
        final ConfigStorageInstance instance;
        final boolean               defaultInstance;

        Entry(ConfigStorageProvider provider, StorageInstanceSpec spec, ConfigStorageInstance instance, boolean defaultInstance)
            {
            this.provider = provider;
            this.spec = spec;
            this.instance = instance;
            this.defaultInstance = defaultInstance;
            }
    }

    private final List<Entry>                     entries = new ArrayList<>();
    private final Map<StorageInstanceSpec, Entry> unnamed = new HashMap<>(); // hash without credentials, equals with
    private final Map<String, Entry>              named   = new HashMap<>(); // provider ID + NUL + name
    // every spec handed to the factory, used or not: their credentials are erased at close, also those of specs that
    // shared another spec's instance, were left out, or whose instance refused to start
    private final List<StorageInstanceSpec>       handedOver = new ArrayList<>();

    /**
     * note a spec whose credentials the factory erases when it closes, whether or not it gets an instance.
     * @param spec the spec; null is ignored
     */
    void handOver(StorageInstanceSpec spec)
        {
        if (spec != null)
            { handedOver.add(spec); }
        }

    /**
     * the instance an equal spec, or one with the same name, already has.
     * @param spec the spec
     * @return the entry; null if there is none
     * @throws ConfigException (ARGUMENT_INVALID) if a named instance exists with other parameters
     */
    Entry find(StorageInstanceSpec spec)
        {
        Optional<String> name = spec.getInstanceName();
        if (!name.isPresent())
            { return unnamed.get(spec); }
        Entry existing = named.get(namedKey(spec.getProviderID(), name.get()));
        if ((existing != null) && !existing.spec.equals(spec))
            { throw conflict(spec.getProviderID(), name.get()); }
        return existing;
        }

    /**
     * the instance for a spec: the shared one if there is one, else a new one from the provider. A new instance is
     * not initialised yet.
     * @param spec            the spec; its provider ID is the provider's
     * @param provider        the provider
     * @param ctx             the factory's context, for the provider
     * @param defaultInstance true if the provider contributed the spec itself
     * @return the entry, and whether it was created now
     * @throws ConfigException from the provider, or for a named conflict
     */
    Entry obtain(StorageInstanceSpec spec, ConfigStorageProvider provider, ConfigFactoryContext ctx, boolean defaultInstance)
        {
        handOver(spec);
        Entry existing = find(spec);
        if (existing != null)
            { return existing; }
        ConfigStorageInstance instance = provider.createInstance(spec, ctx);
        if (instance == null)
            { throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID, "storage "+provider.getStorageID()+" created no instance for "+spec); }
        Entry entry = new Entry(provider, spec, instance, defaultInstance);
        entries.add(entry);
        if (spec.getInstanceName().isPresent())
            { named.put(namedKey(spec.getProviderID(), spec.getInstanceName().get()), entry); }
        else
            { unnamed.put(spec, entry); }
        return entry;
        }

    /**
     * @param instance an instance
     * @return true if it is one of these (identity)
     */
    boolean contains(ConfigStorageInstance instance)
        {
        for (Entry e : entries)
            {
            if (e.instance == instance)
                { return true; }
            }
        return false;
        }

    /**
     * forget an instance that won't be used (its init() refused); the caller closes it.
     * @param entry the entry
     */
    void remove(Entry entry)
        {
        entries.remove(entry);
        if (entry.spec != null)
            {
            if (entry.spec.getInstanceName().isPresent())
                { named.remove(namedKey(entry.spec.getProviderID(), entry.spec.getInstanceName().get())); }
            else
                { unnamed.remove(entry.spec); }
            }
        }

    /** @return the entries in creation order; unmodifiable */
    List<Entry> entries() { return Collections.unmodifiableList(entries); }

    /** @return the instances in creation order */
    List<ConfigStorageInstance> instances()
        {
        List<ConfigStorageInstance> list = new ArrayList<>(entries.size());
        for (Entry e : entries)
            { list.add(e.instance); }
        return list;
        }

    /**
     * close every instance, the last created first, then erase the credentials of every spec handed over. Never throws.
     * @param logger for close() failures; may be null
     */
    void closeAll(ConfigLoggingInterface logger)
        {
        for (int i = entries.size()-1; i >= 0; i--)
            {
            ConfigStorageInstance instance = entries.get(i).instance;
            try
                { instance.close(); }
            catch (RuntimeException e)
                {
                if (logger != null)
                    { logger.warn("close() failed for storage instance "+LogSafe.text(String.valueOf(instance.getInstanceID()))); }
                }
            }
        for (StorageInstanceSpec spec : handedOver) // erase() may be called twice on one value; it stays wiped
            { eraseSecrets(spec); }
        handedOver.clear();
        entries.clear();
        unnamed.clear();
        named.clear();
        }

    /**
     * fail early on named specs that conflict among themselves, before any instance exists.
     * @param specs the specs the application added
     * @throws ConfigException (ARGUMENT_INVALID) on the first conflict
     */
    static void checkNamedConflicts(Collection<StorageInstanceSpec> specs)
        {
        Map<String, StorageInstanceSpec> seen = new HashMap<>();
        for (StorageInstanceSpec spec : specs)
            {
            if (!spec.getInstanceName().isPresent())
                { continue; }
            StorageInstanceSpec first = seen.putIfAbsent(namedKey(spec.getProviderID(), spec.getInstanceName().get()), spec);
            if ((first != null) && !first.equals(spec))
                { throw conflict(spec.getProviderID(), spec.getInstanceName().get()); }
            }
        }

    /**
     * erase the credentials ({@link SecretValue}) among a spec's parameters.
     * @param spec the spec
     */
    static void eraseSecrets(StorageInstanceSpec spec)
        {
        for (Object value : spec.getParameters().values())
            {
            if (value instanceof SecretValue)
                { ((SecretValue) value).erase(); }
            }
        }

    private static ConfigException conflict(String providerID, String name)
        {
        // parameters are not named: they may hold credentials
        return new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID,
                "storage instance \""+LogSafe.text(name)+"\" of storage "+LogSafe.text(providerID)+" is specified twice with different parameters");
        }

    private static String namedKey(String providerID, String name) { return providerID+'\u0000'+name; }
}
//___EOF___
