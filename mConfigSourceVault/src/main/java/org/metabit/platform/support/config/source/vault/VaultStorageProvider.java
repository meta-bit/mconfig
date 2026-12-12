package org.metabit.platform.support.config.source.vault;

import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.StorageInstanceSpec;
import org.metabit.platform.support.config.interfaces.BootstrapConfigContext;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageProvider;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.interfaces.SecretValue;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * the HashiCorp Vault provider: one default instance, configured by the bootstrap configuration (inactive without an
 * address there), plus one per distinct {@link VaultSource} with parameters.
 */
final class VaultStorageProvider implements ConfigStorageProvider
{
    @Override
    public String getStorageID() { return VaultConfigStorage.STORAGE_ID; }

    @Override
    public String getStorageName() { return "HashiCorp Vault"; }

    @Override
    public boolean test(FactorySettings settings, ConfigLoggingInterface logger) { return VaultConfigStorage.runsHere(settings, logger); }

    @Override
    public List<StorageInstanceSpec> defaultInstances(BootstrapConfigContext bootstrapCtx)
        { return Collections.singletonList(StorageInstanceSpec.builder(VaultConfigStorage.STORAGE_ID).build()); }

    /**
     * {@inheritDoc} Parameters: {@code address} (String), {@code token} ({@link SecretValue}), {@code engine}
     * (String), {@code kvVersion} (1 or 2). Missing ones come from the bootstrap configuration.
     */
    @Override
    public ConfigStorageInstance createInstance(StorageInstanceSpec spec, ConfigFactoryContext ctx)
        {
        Map<String, Object> parameters = spec.getParameters();
        for (Map.Entry<String, Object> e : parameters.entrySet())
            { check(e.getKey(), e.getValue()); }
        String id = VaultConfigStorage.STORAGE_ID;
        if (spec.getInstanceName().isPresent())
            { id += ":"+spec.getInstanceName().get(); }
        else if (parameters.get(VaultConfigStorage.P_ADDRESS) != null)
            { id += "@"+describeAddress((String) parameters.get(VaultConfigStorage.P_ADDRESS)); }
        return new VaultConfigStorage(id, parameters);
        }

    /* empty or all zero: erase() zero-fills, it leaves no other mark */
    private static boolean isErased(SecretValue value)
        {
        byte[] bytes = value.getValue();
        if (bytes == null)
            { return true; }
        int any = 0;
        for (byte b : bytes)
            { any |= b; }
        return any == 0;
        }

    /** a part of the address for diagnostics: scheme, host and port; never user info, path or query. */
    static String describeAddress(String address)
        {
        try
            {
            java.net.URI uri = new java.net.URI(address.trim());
            if (uri.getHost() != null)
                { return uri.getScheme()+"://"+uri.getHost()+((uri.getPort() >= 0) ? ":"+uri.getPort() : ""); }
            }
        catch (java.net.URISyntaxException e)
            {
            // fall through
            }
        return "(address given in code)";
        }

    /* values are never put into messages: they may be credentials */
    private static void check(String key, Object value)
        {
        boolean valid;
        switch (key)
            {
            case VaultConfigStorage.P_ADDRESS:
            case VaultConfigStorage.P_ENGINE:
                valid = (value instanceof String) && !((String) value).trim().isEmpty();
                break;
            case VaultConfigStorage.P_TOKEN:
                valid = (value instanceof SecretValue);
                if (valid && isErased((SecretValue) value))
                    {
                    throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID,
                            "Vault: the token of this source was erased; a source with a token serves one factory only (the factory erases it at close)");
                    }
                break;
            case VaultConfigStorage.P_KV_VERSION:
                valid = (value instanceof Number) && ((((Number) value).intValue() == 1) || (((Number) value).intValue() == 2));
                break;
            default:
                throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID, "Vault: unknown instance parameter "+key);
            }
        if (!valid)
            { throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID, "Vault: invalid value for instance parameter "+key); }
        }
}
//___EOF___
