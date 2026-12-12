package org.metabit.platform.support.config.source.windowsregistry.jni;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFactoryDiagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * a module feature set in the component's mconfig.properties takes effect, by its current name and by the name it
 * had before 0.9.0 (MLIB-164, MLIB-168). Runs on any OS: the feature is registered even where the storage is off.
 */
class ComponentFileFeatureTest
{
    @Test
    void componentFileSetsRegistryBasePath()
        {
        assertEquals("Software\\FromFile", basePath("registryComponentApp"));
        }

    @Test
    void nameBefore090InComponentFileNoLongerApplies()
        {
        assertNull(basePath("registryOldNameApp"), "REGISTRY_BASE_PATH was removed in 0.9.0");
        }

    private static String basePath(String application)
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", application).setTestMode(true).build())
            {
            return ConfigFactoryDiagnostics.settingsOf(factory).getString(WinRegistryJNIFeatures.WINDOWS_REGISTRY_BASE_PATH);
            }
        }
}
//___EOF___
