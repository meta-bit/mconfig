package org.metabit.platform.support.config.source.vault;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFactoryDiagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * a module feature set in the component's mconfig.properties takes effect, also when the module's classes were not
 * loaded before build(): the module descriptor registers it (MLIB-164, MLIB-168).
 */
class ComponentFileFeatureTest
{
    @Test
    void componentFileSetsVaultFeature()
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", "vaultComponentApp").setTestMode(true).build())
            {
            assertEquals("vault-from-file", ConfigFactoryDiagnostics.settingsOf(factory).getString(VaultFeatures.BOOTSTRAP_CONFIG_NAME));
            }
        }
}
//___EOF___
