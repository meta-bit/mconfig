package org.metabit.platform.support.config.impl.source.kubernetes.fabric8;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.source.kubernetes.fabric8.KubernetesFabric8Features;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.interfaces.StorageCategory;
import org.metabit.platform.support.config.source.mounted.MountedDirectoryStorage;
import org.metabit.platform.support.config.source.mounted.SecretDirectoryStorage;
import org.metabit.platform.support.config.ConfigFactKey;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.spi.SingleInstanceStorageProvider;

/**
 * describes this module: the Kubernetes storage based on Fabric8 and its features ({@link KubernetesFabric8Features}).
 * It shares the capability {@code kubernetes} with the JDK-HTTP-client module; only one of the two may be used.
 */
public final class KubernetesFabric8Module implements ConfigModuleInterface
{
    /** the module ID */
    static final String MODULE_ID = "source-kubernetes-fabric8";

    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder(MODULE_ID)
                .capability("kubernetes", "KUBERNETES_")
                .features(KubernetesFabric8Features.ALL)
                // tenant = namespace always; host, node, role from the own pod with readOwnPod (MLIB-158)
                .fact(ConfigFactKey.TENANT).fact(ConfigFactKey.HOST).fact(ConfigFactKey.NODE).fact(ConfigFactKey.ROLE)
                .bootstrapConfig(KubernetesFabric8Features.BOOTSTRAP_CONFIG_NAME, "/META-INF/mconfig/source-kubernetes-fabric8.mconfig-schema.json")
                .storage(KubernetesFabric8ConfigStorage.STORAGE_ID, StorageCategory.DEPLOYMENT, ()->new SingleInstanceStorageProvider(
                        KubernetesFabric8ConfigStorage.STORAGE_ID, "Kubernetes API (Fabric8)", KubernetesFabric8ConfigStorage::runsHere,
                        KubernetesFabric8ConfigStorage::new))
                // mounted volumes come from the pod spec, as environment variables do: SESSION scope (MLIB-180).
                // ConfigMap volumes: deployment configuration, read through the format modules (MLIB-169)
                .storage(KubernetesFabric8ConfigStorage.MOUNTS_STORAGE_ID, StorageCategory.DEPLOYMENT, ()->new SingleInstanceStorageProvider(
                        KubernetesFabric8ConfigStorage.MOUNTS_STORAGE_ID, "Kubernetes mounted ConfigMap volumes (Fabric8)", KubernetesFabric8ConfigStorage::runsHere,
                        ()->new MountedDirectoryStorage(KubernetesFabric8ConfigStorage.MOUNTS_STORAGE_ID, ConfigScope.SESSION,
                                new KubernetesFabric8MountPoints(KubernetesFabric8MountPoints.Kind.CONFIG_MAPS))))
                // Secret volumes: <dir>/<config>/<key>, one file per key, secret by source; local secret store
                .storage(KubernetesFabric8ConfigStorage.SECRET_MOUNTS_STORAGE_ID, StorageCategory.SECRET_STORE_LOCAL, ()->new SingleInstanceStorageProvider(
                        KubernetesFabric8ConfigStorage.SECRET_MOUNTS_STORAGE_ID, "Kubernetes mounted Secret volumes (Fabric8)", KubernetesFabric8ConfigStorage::runsHere,
                        ()->new SecretDirectoryStorage(KubernetesFabric8ConfigStorage.SECRET_MOUNTS_STORAGE_ID, ConfigScope.SESSION,
                                new KubernetesFabric8MountPoints(KubernetesFabric8MountPoints.Kind.SECRETS))))
                .build();
        }
}
//___EOF___
