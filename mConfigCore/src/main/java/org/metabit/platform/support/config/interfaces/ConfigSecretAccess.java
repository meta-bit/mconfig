package org.metabit.platform.support.config.interfaces;

import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.StorageInstanceSpec;

import java.util.List;

/**
 * secret access: one kind of place that hands out single secrets on request. Either a secret store mConfig connects
 * to (mediated access: an OS credential store, a cloud secret manager looked up by name), or a store mConfig reads
 * itself, with nothing external in between (direct access: a key store file). For places that deliver whole configurations, implement a
 * {@link ConfigStorageProvider} instead; that is how the Vault, AWS Secrets Manager and Kubernetes connectors work.
 * <p>
 * Contributed through a module's {@link ConfigModuleDescriptor} ({@code .secretAccess(id, category, supplier)}). The
 * module needs {@code mConfigSecrets} at run time: its adapter turns each {@link ConfigSecretAccessInstance} into a
 * storage instance and applies the rules once for all secret accesses (lookup per configuration, absent vs.
 * unavailable, events, redaction, location naming, no silent writes). Without {@code mConfigSecrets}, the secret
 * access is refused with a WARNING.
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.1; in 0.9.0 named {@code ConfigSecretsProvider} (which replaced {@code ConfigSecretsProviderInterface},
 * MLIB-152 option 2). Renamed because "secrets provider" commonly means any integration supplying secrets (MLIB-190).
 */
public interface ConfigSecretAccess
{
    /** @return the ID ({@code keychain}, {@code gcp-secrets}, ...); also the storage ID of its instances */
    String getAccessID();

    /**
     * may this provider run with these settings (platform, test mode)?
     *
     * @param settings the factory's settings
     * @param logger   the factory's logger
     * @return false to refuse
     */
    boolean test(FactorySettings settings, ConfigLoggingInterface logger);

    /**
     * the instances this provider contributes without being asked, from its bootstrap configuration.
     *
     * @param bootstrapCtx restricted view for reading bootstrap configuration
     * @return the specs; empty if none. Never null.
     */
    List<StorageInstanceSpec> defaultInstances(BootstrapConfigContext bootstrapCtx);

    /**
     * the scope of a default instance (one from {@link #defaultInstances}). Instances the application adds with
     * {@code addSource(...)} carry their scope in the source and don't ask.
     * <p>
     * The default derives it from the category the module declared for this provider: {@link StorageCategory#SECRET_STORE_LOCAL}
     * → {@link ConfigScope#USER}, {@link StorageCategory#SECRET_STORE_SHARED} → {@link ConfigScope#CLOUD}; any other
     * category → null. Override it for another scope, or a different one per instance.
     *
     * @param spec     the default instance's spec
     * @param category the category declared in the module descriptor
     * @return the scope; null: the instance gets no default location (reported as a WARNING), so it is read only
     * where the application adds it
     * @since 0.9.0
     */
    default ConfigScope defaultScope(StorageInstanceSpec spec, StorageCategory category)
        {
        if (category == StorageCategory.SECRET_STORE_LOCAL)
            { return ConfigScope.USER; }
        if (category == StorageCategory.SECRET_STORE_SHARED)
            { return ConfigScope.CLOUD; }
        return null;
        }

    /**
     * open one instance: a connection, account or keyring.
     *
     * @param spec         the instance's parameters
     * @param bootstrapCtx restricted view for reading bootstrap configuration
     * @return the open instance
     * @throws ConfigCheckedException if it can't be opened now; the instance counts as unavailable
     */
    ConfigSecretAccessInstance open(StorageInstanceSpec spec, BootstrapConfigContext bootstrapCtx) throws ConfigCheckedException;
}
//___EOF___
