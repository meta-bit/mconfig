package org.metabit.platform.support.config.interfaces;

/**
 * turns a {@link ConfigSecretsProvider} into a {@link ConfigStorageProvider}, so its instances take part in the
 * factory like storages: test, default instances, sharing, rank within a scope, {@code addSource(spec)}, close.
 * <p>
 * Contributed by {@code mConfigSecrets} ({@code .secretsAdapter(...)} in its descriptor). Without one, the factory
 * refuses every secrets provider with a WARNING and a {@code SOURCE_UNAVAILABLE} event (detail code
 * {@code SECRETS_ADAPTER_MISSING}). Not meant to be implemented by other modules.
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.0 (MLIB-152, decision of 2026-12-03)
 */
public interface ConfigSecretsAdapter
{
    /**
     * @param provider the secrets provider
     * @param category the category its module declared, for the rank within a scope
     * @return a storage provider with the secrets provider's ID as storage ID
     */
    ConfigStorageProvider adapt(ConfigSecretsProvider provider, StorageCategory category);
}
//___EOF___
