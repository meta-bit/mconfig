package org.metabit.platform.support.config.impl.source.mounted;

import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.interfaces.StorageCategory;
import org.metabit.platform.support.config.source.mounted.MountedSecretsFeatures;
import org.metabit.platform.support.config.source.mounted.SecretDirectoryStorage;
import org.metabit.platform.support.config.spi.SingleInstanceStorageProvider;

/**
 * describes this module: its settings ({@link MountedSecretsFeatures}) and the storage {@value #DECLARED_STORAGE_ID}
 * for the secret directories the application declares ({@link MountedSecretsFeatures#DIRECTORIES}; Docker/Compose,
 * Podman, systemd; MLIB-204), active only when that setting is not empty. Platform modules (Kubernetes) contribute
 * {@code MountedDirectoryStorage} and {@code SecretDirectoryStorage} under their own storage IDs, with their own
 * directories (MLIB-180).
 */
public final class MountedSecretsModule implements ConfigModuleInterface
{
    /**
     * the storage ID of the declared secret directories. A literal here, as StorageOrderTest reads the descriptors'
     * source; equal to {@link MountedSecretsFeatures#DECLARED_STORAGE_ID} (checked by a test).
     */
    static final String DECLARED_STORAGE_ID = "declared-secrets";

    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("source-mounted-secrets")
                .capability("mounted-secrets", "MOUNTED_SECRETS_")
                .features(MountedSecretsFeatures.ALL)
                // MLIB-204 D3 (a): the operator may declare directories only if the application delegates runtime
                // settings in code (ALLOW_MCONFIG_RUNTIME_SETTINGS); never through a plain environment variable
                .runtimeSetting(MountedSecretsFeatures.DIRECTORIES.name(), MountedSecretsFeatures.DIRECTORIES)
                // like Secret volumes: deployment-provided, SESSION scope by default, local secret store
                .storage(DECLARED_STORAGE_ID, StorageCategory.SECRET_STORE_LOCAL, ()->new SingleInstanceStorageProvider(
                        DECLARED_STORAGE_ID, "declared secret directories", MountedSecretsModule::declared,
                        ()->new SecretDirectoryStorage(DECLARED_STORAGE_ID, ConfigScope.SESSION, new DeclaredSecretDirectories())))
                .build();
        }

    /** active only with directories declared: nothing is detected automatically */
    static boolean declared(FactorySettings settings, ConfigLoggingInterface logger)
        {
        for (String entry : settings.getStrings(MountedSecretsFeatures.DIRECTORIES))
            {
            if ((entry != null) && !entry.trim().isEmpty())
                { return true; }
            }
        return false;
        }
}
//___EOF___
