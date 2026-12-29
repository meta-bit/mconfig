package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-169, phase 1: each factory has a feature catalogue of its own; a module seen by one factory is unknown to
 * another. The logger is chosen after the component file is read (phase 3).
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

    /**
     * the component file's redirect target takes effect (the logger is chosen after the file); its relative path is
     * resolved against the working directory, and the resolved path is logged.
     */
    @Test
    void redirectTargetFromTheComponentFileIsUsed() throws Exception
        {
        Path target = Paths.get("target/mlib169-logger-from-component-file.log"); // named in the test resource
        Files.deleteIfExists(target);
        DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "loggerFromFileApp");
        b.setTestMode(true);
        try (ConfigFactory factory = b.build())
            {
            assertTrue(Files.exists(target), "the redirect target from the component file is used");
            String content = new String(Files.readAllBytes(target), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(content.contains("mConfig log file "+target.toAbsolutePath()), "the resolved path is logged: "+content);
            }
        Files.deleteIfExists(target);
        }

    /** code wins over the component file. */
    @Test
    void absoluteRedirectTargetFromCodeWinsOverTheFile(@TempDir Path tmp) throws Exception
        {
        Path relativeTarget = Paths.get("target/mlib169-logger-from-component-file.log"); // named in the test resource
        Files.deleteIfExists(relativeTarget);
        Path fromCodeTarget = tmp.resolve("code-wins.log");
        DefaultConfigFactoryBuilder fromCode = new DefaultConfigFactoryBuilder("ACME", "loggerFromFileApp");
        fromCode.setTestMode(true);
        fromCode.setFeature(ConfigFeature.LOGGING_REDIRECT_TARGET, "file:"+fromCodeTarget.toAbsolutePath());
        try (ConfigFactory factory = fromCode.build())
            {
            assertTrue(Files.exists(fromCodeTarget), "set in code, the code's redirect target is used");
            assertFalse(Files.exists(relativeTarget), "the file's redirect target is not used when code set one");
            }
        }

    private static ConfigFactorySettings settingsOf(ConfigFactory factory) throws Exception
        {
        Field f = DefaultConfigFactory.class.getDeclaredField("ctx");
        f.setAccessible(true);
        return ((ConfigFactoryInstanceContext) f.get(factory)).getSettings();
        }
}
//___EOF___
