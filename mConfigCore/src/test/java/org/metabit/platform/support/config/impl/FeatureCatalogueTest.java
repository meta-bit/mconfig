package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-169, phase 1: each factory has a feature catalogue of its own; a module seen by one factory is unknown to
 * another. Phase 0: the logger is chosen before the component file is read.
 */
class FeatureCatalogueTest
{
    private static final ConfigFeatureInterface ONE = new ConfigFeatureBase("FCATTEST_ONE", ConfigFeature.ValueType.STRING, "d");

    @Test
    @SuppressWarnings("deprecation")
    void moduleFeatureIsKnownOnlyToTheFactoryThatHasTheModule() throws Exception
        {
        DefaultConfigFactoryBuilder withModule = new DefaultConfigFactoryBuilder("ACME", "catalogueApp");
        withModule.setTestMode(true);
        withModule.additionalModulesForTest.add(()->ConfigModuleDescriptor.builder("fcattest")
                .capability("fcattest", "FCATTEST_").feature(ONE).deprecatedAlias("FCATTEST_OLD", ONE).build());
        try (ConfigFactory a = withModule.build())
            {
            ConfigFactorySettings s = settingsOf(a);
            assertSame(ONE, s.lookupFeature("fcattest_one"), "case-insensitive");
            assertSame(ONE, s.lookupFeature("FCATTEST_OLD"));
            assertTrue(s.isDeprecatedFeatureName("FCATTEST_OLD"));
            assertSame(ConfigFeature.TEST_MODE, s.lookupFeature("TEST_MODE"), "core features are always known");
            }

        DefaultConfigFactoryBuilder without = new DefaultConfigFactoryBuilder("ACME", "catalogueApp");
        without.setTestMode(true);
        try (ConfigFactory b = without.build())
            {
            ConfigFactorySettings s = settingsOf(b);
            assertNull(s.lookupFeature("FCATTEST_ONE"), "another factory's module is unknown here");
            assertFalse(s.isDeprecatedFeatureName("FCATTEST_OLD"));
            assertNotNull(ConfigFeatureRegistry.get("FCATTEST_ONE"), "the deprecated static registry still knows it");
            }
        }

    /** documented behaviour: logger choice settings in the component file have no effect (the logger exists first). */
    @Test
    void loggerSettingFromTheComponentFileIsNotHonoured() throws Exception
        {
        Path target = Paths.get("target/mlib169-logger-from-component-file.log"); // named in the test resource
        Files.deleteIfExists(target);
        DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "loggerFromFileApp");
        b.setTestMode(true);
        try (ConfigFactory factory = b.build())
            {
            factory.getConfig("anything");
            }
        catch (ConfigException expected)
            {
            // no such configuration; only the logger matters here
            }
        assertFalse(Files.exists(target), "the redirect target from the component file must not be used");

        // control: the same value from code is used, so the path form itself works
        DefaultConfigFactoryBuilder fromCode = new DefaultConfigFactoryBuilder("ACME", "loggerFromCodeApp");
        fromCode.setTestMode(true);
        fromCode.setFeature(ConfigFeature.LOGGING_REDIRECT_TARGET, "file:"+target);
        try (ConfigFactory factory = fromCode.build())
            {
            assertTrue(Files.exists(target), "set in code, the redirect target is used");
            }
        Files.deleteIfExists(target);
        }

    private static ConfigFactorySettings settingsOf(ConfigFactory factory) throws Exception
        {
        Field f = DefaultConfigFactory.class.getDeclaredField("ctx");
        f.setAccessible(true);
        return ((ConfigFactoryInstanceContext) f.get(factory)).getSettings();
        }
}
//___EOF___
