package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * the public {@link ConfigFactory} does not offer core's internal methods (MLIB-133 step 4).
 */
class ConfigFactoryApiSurfaceTest
{
    private static final List<String> INTERNAL_METHODS = Arrays.asList(
            "initialize", "evaluateRequirements", "notifyConfigurationClosed", "prependSearchEntry", "appendSearchEntry");

    @Test
    void publicFactoryHasNoInternalMethods()
        {
        for (Method m : ConfigFactory.class.getMethods())
            {
            assertFalse(INTERNAL_METHODS.contains(m.getName()), "public ConfigFactory exposes internal method "+m.getName());
            }
        assertFalse(ConfigFactoryInternal.class.isAssignableFrom(ConfigFactory.class), "ConfigFactory must not extend ConfigFactoryInternal");
        }

    @Test
    void builderStillFindsTheFactoryImplementation()
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "API_SURFACE_TEST").setTestMode(true).build())
            {
            assertInstanceOf(ConfigFactoryInternal.class, factory);
            }
        }
}
//___EOF___
