package org.metabit.platform.support.config.source.envvar;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFact;
import org.metabit.platform.support.config.ConfigFactKey;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFeature;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-158: operators assert facts with MCONFIG_HOSTNAME, MCONFIG_ROLE, MCONFIG_CLUSTER and MCONFIG_ENVIRONMENT, only
 * when the application allows it (ALLOW_MCONFIG_RUNTIME_SETTINGS, D9). Hermetic: the test environment only.
 */
class EnvVarFactsTest
{
    private static ConfigFactoryBuilder builder(boolean allowed, String... nameValuePairs)
        {
        Map<String, String> env = new HashMap<>();
        for (int i = 0; i < nameValuePairs.length; i += 2)
            { env.put(nameValuePairs[i], nameValuePairs[i+1]); }
        ConfigFactoryBuilder b = ConfigFactoryBuilder.create("ACME", "envFactsApp");
        b.setTestMode(true);
        b.setTestEnvironment(env);
        b.setFeature(EnvVarFeatures.REAL_ENVIRONMENT_IN_TEST_MODE, false);
        if (allowed)
            { b.setFeature(ConfigFeature.ALLOW_MCONFIG_RUNTIME_SETTINGS, true); }
        return b;
        }

    @Test
    void variablesAssertFactsWhenAllowed()
        {
        try (ConfigFactory factory = builder(true, "MCONFIG_HOSTNAME", "Web01.example.com", "MCONFIG_ROLE", "billing",
                "MCONFIG_CLUSTER", "eu-1", "MCONFIG_ENVIRONMENT", "prod").build())
            {
            ConfigFact host = factory.getFacts().get(ConfigFactKey.HOST).get();
            assertEquals("Web01.example.com", host.getDisplayValue());
            assertEquals(Arrays.asList("web01.example.com", "web01"), host.getKeyForms());
            assertEquals(ConfigFact.Level.EXPLICIT, host.getLevel());
            assertEquals(ConfigFact.Stability.STABLE, host.getStability());
            assertEquals(EnvVarModule.MODULE_ID, host.getPublisherID());
            assertEquals("billing", factory.getFacts().get(ConfigFactKey.ROLE).get().getDisplayValue());
            assertEquals("eu-1", factory.getFacts().get(ConfigFactKey.CLUSTER).get().getDisplayValue());
            assertEquals("prod", factory.getFacts().get(ConfigFactKey.ENVIRONMENT).get().getDisplayValue());
            }
        }

    @Test
    void variablesAreIgnoredUnlessAllowed()
        {
        try (ConfigFactory factory = builder(false, "MCONFIG_HOSTNAME", "web01", "MCONFIG_ROLE", "billing").build())
            {
            assertFalse(factory.getFacts().get(ConfigFactKey.ROLE).isPresent());
            factory.getFacts().get(ConfigFactKey.HOST).ifPresent(h -> assertEquals(ConfigFact.Level.DETECTED, h.getLevel(), "only detected"));
            }
        }

    @Test
    void emptyVariableAssertsNothing()
        {
        try (ConfigFactory factory = builder(true, "MCONFIG_ROLE", "  ").build())
            {
            assertFalse(factory.getFacts().get(ConfigFactKey.ROLE).isPresent());
            }
        }

    @Test
    void codeAndEnvironmentDisagreeingMakeTheFactConflicted()
        {
        ConfigFactoryBuilder b = builder(true, "MCONFIG_ROLE", "billing");
        b.setFact(ConfigFactKey.ROLE, "shipping");
        try (ConfigFactory factory = b.build())
            {
            ConfigFact role = factory.getFacts().get(ConfigFactKey.ROLE).get();
            assertTrue(role.isConflicted(), "both asserted; no silent winner");
            assertTrue(role.getKeyForms().isEmpty());
            }
        }
}
//___EOF___
