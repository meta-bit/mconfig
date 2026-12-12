package org.metabit.platform.support.config.impl.source.kubernetes.fabric8;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.source.kubernetes.fabric8.KubernetesFabric8Features;

import static org.junit.jupiter.api.Assertions.*;

/** MLIB-180 decision 8: KUBERNETES_MAX_VALUE_SIZE is lowering only, also in the Fabric8 module. */
class KubernetesFabric8ValueSizeTest
{
    @Test
    void settingIsRenamedAndUseMinimum()
        {
        assertEquals("KUBERNETES_MAX_VALUE_SIZE", KubernetesFabric8Features.MAX_VALUE_SIZE.name());
        assertEquals(ConfigFeature.SettingOverride.USE_MINIMUM, KubernetesFabric8Features.MAX_VALUE_SIZE.getSettingOverride());
        assertTrue(KubernetesFabric8Features.ALL.stream().noneMatch(f->f.name().equals("KUBERNETES_MAX_KEY_SIZE")));
        }

    @Test
    void limitCanOnlyBeLoweredEvenFromCode()
        {
        KubernetesFabric8ConfigStorage storage = new KubernetesFabric8ConfigStorage();
        storage.lowerMaxKeySize(64L*1024*1024, "code");
        assertEquals(1024*1024, storage.getMaxValueSize(), "1 MiB is the ceiling");
        storage.lowerMaxKeySize(4096, "the settings");
        storage.lowerMaxKeySize(8192, "the kubernetes bootstrap configuration");
        assertEquals(4096, storage.getMaxValueSize());
        }
}
//___EOF___
