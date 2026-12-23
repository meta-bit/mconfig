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
 * the schema file format edition (MLIB-135, since 0.9.0): an integer next to NAME and VERSION, absent = 1.
 * A reader refuses an edition higher than the one it knows, and anything that is not a positive integer.
 */
public class ConfigSchemaEditionTest
{
    private ConfigFactoryContext ctx;

    @BeforeEach
    void setUp()
        {
        ctx = ConfigToolContexts.standalone(null, mock(ConfigLoggingInterface.class));
        }

    private static String named(String editionMember)
        {
        return "{\"NAME\": \"network\", \"VERSION\": \"1.2.0\", " + editionMember
                + "\"ENTRIES\": [{\"KEY\": \"server/port\", \"TYPE\": \"NUMBER\"}]}";
        }

    private String refusalOf(String json)
        {
        ConfigSchemaException e = assertThrows(ConfigSchemaException.class, () -> JsonConfigSchemaParser.parseJSON(json, ctx));
        return e.getMessage();
        }

    @Test
    void absentEditionIsEditionOne() throws ConfigCheckedException
        {
        assertTrue(JsonConfigSchemaParser.parseJSON(named(""), ctx).containsKey("network"));
        }

    @Test
    void editionOneIsAccepted() throws ConfigCheckedException
        {
        assertTrue(JsonConfigSchemaParser.parseJSON(named("\"EDITION\": 1, "), ctx).containsKey("network"));
        }

    @Test
    void editionKeyIsCaseInsensitiveLikeTheOtherKeys()
        {
        assertTrue(refusalOf(named("\"edition\": 2, ")).contains("EDITION 2"));
        }

    @Test
    void higherEditionRefusesTheSchema()
        {
        String message = refusalOf(named("\"EDITION\": 2, "));
        assertTrue(message.contains("network"), message);
        assertTrue(message.contains("EDITION 2"), message);
        assertTrue(message.contains("up to EDITION 1"), message);
        }

    @Test
    void hugeEditionRefusesTheSchema()
        {
        assertTrue(refusalOf(named("\"EDITION\": 99999999999999999999999, ")).contains("up to EDITION 1"));
        }

    @Test
    void editionAfterTheEntriesCountsToo()
        {
        String json = "{\"NAME\": \"network\", \"ENTRIES\": [{\"KEY\": \"server/port\", \"TYPE\": \"NUMBER\"}], \"EDITION\": 3}";
        assertTrue(refusalOf(json).contains("EDITION 3"));
        }

    @Test
    void editionRefusalComesBeforeEntryProblems()
        {
        // a newer edition may define keys this reader does not know; the edition is the reason, not the keys
        String json = "{\"NAME\": \"network\", \"EDITION\": 2, \"ENTRIES\": [{\"KEY\": \"a\", \"TYPE\": \"STRING\", \"SECERT\": true}]}";
        String message = refusalOf(json);
        assertTrue(message.contains("EDITION 2"), message);
        assertFalse(message.contains("SECERT"), message);
        }

    @Test
    void nonIntegerEditionsAreRefused()
        {
        for (String bad : new String[]{"\"1\"", "1.5", "0", "-1", "true"})
            {
            String message = refusalOf(named("\"EDITION\": " + bad + ", "));
            assertTrue(message.contains("positive integer"), bad + " -> " + message);
            }
        }

    /** JSON (and the meta-schema) see 1.0 as the integer 1 (since 0.9.1). */
    @Test
    void integralDecimalEditionCountsAsInteger() throws ConfigCheckedException
        {
        assertTrue(JsonConfigSchemaParser.parseJSON(named("\"EDITION\": 1.0, "), ctx).containsKey("network"));
        assertTrue(refusalOf(named("\"EDITION\": 2.0, ")).contains("up to EDITION 1"));
        }
}
//___EOF___
