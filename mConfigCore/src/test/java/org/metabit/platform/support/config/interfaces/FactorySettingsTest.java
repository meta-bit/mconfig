package org.metabit.platform.support.config.interfaces;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigFeatureBase;
import org.metabit.platform.support.config.ConfigFeatureInterface;
import org.metabit.platform.support.config.impl.ConfigFactorySettings;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link FactorySettings#of(Map)}: settings outside a factory, for code using a format on its own (the Mapper's
 * export, MLIB-170 Q6); and {@code getInteger()} reading a NUMBER declared as a Long.
 */
class FactorySettingsTest
{
    @Test
    void givenValuesAreReadBackAndOthersKeepTheirDefaults()
        {
        Map<ConfigFeatureInterface, Object> values = new HashMap<>();
        values.put(ConfigFeature.COMMENTS_WRITING, true);
        FactorySettings s = FactorySettings.of(values);

        assertTrue(s.getBoolean(ConfigFeature.COMMENTS_WRITING));
        assertEquals(new ConfigFactorySettings().getStrings(ConfigFeature.STORAGE_TYPE_PRIORITIES), s.getStrings(ConfigFeature.STORAGE_TYPE_PRIORITIES));
        }

    @Test
    void aValueOfTheWrongTypeIsRefused()
        {
        Map<ConfigFeatureInterface, Object> values = new HashMap<>();
        values.put(ConfigFeature.COMMENTS_WRITING, "yes");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, ()->FactorySettings.of(values));
        assertTrue(e.getMessage().contains("COMMENTS_WRITING"), e.getMessage());
        }

    @Test
    void theResultCantBeChangedThroughACast()
        {
        FactorySettings s = FactorySettings.of(new HashMap<>());
        assertFalse(s instanceof ConfigFactorySettings, "must not hand out the mutable settings");
        }

    @Test
    void explicitSettingsAreToldApartFromDefaultsAlsoThroughTheReadOnlyView()
        {
        // modules let an explicit setting win over their bootstrap configuration; this must not depend on the
        // concrete settings class (it once took an instanceof cast, which a read-only view silently failed)
        Map<ConfigFeatureInterface, Object> values = new HashMap<>();
        values.put(ConfigFeature.COMMENTS_WRITING, true);
        FactorySettings s = FactorySettings.of(values);
        assertTrue(s.isExplicitlySet(ConfigFeature.COMMENTS_WRITING));
        assertFalse(s.isExplicitlySet(ConfigFeature.STORAGE_TYPE_PRIORITIES), "holds its default only");
        assertTrue(s.isSet(ConfigFeature.STORAGE_TYPE_PRIORITIES));
        assertFalse(s.isExplicitlySet(null));

        ConfigFactorySettings mutable = new ConfigFactorySettings();
        ConfigFactorySettings.initDefaults(mutable);
        assertFalse(((FactorySettings) mutable).isExplicitlySet(ConfigFeature.COMMENTS_WRITING));
        mutable.setBoolean(ConfigFeature.COMMENTS_WRITING, false);
        assertTrue(((FactorySettings) mutable).isExplicitlySet(ConfigFeature.COMMENTS_WRITING), "set to its default value is still explicit");
        }

    @Test
    void getIntegerReadsANumberDeclaredAsLong()
        {
        // a size in bytes, declared like KUBERNETES_MAX_VALUE_SIZE; getInteger() cast to Integer and failed
        ConfigFeatureInterface size = new ConfigFeatureBase("FSTEST_MAX_SIZE", ConfigFeature.ValueType.NUMBER, 1024L*1024L);
        assertEquals(1024*1024, new ConfigFactorySettings().getInteger(size));
        }
}
//___EOF___
