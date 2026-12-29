package org.metabit.platform.support.config.source.envvar;

import org.metabit.platform.support.config.ConfigFactKey;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.interfaces.StorageCategory;
import org.metabit.platform.support.config.spi.SingleInstanceStorageProvider;

/**
 * describes this module: the environment-variable storage and its features ({@link EnvVarFeatures}), and the facts
 * operators may assert through environment variables when the application allows it.
 */
public final class EnvVarModule implements ConfigModuleInterface
{
    /** the module ID */
    static final String MODULE_ID = "source-envvar";

    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder(MODULE_ID)
                .capability("envvar", "ENVVAR_")
                .features(EnvVarFeatures.ALL)
                // MCONFIG_HOSTNAME, MCONFIG_ROLE, MCONFIG_CLUSTER, MCONFIG_ENVIRONMENT (EnvVarConfigStorage.FACT_VARIABLES)
                .fact(ConfigFactKey.HOST).fact(ConfigFactKey.ROLE).fact(ConfigFactKey.CLUSTER).fact(ConfigFactKey.ENVIRONMENT)
                .storage("envvar", StorageCategory.DEPLOYMENT,
                        ()->new SingleInstanceStorageProvider(EnvVarConfigStorage.STORAGE_ID, "environment variables", EnvVarConfigStorage::new))
                .build();
        }
}
//___EOF___
