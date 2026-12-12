package org.metabit.platform.support.config.source.vault;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.interfaces.StorageCategory;

/** describes this module: the HashiCorp Vault storage and its features ({@link VaultFeatures}). */
public final class VaultModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("source-vault")
                .capability("vault", "VAULT_")
                .features(VaultFeatures.ALL)
                .bootstrapConfig(VaultFeatures.BOOTSTRAP_CONFIG_NAME, "/META-INF/mconfig/source-vault.mconfig-schema.json")
                .storage(VaultConfigStorage.STORAGE_ID, StorageCategory.SECRET_STORE_SHARED, VaultStorageProvider::new)
                .build();
        }
}
//___EOF___
