package org.metabit.platform.support.config.schema.test;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.schema.ConfigSchemaException;
import org.metabit.platform.support.config.schema.impl.ext.JsonConfigSchemaParser;
import org.metabit.platform.support.config.spi.ConfigToolContexts;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * a schema using FLAGS values that are not enforced is refused as a whole, all such entries named at once
 * (M4, since 0.9.0; 0.8.15 only warned).
 */
public class ConfigSchemaUnenforcedFlagsTest
{
    private ConfigFactoryContext ctx;

    @BeforeEach
    void setUp()
        {
        ctx = ConfigToolContexts.standalone(null, mock(ConfigLoggingInterface.class));
        }

    private String refusalOf(String json)
        {
        ConfigSchemaException e = assertThrows(ConfigSchemaException.class, () -> JsonConfigSchemaParser.parseJSON(json, ctx));
        return e.getMessage();
        }

    @Test
    void secretFlagAloneRefusesTheSchema()
        {
        String message = refusalOf("[{\"KEY\": \"db/password\", \"TYPE\": \"STRING\", \"FLAGS\": [\"SECRET\"]}]");
        assertTrue(message.contains("db/password"), message);
        assertTrue(message.contains("\"SECRET\": true"), message);
        }

    @Test
    void secretFlagNextToSecretPropertyIsAccepted() throws ConfigCheckedException
        {
        assertFalse(JsonConfigSchemaParser.parseJSON("[{\"KEY\": \"db/password\", \"TYPE\": \"STRING\", \"SECRET\": true, \"FLAGS\": [\"SECRET\"]}]", ctx).isEmpty());
        }

    @Test
    void allUnenforcedFlagsOfAllEntriesAreNamedAtOnce()
        {
        String message = refusalOf("[{\"KEY\": \"user/email\", \"TYPE\": \"STRING\", \"FLAGS\": [\"SENSITIVE\", \"READ_ONLY\"]},"
                + " {\"KEY\": \"server/port\", \"TYPE\": \"NUMBER\"},"
                + " {\"KEY\": \"audit/log\", \"TYPE\": \"STRING\", \"FLAGS\": [\"WRITE_ONLY\"]}]");
        assertTrue(message.contains("user/email"), message);
        assertTrue(message.contains("SENSITIVE"), message);
        assertTrue(message.contains("READ_ONLY"), message);
        assertTrue(message.contains("audit/log"), message);
        assertTrue(message.contains("WRITE_ONLY"), message);
        assertFalse(message.contains("server/port"), message);
        // since 0.9.2 the reasons differ: READ_ONLY and WRITE_ONLY are dropped, SENSITIVE is planned
        assertTrue(message.contains("'user/email': FLAGS not supported: READ_ONLY"), message);
        assertTrue(message.contains("'user/email': FLAGS not enforced yet: SENSITIVE"), message);
        assertTrue(message.contains("'audit/log': FLAGS not supported: WRITE_ONLY"), message);
        }

    /** as properties, the dropped markers are refused as not supported, SENSITIVE as not enforced yet */
    @Test
    void droppedMarkersAsPropertiesAreNotSupported()
        {
        String message = refusalOf("[{\"KEY\": \"a\", \"TYPE\": \"STRING\", \"READ_ONLY\": true},"
                + " {\"KEY\": \"b\", \"TYPE\": \"STRING\", \"SENSITIVE\": true}]");
        assertTrue(message.contains("READ_ONLY is not a schema property (not supported)"), message);
        assertTrue(message.contains("SENSITIVE is not a schema property (not enforced yet)"), message);
        }

    @Test
    void mandatoryFlagIsAccepted() throws ConfigCheckedException
        {
        assertFalse(JsonConfigSchemaParser.parseJSON("[{\"KEY\": \"server/port\", \"TYPE\": \"NUMBER\", \"FLAGS\": [\"MANDATORY\"]}]", ctx).isEmpty());
        }

    @Test
    void namedFormIsCoveredToo()
        {
        String message = refusalOf("{\"NAME\": \"network\", \"ENTRIES\": [{\"KEY\": \"api/key\", \"TYPE\": \"STRING\", \"FLAGS\": [\"SECRET\"]}]}");
        assertTrue(message.contains("api/key"), message);
        }

    @Test
    void mistypedKeyRefusesTheSchema()
        {
        String message = refusalOf("[{\"KEY\": \"db/password\", \"TYPE\": \"STRING\", \"SECERT\": true},"
                + " {\"KEY\": \"server/port\", \"TYPE\": \"NUMBER\", \"DEFUALT\": 8080}]");
        assertTrue(message.contains("SECERT") && message.contains("did you mean SECRET"), message);
        assertTrue(message.contains("DEFUALT") && message.contains("did you mean DEFAULT"), message);
        }

    @Test
    void keyContainingSecretRefusesTheSchema()
        {
        String message = refusalOf("[{\"KEY\": \"db/password\", \"TYPE\": \"STRING\", \"IS_SECRET\": true},"
                + " {\"KEY\": \"api/token\", \"TYPE\": \"STRING\", \"secret_key\": true}]");
        assertTrue(message.contains("IS_SECRET") && message.contains("secret_key"), message);
        assertTrue(message.contains("did you mean SECRET"), message);
        }

    @Test
    void sensitiveAsPropertyRefusesTheSchema()
        {
        String message = refusalOf("[{\"KEY\": \"user/email\", \"TYPE\": \"STRING\", \"SENSITIVE\": true}]");
        assertTrue(message.contains("user/email") && message.contains("SENSITIVE"), message);
        }

    @Test
    void otherUnknownKeyIsWarnedAndIgnored() throws ConfigCheckedException
        {
        ConfigLoggingInterface logger = mock(ConfigLoggingInterface.class);
        ConfigFactoryContext context = ConfigToolContexts.standalone(null, logger);
        assertFalse(JsonConfigSchemaParser.parseJSON("[{\"KEY\": \"server/port\", \"TYPE\": \"NUMBER\", \"UNIT_OF_MEASURE\": \"port\"}]", context).isEmpty());
        verify(logger).warn(argThat((String s) -> s.contains("UNIT_OF_MEASURE") && s.contains("server/port")));
        }

    @Test
    void annotationsPassSilently() throws ConfigCheckedException
        {
        ConfigLoggingInterface logger = mock(ConfigLoggingInterface.class);
        ConfigFactoryContext context = ConfigToolContexts.standalone(null, logger);
        assertFalse(JsonConfigSchemaParser.parseJSON("[{\"KEY\": \"server/port\", \"TYPE\": \"NUMBER\", \"x-owner\": \"ops\", \"$comment\": \"keep\"}]", context).isEmpty());
        verify(logger, never()).warn(anyString());
        }

    /** an entry without KEY applies to nothing; it refuses the schema (MLIB-198, since 0.9.1; was a WARNING). */
    @Test
    void entryWithoutKeyRefusesTheSchema()
        {
        String message = refusalOf("[{\"TYPE\": \"STRING\", \"DESCRIPTION\": \"forgot the key\"}, {\"KEY\": \"name\", \"TYPE\": \"STRING\"}]");
        assertTrue(message.contains("no KEY"), message);
        assertTrue(message.contains("DESCRIPTION, TYPE"), "names the entry's properties, to find it: "+message);
        assertTrue(message.contains("each with its own KEY"), message);
        }

    /** the shape [{"name":..., "entries":[...]}] parses to one entry without KEY: refused, not silently no schema. */
    @Test
    void arrayOfNamedObjectsIsRefused()
        {
        String message = refusalOf("[{\"name\":\"app\",\"entries\":[{\"key\":\"name\",\"type\":\"string\"}]}]");
        assertTrue(message.contains("no KEY") && message.contains("entries, name"), message);
        }

    @Test
    void missingKeyAndUnenforcedFlagsAreNamedTogether()
        {
        String message = refusalOf("[{\"TYPE\": \"STRING\"}, {\"KEY\": \"user/email\", \"TYPE\": \"STRING\", \"FLAGS\": [\"SENSITIVE\"]}]");
        assertTrue(message.contains("no KEY") && message.contains("user/email") && message.contains("SENSITIVE"), message);
        }

    @Test
    void refusedWithoutALoggerToo()
        {
        assertThrows(ConfigSchemaException.class, () -> JsonConfigSchemaParser.parseJSON(
                "[{\"KEY\": \"user/email\", \"TYPE\": \"STRING\", \"FLAGS\": [\"SENSITIVE\"]}]", null));
        }
}
//___EOF___
