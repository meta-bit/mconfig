package org.metabit.platform.support.config.source.envvar;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.interfaces.StorageCategory;
import org.metabit.platform.support.config.spi.SingleInstanceStorageProvider;

/** describes this module: the environment-variable storage and its features ({@link EnvVarFeatures}). */
public final class EnvVarModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("source-envvar")
                .capability("envvar", "ENVVAR_")
                .features(EnvVarFeatures.ALL)
                .storage("envvar", StorageCategory.DEPLOYMENT,
                        ()->new SingleInstanceStorageProvider(EnvVarConfigStorage.STORAGE_ID, "environment variables", EnvVarConfigStorage::new))
                .build();
        }
}
//___EOF___
