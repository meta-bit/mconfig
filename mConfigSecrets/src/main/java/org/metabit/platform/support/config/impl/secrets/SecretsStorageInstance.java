package org.metabit.platform.support.config.impl.secrets;

import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigDiscoveryInfo;
import org.metabit.platform.support.config.ConfigEntry;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.StorageInstanceSpec;
import org.metabit.platform.support.config.interfaces.*;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.spi.BasicSecretValue;
import org.metabit.platform.support.config.spi.ConfigEntryMetadata;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.spi.EventRecorder;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.spi.SecretConfigEntry;
import org.metabit.platform.support.config.spi.SecretConfigEntryLeaf;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.*;

/**
 * one {@link ConfigSecretsInstance} as a storage instance. The rules of the secrets SPI are enforced here, once for
 * every provider (MLIB-152 F1–F6):
 * <ul>
 * <li>lookups are per configuration: {@code lookup(configName, key)} (F1);</li>
 * <li>not writeable unless the instance says so; a write goes to {@code write()}, never dropped (F2);</li>
 * <li>one instance per spec, with its own parameters (rule D in core; F3);</li>
 * <li>locations name provider and instance ({@code getInstanceID()}, e.g. {@code keychain@login}); URI per instance and
 * key (F4);</li>
 * <li>{@link #close()} closes the instance (F5);</li>
 * <li>a lookup or listing that fails is reported as {@code SOURCE_UNAVAILABLE}, never taken as "absent" or "empty"
 * without a report (F6). Whether lower layers may then supply the value is a policy (fail closed, 0.9.5).</li>
 * </ul>
 * The backend is opened in {@link #postInit}; if that fails, the instance reads nothing and the failure is reported.
 * A source's handle is not used: the configuration name and key address a secret.
 */
final class SecretsStorageInstance implements ConfigStorageInstance
{
    static final String UNAVAILABLE = "SECRETS_PROVIDER_UNAVAILABLE";

    private final ConfigSecretsProvider            provider;
    private final StorageCategory                  category;
    private final StorageInstanceSpec              spec;
    private volatile ConfigSecretsInstance         opened;
    private ConfigFactoryContext                   ctx;

    SecretsStorageInstance(ConfigSecretsProvider provider, StorageCategory category, StorageInstanceSpec spec)
        {
        this.provider = provider;
        this.category = category;
        this.spec = spec;
        }

    @Override
    public String getProviderID() { return provider.getProviderID(); }

    /** {@inheritDoc} The instance's own ID once open; before, provider ID and instance name. Never credentials. */
    @Override
    public String getInstanceID()
        {
        ConfigSecretsInstance o = opened;
        if (o != null)
            {
            try
                {
                String id = o.getInstanceID();
                if ((id != null) && !id.isEmpty())
                    { return id; }
                }
            catch (RuntimeException e)
                {
                // a faulty backend: fall back to the provider's name for it
                }
            }
        return provider.getProviderID()+spec.getInstanceName().map(n->":"+n).orElse("");
        }

    @Override
    public boolean init(ConfigFactoryContext ctx)
        {
        this.ctx = ctx;
        return true;
        }

    /**
     * {@inheritDoc} One location, at the scope {@link ConfigSecretsProvider#defaultScope} gives for this instance
     * (by default from the category). The factory asks default instances only; added ones carry their own location.
     */
    @Override
    public List<ConfigStorageLocation> getDefaultLocations()
        {
        ConfigScope scope;
        String      why;
        try
            {
            scope = provider.defaultScope(spec, category);
            why = "its provider gives no scope for category "+category;
            }
        catch (RuntimeException e)
            {
            scope = null;
            why = "defaultScope() failed: "+describe(e);
            }
        if (scope == null)
            {
            if ((ctx != null) && (ctx.getLogger() != null))
                { ctx.getLogger().warn("secrets provider "+LogSafe.text(getInstanceID())+": default instance not used, "+why
                        +"; it is read only where the application adds it as a source"); }
            return List.of();
            }
        return List.of(ConfigStorageLocations.of(scope, this, null, null));
        }

    @Override
    public void postInit(BootstrapConfigContext bootstrapCtx)
        {
        try
            {
            opened = provider.open(spec, bootstrapCtx);
            if (opened == null) // not silently "no source" (F6)
                {
                EventRecorder.recordSourceUnavailable(ctx, null, UNAVAILABLE,
                        "secrets provider "+LogSafe.text(getInstanceID())+" could not be opened: open() returned nothing");
                }
            }
        catch (ConfigCheckedException | RuntimeException e)
            {
            EventRecorder.recordSourceUnavailable(ctx, null, UNAVAILABLE,
                    "secrets provider "+LogSafe.text(getInstanceID())+" could not be opened: "+describe(e));
            }
        }

    @Override
    public void close()
        {
        String id = getInstanceID(); // while still open: the backend's own ID
        ConfigSecretsInstance o = opened;
        opened = null; // layers stop reading (Layer.isOpen)
        if (o != null)
            {
            try
                { o.close(); }
            catch (RuntimeException e)
                {
                if ((ctx != null) && (ctx.getLogger() != null))
                    { ctx.getLogger().warn("secrets provider "+LogSafe.text(id)+": close() failed: "+describe(e)); }
                }
            }
        }

    @Override
    public void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation location, LayeredConfigurationInterface layeredCfg)
        {
        ConfigSecretsInstance o = opened;
        if ((o == null) || (location.getStorage() != this))
            { return; }
        layeredCfg.add(new Layer(o, sanitizedConfigName, location), location);
        }

    @Override
    public ConfigLayerInterface createConfigurationLayer(String sanitizedConfigName, ConfigStorageLocation location, ConfigSchema schema, LayeredConfigurationInterface layeredCfg)
        {
        ConfigSecretsInstance o = opened;
        if ((o == null) || !o.isWriteable() || (location.getStorage() != this))
            { return null; }
        return new Layer(o, sanitizedConfigName, location);
        }

    @Override
    public Set<ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location) { return Collections.emptySet(); }

    @Override
    public boolean isGenerallyWriteable()
        {
        ConfigSecretsInstance o = opened;
        return (o != null) && o.isWriteable();
        }

    /** {@inheritDoc} {@code mconfig-secrets:/<instance>/<key>}, one per instance and key (F4). */
    @Override
    public URI getURIforConfigLocation(ConfigStorageLocation location, String key, String optionalFragment)
        {
        try
            {
            return new URI("mconfig-secrets", null, "/"+getInstanceID()+"/"+((key != null) ? key : ""),
                    ((optionalFragment != null) && !optionalFragment.isEmpty()) ? optionalFragment : null);
            }
        catch (URISyntaxException e)
            {
            return URI.create("mconfig-secrets:/"+getProviderID());
            }
        }

    @Override
    public boolean hasChangedSincePreviousCheck(Object handle) { return false; }

    @Override
    public void triggerChangeCheck(Object handle) { }

    /** exception class and, for mConfig's own exceptions, the reason; never the message, which may quote a secret. */
    static String describe(Throwable e)
        {
        String description = e.getClass().getSimpleName();
        if (e instanceof ConfigCheckedException)
            { description += " ("+((ConfigCheckedException) e).getReason()+")"; }
        return description;
        }

    /** the secrets of one configuration in one instance; lookups go to the backend each time. */
    final class Layer implements ConfigLayerInterface
    {
        private final ConfigSecretsInstance  instance;
        private final String                 configName;
        private final ConfigStorageLocation  location;
        // a failing backend is reported once, and again only after it has answered in between
        private volatile boolean             failureReported = false;

        Layer(ConfigSecretsInstance instance, String configName, ConfigStorageLocation location)
            {
            this.instance = instance;
            this.configName = configName;
            this.location = location;
            }

        /* after close(), a layer still held by a configuration reads nothing, without a report */
        private boolean isOpen() { return opened == instance; }

        @Override
        public ConfigEntry getEntry(String hierarchicalKey)
            {
            if (!isOpen())
                { return null; }
            try
                {
                SecretValue value = instance.lookup(configName, hierarchicalKey);
                failureReported = false;
                return (value == null) ? null : new SecretConfigEntryLeaf(hierarchicalKey, value, ConfigEntryMetadata.ofLayer(this));
                }
            catch (ConfigCheckedException | RuntimeException e)
                {
                reportOnce("lookup of '"+LogSafe.text(hierarchicalKey)+"' failed: "+describe(e));
                return null;
                }
            }

        @Override
        public boolean isWriteable() { return instance.isWriteable(); }

        /** {@inheritDoc} Unknown for a lookup-only backend, and after a failed listing: false, not "empty" (F6). */
        @Override
        public boolean isEmpty()
            {
            Optional<Set<String>> keys = listKeys();
            return (keys != null) && keys.isPresent() && keys.get().isEmpty();
            }

        @Override
        public ConfigScope getScope() { return location.getScope(); }

        @Override
        public void writeEntry(ConfigEntry entryToWrite) throws ConfigCheckedException
            {
            if (!isOpen() || !instance.isWriteable())
                { throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.NOT_WRITEABLE); }
            if (entryToWrite instanceof SecretConfigEntry)
                {
                instance.write(configName, entryToWrite.getKey(), ((SecretConfigEntry) entryToWrite).getSecretValue());
                return;
                }
            SecretValue copy = new BasicSecretValue(entryToWrite.getValueAsBytes(), SecretType.PLAIN_TEXT); // ours: wiped after use
            try
                { instance.write(configName, entryToWrite.getKey(), copy); }
            finally
                { copy.erase(); }
            }

        @Override
        public int flush() { return 0; }

        @Override
        public ConfigStorageLocation getLocation() { return location; }

        @Override
        public int compareTo(ConfigLayerInterface o) { return getScope().compareTo(o.getScope()); }

        /** {@inheritDoc} null for a lookup-only backend, and after a failed listing (reported). */
        @Override
        public Iterator<String> tryToGetKeyIterator()
            {
            Optional<Set<String>> keys = listKeys();
            return ((keys != null) && keys.isPresent()) ? keys.get().iterator() : null;
            }

        /** @return the keys; empty Optional if the backend can't list; null if listing failed (reported) */
        private Optional<Set<String>> listKeys()
            {
            if (!isOpen())
                { return Optional.empty(); }
            try
                {
                Optional<Set<String>> keys = instance.listKeys(configName);
                failureReported = false;
                return (keys != null) ? keys : Optional.empty();
                }
            catch (ConfigCheckedException | RuntimeException e)
                {
                reportOnce("listing failed: "+describe(e));
                return null;
                }
            }

        private void reportOnce(String what)
            {
            if (failureReported)
                { return; }
            failureReported = true;
            EventRecorder.recordSourceUnavailable(ctx, location, UNAVAILABLE,
                    "secrets provider "+LogSafe.text(getInstanceID())+", configuration '"+LogSafe.text(configName)+"': "+what
                    +" (reported once until it answers again)");
            }
    }
}
//___EOF___
