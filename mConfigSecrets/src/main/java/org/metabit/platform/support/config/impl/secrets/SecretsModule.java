package org.metabit.platform.support.config.impl.secrets;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;

/**
 * describes this module: the secrets adapter, through which secrets providers ({@code ConfigSecretsProvider}) of other
 * modules take part like storages (MLIB-152). Secret entries themselves are core's.
 */
public final class SecretsModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("secrets")
                .secretsAdapter("secrets", SecretsStorageAdapter::new)
                .build();
        }
}
//___EOF___
