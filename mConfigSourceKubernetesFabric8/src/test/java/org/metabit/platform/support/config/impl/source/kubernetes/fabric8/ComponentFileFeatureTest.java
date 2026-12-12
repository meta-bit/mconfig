package org.metabit.platform.support.config.impl.source.kubernetes.fabric8;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.source.kubernetes.fabric8.KubernetesFabric8Features;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFactoryDiagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** a module feature set in the component's mconfig.properties takes effect (MLIB-164, MLIB-168). */
class ComponentFileFeatureTest
{
    @Test
    void componentFileSetsFabric8Feature()
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", "fabric8ComponentApp").setTestMode(true).build())
            {
            assertEquals("k8s-from-file", ConfigFactoryDiagnostics.settingsOf(factory).getString(KubernetesFabric8Features.BOOTSTRAP_CONFIG_NAME));
            }
        }
}
//___EOF___
