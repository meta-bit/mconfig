package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * the deprecated fact-like features (HOSTNAME, CURRENT_USER_ID, CURRENT_PLATFORM_OS; MLIB-159) read the facts, and set
 * in code they assert them. The host name is determined on first read and never fails the factory start (MLIB-138).
 */
@SuppressWarnings("deprecation")
class FactLikeFeaturesTest
{
    @Test
    void hostNameIsDeterminedOnFirstReadOnly()
        {
        AtomicInteger calls = new AtomicInteger();
        ConfigFactorySettings settings = new ConfigFactorySettings();
        settings.setHostDetection(()->{ calls.incrementAndGet(); return "box-1"; });
        assertEquals(0, calls.get());
        assertEquals("box-1", settings.getString(ConfigFeature.HOSTNAME));
        assertEquals("box-1", settings.getString(ConfigFeature.HOSTNAME));
        assertEquals(1, calls.get());
        }

    @Test
    void undeterminableHostNameIsNullNotAnError()
        {
        ConfigFactorySettings settings = new ConfigFactorySettings();
        settings.setHostDetection(()->{ throw new IllegalStateException("lookup failed"); });
        assertNull(settings.getString(ConfigFeature.HOSTNAME));
        assertFalse(settings.isSet(ConfigFeature.HOSTNAME));
        }

    @Test
    void explicitHostNameWinsWithoutLookup()
        {
        ConfigFactorySettings settings = new ConfigFactorySettings();
        settings.setHostDetection(()->fail("must not be called"));
        settings.setString(ConfigFeature.HOSTNAME, "given");
        assertEquals("given", settings.getString(ConfigFeature.HOSTNAME));
        }

    /** the builder no longer runs the deprecated PlatformDetector: CURRENT_PLATFORM_OS is the fact, as the old type */
    @Test
    void platformOsFeatureReadsTheFact() throws Exception
        {
        try (ConfigFactory factory = builder("osFactApp").setFact(ConfigFactKey.OS, "windows").build())
            {
            assertEquals(org.metabit.platform.support.osdetection.OperatingSystem.WINDOWS,
                    ConfigFactoryDiagnostics.settingsOf(factory).getObject(ConfigFeature.CURRENT_PLATFORM_OS, org.metabit.platform.support.osdetection.OperatingSystem.class));
            }
        try (ConfigFactory factory = builder("osDetectedApp").build())
            {
            assertEquals(org.metabit.platform.support.config.facts.PlatformDetection.operatingSystem().name(),
                    factory.getFacts().get(ConfigFactKey.OS).get().getDisplayValue(), "detected in the facts package");
            assertEquals(org.metabit.platform.support.osdetection.OperatingSystem.of(org.metabit.platform.support.config.facts.PlatformDetection.operatingSystem()),
                    ConfigFactoryDiagnostics.settingsOf(factory).getObject(ConfigFeature.CURRENT_PLATFORM_OS, org.metabit.platform.support.osdetection.OperatingSystem.class));
            }
        }

    /** code that still sets the deprecated feature asserts the fact, so its effect (search paths) stays */
    @Test
    void platformOsFeatureSetInCodeAssertsTheFact() throws Exception
        {
        DefaultConfigFactoryBuilder b = builder("osFeatureApp");
        b.setFeature(ConfigFeature.CURRENT_PLATFORM_OS, org.metabit.platform.support.osdetection.OperatingSystem.MACOS);
        try (ConfigFactory factory = b.build())
            {
            ConfigFact os = factory.getFacts().get(ConfigFactKey.OS).get();
            assertEquals("MACOS", os.getDisplayValue());
            assertEquals(ConfigFact.Level.EXPLICIT, os.getLevel());
            assertEquals("feature CURRENT_PLATFORM_OS", os.getPublisherID());
            }
        }

    private static DefaultConfigFactoryBuilder builder(String app)
        {
        DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", app);
        b.setTestMode(true);
        return b;
        }
}
//___EOF___
