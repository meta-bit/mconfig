package org.metabit.platform.support.config.source.aws;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFactoryDiagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * a module feature set in the component's mconfig.properties takes effect, by its current name and by the name it
 * had before 0.9.0 (MLIB-164, MLIB-168).
 */
class ComponentFileFeatureTest
{
    @Test
    void componentFileSetsAwsFeature()
        {
        assertEquals("aws-from-file", bootstrapConfigName("awsComponentApp"));
        }

    @Test
    void nameBefore090InComponentFileNoLongerApplies()
        {
        assertEquals("aws", bootstrapConfigName("awsOldNameApp"), "AWS_BOOTSTRAP_CONFIG_NAME was removed in 0.9.0; the default applies");
        }

    private static String bootstrapConfigName(String application)
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", application).setTestMode(true).build())
            {
            return ConfigFactoryDiagnostics.settingsOf(factory).getString(AwsFeatures.BOOTSTRAP_CONFIG_NAME);
            }
        }
}
//___EOF___
