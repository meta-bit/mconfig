package org.metabit.platform.support.config.source.hardcoded;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.ConfigFactoryDiagnostics;


import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * self-configuration per component (MLIB-134).
 * Test resources:
 * <ul>
 * <li>component file .config/metabit/SELF_CONFIG_TEST/mconfig.properties: COMMENTS_READING=true, DESCRIPTION_ON_CREATE=false,
 *     TEST_MODE=true (allowed), ALLOW_APPLICATION_POLICY_LOCATIONS=true (refused, code only)</li>
 * <li>former global file .config/metabit/mConfig/mconfig.properties (ignored since 0.9.0): COMMENTS_WRITING=true, DESCRIPTION_ON_CREATE=true,
 *     TEST_MODE=true and ALLOW_MCONFIG_RUNTIME_SETTINGS=true (must have no effect)</li>
 * </ul>
 */
public class SelfConfigurationIntegrationTest
{
    private static final String COMPONENT       = "SELF_CONFIG_TEST";
    private static final String OTHER_COMPONENT = "OTHER_COMPONENT";

    @Test
    public void componentFileAppliesToItsOwnFactory() throws Exception
    {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", COMPONENT).build())
            {
            FactorySettings settings = getSettingsFromFactory(factory);
            assertTrue(settings.getBoolean(ConfigFeature.COMMENTS_READING));
            assertTrue(settings.getBoolean(ConfigFeature.TEST_MODE), "a component may set its own test mode in its file");
            }
    }

    @Test
    public void componentFileDoesNotAffectOtherComponents() throws Exception
    {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", OTHER_COMPONENT).build())
            {
            FactorySettings settings = getSettingsFromFactory(factory);
            assertFalse(settings.getBoolean(ConfigFeature.COMMENTS_READING), "another component's file must not apply");
            assertFalse(settings.getBoolean(ConfigFeature.TEST_MODE), "another component's file must not apply");
            }
    }

    @Test
    public void formerGlobalFileIsNotRead() throws Exception
    {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", OTHER_COMPONENT).build())
            {
            FactorySettings settings = getSettingsFromFactory(factory);
            assertFalse(settings.getBoolean(ConfigFeature.COMMENTS_WRITING), "the former global file is ignored since 0.9.0");
            assertFalse(settings.isExplicitlySet(ConfigFeature.DESCRIPTION_ON_CREATE), "the former global file is ignored since 0.9.0");
            }
    }

    @Test
    public void codeWinsOverFiles() throws Exception
    {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", COMPONENT);
        builder.setFeature(ConfigFeature.COMMENTS_READING, false);
        builder.setFeature(ConfigFeature.COMMENTS_WRITING, false);
        try (ConfigFactory factory = builder.build())
            {
            FactorySettings settings = getSettingsFromFactory(factory);
            assertFalse(settings.getBoolean(ConfigFeature.COMMENTS_READING), "code wins over the component file");
            assertFalse(settings.getBoolean(ConfigFeature.COMMENTS_WRITING), "former global file not read");
            }
    }

    @Test
    public void codeOnlyFeaturesRefused() throws Exception
    {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", COMPONENT).build())
            {
            FactorySettings settings = getSettingsFromFactory(factory);
            assertFalse(settings.getBoolean(ConfigFeature.ALLOW_APPLICATION_POLICY_LOCATIONS));
            assertFalse(settings.getBoolean(ConfigFeature.ALLOW_MCONFIG_RUNTIME_SETTINGS));
            }
    }

    @Test
    public void testModeFromFileIsSubjectToTheGate() throws Exception
    {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", COMPONENT);
        builder.setFeature(ConfigFeature.PERMIT_TEST_MODE, false); // lockdown in code
        try (ConfigFactory factory = builder.build())
            {
            assertFalse(getSettingsFromFactory(factory).getBoolean(ConfigFeature.TEST_MODE),
                    "self-configuration runs before the test-mode gates");
            }
    }

    @Test
    public void testDisableSelfConfiguration() throws Exception
    {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", COMPONENT);
        builder.setFeature(ConfigFeature.ENABLE_SELF_CONFIGURATION, false);
        try (ConfigFactory factory = builder.build())
            {
            FactorySettings settings = getSettingsFromFactory(factory);
            assertFalse(settings.getBoolean(ConfigFeature.COMMENTS_READING), "component file not read");
            assertFalse(settings.getBoolean(ConfigFeature.COMMENTS_WRITING), "global file not read");
            assertFalse(settings.getBoolean(ConfigFeature.TEST_MODE));
            }
    }

    private FactorySettings getSettingsFromFactory(ConfigFactory factory) throws Exception
    {
        return ConfigFactoryDiagnostics.settingsOf(factory);
    }
}
//___EOF___
