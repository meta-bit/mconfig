package org.metabit.platform.support.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * setting level of module-defined features: who may set them.
 */
class ConfigFeatureBaseTest
{
    @Test
    void defaultSettingLevelIsAny()
        {
        assertEquals(ConfigFeature.SettingLevel.COMPONENT, new ConfigFeatureBase("TEST_FEATURE_A", ConfigFeature.ValueType.BOOLEAN, false).getSettingLevel());
        assertEquals(ConfigFeature.SettingLevel.COMPONENT, new ConfigFeatureBase("TEST_FEATURE_B", ConfigFeature.ValueType.STRING).getSettingLevel());
        // compiles only while no overload makes this call ambiguous (source compatibility of existing callers)
        assertEquals(ConfigFeature.SettingLevel.COMPONENT, new ConfigFeatureBase("TEST_FEATURE_F", ConfigFeature.ValueType.NUMBER, Integer.class, null).getSettingLevel());
        }

    @Test
    void explicitSettingLevelIsReturned()
        {
        ConfigFeatureBase feature = new ConfigFeatureBase("TEST_FEATURE_C", ConfigFeature.ValueType.BOOLEAN, null, false, ConfigFeature.SettingLevel.CODE_ONLY);
        assertEquals(ConfigFeature.SettingLevel.CODE_ONLY, feature.getSettingLevel());
        assertEquals(Boolean.FALSE, feature.getDefaultValue());
        assertEquals(ConfigFeature.ValueType.BOOLEAN, feature.getValueType());

        ConfigFeatureBase component = new ConfigFeatureBase("TEST_FEATURE_D", ConfigFeature.ValueType.STRING, null, "x", ConfigFeature.SettingLevel.COMPONENT);
        assertEquals(ConfigFeature.SettingLevel.COMPONENT, component.getSettingLevel());
        }

    @Test
    void nullSettingLevelRejected()
        {
        assertThrows(NullPointerException.class, ()->new ConfigFeatureBase("TEST_FEATURE_E", ConfigFeature.ValueType.BOOLEAN, null, false, null));
        }
}
//___EOF___
