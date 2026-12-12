package org.metabit.platform.support.config.impl.source.mounted;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.source.mounted.MountedSecretsFeatures;

/**
 * describes this module: its settings ({@link MountedSecretsFeatures}). It contributes no storage of its own; platform
 * modules (Kubernetes) contribute {@code MountedDirectoryStorage} and {@code SecretDirectoryStorage} under their own
 * storage IDs, with their own directories (MLIB-180).
 */
public final class MountedSecretsModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("source-mounted-secrets")
                .capability("mounted-secrets", "MOUNTED_SECRETS_")
                .features(MountedSecretsFeatures.ALL)
                .build();
        }
}
//___EOF___
