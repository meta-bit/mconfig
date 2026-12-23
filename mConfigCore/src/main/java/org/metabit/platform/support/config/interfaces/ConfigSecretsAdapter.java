package org.metabit.platform.support.config.interfaces;

/**
 * turns a {@link ConfigSecretAccess} into a {@link ConfigStorageProvider}, so its instances take part in the
 * factory like storages: test, default instances, sharing, rank within a scope, {@code addSource(spec)}, close.
 * <p>
 * Contributed by {@code mConfigSecrets} ({@code .secretsAdapter(...)} in its descriptor). Without one, the factory
 * refuses every secret access with a WARNING and a {@code SOURCE_UNAVAILABLE} event (detail code
 * {@code SECRETS_ADAPTER_MISSING}). Not meant to be implemented by other modules.
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.0 (MLIB-152, decision of 2026-12-03)
 */
public interface ConfigSecretsAdapter
{
    /**
     * @param access   the secret access
     * @param category the category its module declared, for the rank within a scope
     * @return a storage provider with the secret access's ID as storage ID
     */
    ConfigStorageProvider adapt(ConfigSecretAccess access, StorageCategory category);
}
//___EOF___
