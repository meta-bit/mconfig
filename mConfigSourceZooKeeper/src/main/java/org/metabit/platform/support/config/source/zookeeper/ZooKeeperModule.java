package org.metabit.platform.support.config.source.zookeeper;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.interfaces.StorageCategory;
import org.metabit.platform.support.config.spi.SingleInstanceStorageProvider;

/** describes this module: the ZooKeeper storage and its features ({@link ZooKeeperFeatures}). */
public final class ZooKeeperModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("source-zookeeper")
                .capability("zookeeper", "ZOOKEEPER_")
                .features(ZooKeeperFeatures.ALL)
                .bootstrapConfig(ZooKeeperFeatures.BOOTSTRAP_CONFIG_NAME, "/META-INF/mconfig/source-zookeeper.mconfig-schema.json")
                .storage("zookeeper", StorageCategory.SHARED, ()->new SingleInstanceStorageProvider(ZooKeeperConfigStorage.STORAGE_ID,
                        "ZooKeeper", ZooKeeperConfigStorage::runsHere, ZooKeeperConfigStorage::new))
                .build();
        }
}
//___EOF___
