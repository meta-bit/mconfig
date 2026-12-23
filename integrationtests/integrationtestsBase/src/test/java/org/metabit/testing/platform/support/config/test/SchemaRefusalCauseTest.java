package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * a schema refused with a runtime exception keeps that exception as cause (MLIB-198). Before 0.9.1, only checked
 * refusals were kept; the others ended as "No ConfigSchemaFactory found that can parse the provided JSON", which
 * hid the real reason, e.g. a parser defect.
 * <p>
 * Realistic input: a schema entry with a feature mConfig does not know in its MANDATORY block; the parser refuses it
 * with a ConfigException (UNKNOWN_MANDATORY_FEATURE).
 */
class SchemaRefusalCauseTest
{
    @Test
    void runtimeRefusalIsTheCause() throws Exception
        {
        String schema = "[{\"KEY\":\"k\",\"TYPE\":\"STRING\",\"MANDATORY\":{\"NEW_STRICT_FEATURE\":\"value\"}}]";
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "REFUSAL-TEST");
        builder.setTestMode(true);
        try (ConfigFactory factory = builder.build())
            {
            ConfigCheckedException thrown = assertThrows(ConfigCheckedException.class, ()->factory.addConfigSchema("refused", schema));
            ConfigException cause = findCause(thrown, ConfigException.class);
            assertNotNull(cause, "the parser's refusal is in the cause chain: "+thrown);
            assertEquals(ConfigException.ConfigExceptionReason.UNKNOWN_MANDATORY_FEATURE, cause.getReason());
            }
        }

    private static <T extends Throwable> T findCause(Throwable t, Class<T> type)
        {
        for (Throwable c = t; c != null; c = c.getCause())
            {
            if (type.isInstance(c))
                { return type.cast(c); }
            }
        return null;
        }
}
//___EOF___
