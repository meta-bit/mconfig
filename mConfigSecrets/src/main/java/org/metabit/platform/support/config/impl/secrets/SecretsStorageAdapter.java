package org.metabit.platform.support.config.impl.secrets;

import org.metabit.platform.support.config.StorageInstanceSpec;
import org.metabit.platform.support.config.interfaces.BootstrapConfigContext;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigSecretsAdapter;
import org.metabit.platform.support.config.interfaces.ConfigSecretAccess;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageProvider;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.interfaces.StorageCategory;

import java.util.List;

/**
 * the secrets adapter (MLIB-152 option 2, cut line 2): each {@link ConfigSecretAccess} becomes a
 * {@link ConfigStorageProvider}, each of its instances a {@link SecretsStorageInstance}. So secret accesses take part
 * like storages: test, default instances, sharing (rule D), rank within a scope, {@code addSource(spec)}, close.
 */
public final class SecretsStorageAdapter implements ConfigSecretsAdapter
{
    @Override
    public ConfigStorageProvider adapt(ConfigSecretAccess provider, StorageCategory category)
        { return new Provider(provider, category); }

    /** the storage provider around one secret access. */
    static final class Provider implements ConfigStorageProvider
    {
        private final ConfigSecretAccess provider;
        private final StorageCategory    category;

        Provider(ConfigSecretAccess provider, StorageCategory category)
            {
            this.provider = provider;
            this.category = category;
            }

        @Override
        public String getStorageID() { return provider.getAccessID(); }

        @Override
        public String getStorageName() { return "secret access "+provider.getAccessID(); }

        @Override
        public boolean test(FactorySettings settings, ConfigLoggingInterface logger) { return provider.test(settings, logger); }

        @Override
        public List<StorageInstanceSpec> defaultInstances(BootstrapConfigContext bootstrapCtx)
            {
            List<StorageInstanceSpec> specs = provider.defaultInstances(bootstrapCtx);
            return (specs != null) ? specs : List.of();
            }

        /** {@inheritDoc} The backend is opened in the instance's {@code postInit()}: opening needs the bootstrap view. */
        @Override
        public ConfigStorageInstance createInstance(StorageInstanceSpec spec, ConfigFactoryContext ctx)
            { return new SecretsStorageInstance(provider, category, spec); }
    }
}
//___EOF___
