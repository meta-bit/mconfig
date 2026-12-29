package org.metabit.platform.support.config.impl.source.kubernetes;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.source.kubernetes.KubernetesFeatures;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.interfaces.StorageCategory;
import org.metabit.platform.support.config.source.mounted.MountedDirectoryStorage;
import org.metabit.platform.support.config.source.mounted.SecretDirectoryStorage;
import org.metabit.platform.support.config.ConfigFactKey;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.spi.SingleInstanceStorageProvider;

/**
 * describes this module: the Kubernetes storage (JDK HTTP client) and its features ({@link KubernetesFeatures}).
 * It shares the capability {@code kubernetes} with the Fabric8 module; only one of the two may be used.
 */
public final class KubernetesModule implements ConfigModuleInterface
{
    /** the module ID */
    static final String MODULE_ID = "source-kubernetes";

    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder(MODULE_ID)
                .capability("kubernetes", "KUBERNETES_")
                .features(KubernetesFeatures.ALL)
                // tenant = namespace always; host, node, role from the own pod with readOwnPod (MLIB-158)
                .fact(ConfigFactKey.TENANT).fact(ConfigFactKey.HOST).fact(ConfigFactKey.NODE).fact(ConfigFactKey.ROLE)
                .bootstrapConfig(KubernetesFeatures.BOOTSTRAP_CONFIG_NAME, "/META-INF/mconfig/source-kubernetes.mconfig-schema.json")
                .storage(KubernetesConfigStorage.STORAGE_ID, StorageCategory.DEPLOYMENT, ()->new SingleInstanceStorageProvider(
                        KubernetesConfigStorage.STORAGE_ID, "Kubernetes API ConfigSource", KubernetesConfigStorage::runsHere, KubernetesConfigStorage::new))
                // mounted volumes come from the pod spec, as environment variables do: SESSION scope (MLIB-180).
                // ConfigMap volumes: deployment configuration, read through the format modules (MLIB-169)
                .storage(KubernetesConfigStorage.MOUNTS_STORAGE_ID, StorageCategory.DEPLOYMENT, ()->new SingleInstanceStorageProvider(
                        KubernetesConfigStorage.MOUNTS_STORAGE_ID, "Kubernetes mounted ConfigMap volumes", KubernetesConfigStorage::runsHere,
                        ()->new MountedDirectoryStorage(KubernetesConfigStorage.MOUNTS_STORAGE_ID, ConfigScope.SESSION,
                                new KubernetesMountPoints(KubernetesMountPoints.Kind.CONFIG_MAPS))))
                // Secret volumes: <dir>/<config>/<key>, one file per key, secret by source; local secret store
                .storage(KubernetesConfigStorage.SECRET_MOUNTS_STORAGE_ID, StorageCategory.SECRET_STORE_LOCAL, ()->new SingleInstanceStorageProvider(
                        KubernetesConfigStorage.SECRET_MOUNTS_STORAGE_ID, "Kubernetes mounted Secret volumes", KubernetesConfigStorage::runsHere,
                        ()->new SecretDirectoryStorage(KubernetesConfigStorage.SECRET_MOUNTS_STORAGE_ID, ConfigScope.SESSION,
                                new KubernetesMountPoints(KubernetesMountPoints.Kind.SECRETS))))
                .build();
        }
}
//___EOF___
