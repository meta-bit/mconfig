package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigFeatureBase;
import org.metabit.platform.support.config.ConfigFeatureInterface;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * defaults of list settings. The first settings of a JVM could be made before {@code ConfigFeature} had registered the
 * core features: the registry was empty, no defaults were copied, and {@code getStrings()} (unlike the other getters)
 * did not fall back to the feature's default. Every list setting came back empty: format and storage priorities; new
 * files were then written as INI. Found by {@code WritePriorityIntegrationTest} when it ran first in its JVM.
 */
class ConfigFactorySettingsDefaultsTest
{
    @Test
    void getStringsFallsBackToTheDefaultOfAFeatureNotKnownWhenTheSettingsWereMade()
        {
        ConfigFactorySettings settings = new ConfigFactorySettings();
        ConfigFeatureInterface later = new ConfigFeatureBase("CFSDTEST_LIST", ConfigFeature.ValueType.STRINGLIST, List.of("a", "b"));
        assertEquals(List.of("a", "b"), settings.getStrings(later));
        }

    @Test
    void coreListDefaultsArePresent()
        {
        ConfigFactorySettings settings = new ConfigFactorySettings();
        assertEquals(ConfigFeature.FILE_FORMAT_WRITING_PRIORITIES.getDefaultValue(), settings.getStrings(ConfigFeature.FILE_FORMAT_WRITING_PRIORITIES));
        }
}
//___EOF___
