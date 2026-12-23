package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;

import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.*;

/**
 * since 0.9.1 (MLIB-197): a JSON file bundled with the application (JAR storage, PRODUCT scope) is no write target.
 * The JSON format reports its object content writeable; the JAR location is not, and core goes by the location.
 * Before, a {@code put} to PRODUCT changed the value in memory only, with nowhere to save it.
 * Realistic input: {@code .config/myCompany/myApp/myHierarchicalConfig.json} from the test class path.
 */
class BundledJsonNotWriteableTest
{
    private static final String KEY = "filter/filtermethod";

    @Test
    void bundledJsonIsNoWriteTarget() throws ConfigCheckedException
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("myCompany", "myApp").setTestMode(true).build())
            {
            Configuration cfg = factory.getConfig("myHierarchicalConfig");
            ConfigEntry entry = cfg.getConfigEntryFromFullKey(KEY, EnumSet.of(ConfigScope.PRODUCT));
            assertNotNull(entry, "precondition: the bundled JSON is read");
            assertEquals("convert", entry.getValueAsString());
            assertFalse(entry.getLocation().isWriteable(), "precondition: the bundled location is not writeable");

            assertNull(cfg.findWriteTarget(KEY, ConfigScope.PRODUCT), "no write target in the bundled file");
            assertThrows(ConfigException.class, ()->cfg.put(KEY, "changed", ConfigScope.PRODUCT));
            assertEquals("convert", cfg.getConfigEntryFromFullKey(KEY, EnumSet.of(ConfigScope.PRODUCT)).getValueAsString(),
                    "the value is unchanged");
            }
        }
}
//___EOF___
