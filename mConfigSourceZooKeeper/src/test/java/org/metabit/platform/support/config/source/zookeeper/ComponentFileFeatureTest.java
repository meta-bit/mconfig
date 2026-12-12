package org.metabit.platform.support.config.source.zookeeper;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFactoryDiagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** a module feature set in the component's mconfig.properties takes effect (MLIB-164, MLIB-168). */
class ComponentFileFeatureTest
{
    @Test
    void componentFileSetsZooKeeperFeature()
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", "zookeeperComponentApp").setTestMode(true).build())
            {
            assertEquals("zookeeper-from-file", ConfigFactoryDiagnostics.settingsOf(factory).getString(ZooKeeperFeatures.BOOTSTRAP_CONFIG_NAME));
            }
        }
}
//___EOF___
