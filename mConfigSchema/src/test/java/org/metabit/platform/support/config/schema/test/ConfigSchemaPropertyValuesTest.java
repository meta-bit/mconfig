package org.metabit.platform.support.config.schema.test;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.schema.ConfigSchemaEntry;
import org.metabit.platform.support.config.schema.ConfigSchemaException;
import org.metabit.platform.support.config.schema.impl.ext.JsonConfigSchemaParser;
import org.metabit.platform.support.config.spi.ConfigToolContexts;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * a schema property with a value of the wrong kind refuses the schema with a reason naming entry and property
 * (since 0.9.1). Before, some such values were taken as false ("SECRET": "yes"), some ignored ("MANDATORY": true),
 * and some ended in a ClassCastException or NumberFormatException.
 */
public class ConfigSchemaPropertyValuesTest
{
    private ConfigFactoryContext ctx;

    @BeforeEach
    void setUp()
        {
        ctx = ConfigToolContexts.standalone(null, mock(ConfigLoggingInterface.class));
        }

    private ConfigSchemaException refusal(String entryProperties)
        {
        String json = "[{\"KEY\": \"some/key\", " + entryProperties + "}]";
        ConfigSchemaException e = assertThrows(ConfigSchemaException.class, () -> JsonConfigSchemaParser.parseJSON(json, ctx), json);
        assertEquals(1, e.getProblems().size(), e.getMessage());
        return e;
        }

    private void assertRefused(String entryProperties, String... expectedParts)
        {
        String message = refusal(entryProperties).getMessage();
        assertTrue(message.contains("some/key"), message);
        for (String part : expectedParts)
            { assertTrue(message.contains(part), "expected \"" + part + "\" in: " + message); }
        assertFalse(message.contains("java.lang"), message);
        }

    private ConfigSchemaEntry accepted(String entryProperties) throws ConfigCheckedException
        {
        Map<String, ConfigSchema> schemas = JsonConfigSchemaParser.parseJSON("[{\"KEY\": \"some/key\", " + entryProperties + "}]", ctx);
        return (ConfigSchemaEntry) schemas.get("").getSpecification("some/key");
        }

    // --- booleans: a JSON boolean only

    @ParameterizedTest
    @ValueSource(strings = {"\"yes\"", "\"true\"", "1", "\"on\""})
    void secretMustBeAJsonBoolean(String value)
        {
        String message = refusal("\"TYPE\": \"STRING\", \"SECRET\": " + value).getMessage();
        assertTrue(message.contains("SECRET must be true or false"), message);
        assertFalse(message.contains(value), "the value is not quoted: " + message);
        }

    @Test
    void hiddenMustBeAJsonBoolean()
        {
        assertRefused("\"HIDDEN\": \"true\"", "HIDDEN must be true or false");
        }

    @Test
    void jsonBooleansAreAccepted() throws ConfigCheckedException
        {
        ConfigSchemaEntry entry = accepted("\"SECRET\": true, \"HIDDEN\": false");
        assertTrue(entry.isSecret());
        assertFalse(entry.isHidden());
        }

    // --- the MANDATORY block

    @ParameterizedTest
    @ValueSource(strings = {"SCHEME", "REQUIRE_PATH"})
    void mandatoryKeysNothingChecksAreUnknown(String blockKey)
        {
        ConfigException e = assertThrows(ConfigException.class, () -> JsonConfigSchemaParser.parseJSON(
                "[{\"KEY\": \"some/key\", \"TYPE\": \"URI\", \"MANDATORY\": {\"" + blockKey + "\": \"https\"}}]", ctx));
        assertEquals(ConfigException.ConfigExceptionReason.UNKNOWN_MANDATORY_FEATURE, e.getReason());
        }

    @Test
    void mandatoryPathFlagMustBeAJsonBoolean()
        {
        assertRefused("\"TYPE\": \"FILEPATH\", \"MANDATORY\": {\"EXISTS\": \"true\"}", "MANDATORY EXISTS must be true or false");
        }

    @Test
    void mandatoryAfterMustBeAString()
        {
        assertRefused("\"TYPE\": \"DATE\", \"MANDATORY\": {\"AFTER\": 2020}", "MANDATORY AFTER must be a string");
        }

    @Test
    void mandatoryAsBooleanPointsToFlags()
        {
        assertRefused("\"MANDATORY\": true", "MANDATORY must be an object", "\"FLAGS\": [\"MANDATORY\"]");
        }

    @Test
    void mandatoryBlockWithCheckedKeysIsAccepted() throws ConfigCheckedException
        {
        assertNotNull(accepted("\"TYPE\": \"DATETIME\", \"MANDATORY\": {\"AFTER\": \"2020-01-01T00:00:00Z\", \"REQUIRE_OFFSET\": true}"));
        assertNotNull(accepted("\"TYPE\": \"FILEPATH\", \"MANDATORY\": {\"EXISTS\": false, \"IS_DIRECTORY\": true}"));
        assertNotNull(accepted("\"TYPE\": \"TIME\", \"MANDATORY\": {\"BEFORE\": \"18:00\"}"));
        assertNotNull(accepted("\"TYPE\": \"DATE\", \"MANDATORY\": {\"AFTER\": \"now\"}"));
        }

    // --- MANDATORY checks on a type they do not apply to (were ignored)

    @Test
    void pathCheckOnStringIsRefused()
        {
        assertRefused("\"TYPE\": \"STRING\", \"MANDATORY\": {\"EXISTS\": true}", "MANDATORY EXISTS applies to FILEPATH entries only, not STRING");
        }

    @Test
    void pathCheckWithoutTypeSaysWhy()
        {
        assertRefused("\"MANDATORY\": {\"IS_FILE\": true}", "applies to FILEPATH entries only", "no TYPE means STRING");
        }

    @Test
    void temporalCheckOnNumberIsRefused()
        {
        assertRefused("\"TYPE\": \"NUMBER\", \"MANDATORY\": {\"AFTER\": \"now\"}", "MANDATORY AFTER applies to DATE, TIME, DATETIME entries only");
        }

    @ParameterizedTest
    @ValueSource(strings = {"DATE", "TIME"})
    void requireOffsetOnlyOnDatetime(String type)
        {
        assertRefused("\"TYPE\": \"" + type + "\", \"MANDATORY\": {\"REQUIRE_OFFSET\": true}", "applies to DATETIME entries only, not " + type);
        }

    // --- SCOPES: parsed, never applied

    @Test
    void scopesAreRefusedAsNotEnforced()
        {
        assertRefused("\"SCOPES\": [\"POLICY\"]", "SCOPES is not enforced yet", "leave it out");
        }

    // --- DEFAULT: a value or a list of values

    @ParameterizedTest
    @ValueSource(strings = {"{\"x\": 1}", "[\"a\", {\"x\": 1}]", "[[\"a\"], \"b\"]"})
    void defaultMustNotBeAnObjectOrNested(String value)
        {
        assertRefused("\"TYPE\": \"MULTIPLE_STRINGS\", \"DEFAULT\": " + value, "DEFAULT must be a single value or a list of single values");
        }

    @Test
    void defaultListOfValuesIsAccepted() throws ConfigCheckedException
        {
        assertEquals("a,b", accepted("\"TYPE\": \"MULTIPLE_STRINGS\", \"DEFAULT\": [\"a\", \"b\"]").getDefault());
        }

    // --- enum values

    @Test
    void unknownTypeNamesTheTypes()
        {
        assertRefused("\"TYPE\": \"TEXT\"", "TYPE must be one of", "STRING", "DURATION", "not \"TEXT\"");
        }

    @Test
    void typeAsNumberIsRefused()
        {
        assertRefused("\"TYPE\": 5", "TYPE must be one of", "not a number");
        }

    @Test
    void typeIsCaseInsensitive() throws ConfigCheckedException
        {
        assertNotNull(accepted("\"TYPE\": \"number\""));
        }

    @Test
    void unknownFlagNamesTheUsableFlags()
        {
        assertRefused("\"FLAGS\": [\"REQUIRED\"]", "FLAGS must be one of MANDATORY, SECRET", "not \"REQUIRED\"");
        }

    @Test
    void flagsMustBeAList()
        {
        assertRefused("\"FLAGS\": \"MANDATORY\"", "FLAGS must be a list");
        }

    @Test
    void unknownWriteScopeNamesTheScopes()
        {
        assertRefused("\"WRITE_SCOPE\": \"LOCAL\"", "WRITE_SCOPE must be one of", "POLICY", "not \"LOCAL\"");
        }

    @Test
    void unknownScopeInScopesNamesTheScopesBeforeRefusingScopes()
        {
        assertRefused("\"SCOPES\": [\"USER\", \"LOCAL\"]", "SCOPES must be one of", "not \"LOCAL\"");
        }

    @Test
    void unknownOnInvalidIsASchemaRefusal()
        {
        assertRefused("\"ON_INVALID\": \"MAYBE\"", "ON_INVALID must be FALLBACK or FAIL");
        }

    // --- strings and numbers

    @Test
    void patternMustBeAString()
        {
        assertRefused("\"TYPE\": \"NUMBER\", \"PATTERN\": 5", "PATTERN must be a string");
        }

    @Test
    void keyMustBeAString()
        {
        ConfigSchemaException e = assertThrows(ConfigSchemaException.class,
                () -> JsonConfigSchemaParser.parseJSON("[{\"KEY\": 5, \"TYPE\": \"STRING\"}]", ctx));
        assertTrue(e.getMessage().contains("KEY must be a string"), e.getMessage());
        }

    @ParameterizedTest
    @ValueSource(strings = {"\"1\"", "1.5", "true", "2147483648", "99999999999999999999", "1e400"})
    void arityBoundsMustBeIntegers(String value)
        {
        assertRefused("\"MINARITY\": " + value, "MINARITY must be an integer");
        assertRefused("\"MAXARITY\": " + value, "MAXARITY must be an integer");
        }

    /** JSON (and the meta-schema) see 2.0 and 2e0 as the integer 2 (since 0.9.1). */
    @ParameterizedTest
    @ValueSource(strings = {"2.0", "2e0", "0.2e1"})
    void integralDecimalsCountAsIntegers(String two) throws ConfigCheckedException
        {
        ConfigSchemaEntry bounds = accepted("\"TYPE\": \"MULTIPLE_STRINGS\", \"MINARITY\": " + two + ", \"MAXARITY\": " + two);
        assertEquals(2, bounds.getMinArity());
        assertEquals(2, bounds.getMaxArity());
        ConfigSchemaEntry exact = accepted("\"TYPE\": \"MULTIPLE_STRINGS\", \"ARITY\": " + two);
        assertEquals(2, exact.getMinArity());
        assertEquals(2, exact.getMaxArity());
        }

    @ParameterizedTest
    @ValueSource(strings = {"\"[\"", "\"(\"", "\"(0,1]\"", "\"a{,3}\""})
    void patternThatDoesNotCompileIsRefusedWithAReason(String pattern)
        {
        assertRefused("\"TYPE\": \"STRING\", \"PATTERN\": " + pattern, "PATTERN is not a valid regular expression");
        }

    @Test
    void numberPatternMayBeAnIntervalThatIsNoRegularExpression() throws ConfigCheckedException
        {
        assertNotNull(accepted("\"TYPE\": \"NUMBER\", \"PATTERN\": \"(0,1]\""));
        assertRefused("\"TYPE\": \"NUMBER\", \"PATTERN\": \"(a,b]\"", "PATTERN is not a valid regular expression");
        }

    @ParameterizedTest
    @ValueSource(strings = {"\"1..x\"", "\"5..\"", "\"..5\"", "\"1..2..3\"", "\"-1\"", "\"\"", "true", "-2"})
    void malformedArityIsRefused(String value)
        {
        assertRefused("\"TYPE\": \"MULTIPLE_STRINGS\", \"ARITY\": " + value, "ARITY must be a number or a range");
        }

    @Test
    void arityFormsAreAccepted() throws ConfigCheckedException
        {
        ConfigSchemaEntry open = accepted("\"TYPE\": \"MULTIPLE_STRINGS\", \"ARITY\": \"1..n\"");
        assertEquals(1, open.getMinArity());
        assertEquals(-1, open.getMaxArity());
        ConfigSchemaEntry star = accepted("\"TYPE\": \"MULTIPLE_STRINGS\", \"ARITY\": \" 0..* \"");
        assertEquals(0, star.getMinArity());
        assertEquals(-1, star.getMaxArity());
        ConfigSchemaEntry range = accepted("\"TYPE\": \"MULTIPLE_STRINGS\", \"ARITY\": \"2..5\"");
        assertEquals(2, range.getMinArity());
        assertEquals(5, range.getMaxArity());
        ConfigSchemaEntry exact = accepted("\"TYPE\": \"MULTIPLE_STRINGS\", \"ARITY\": 3");
        assertEquals(3, exact.getMinArity());
        assertEquals(3, exact.getMaxArity());
        }

    @ParameterizedTest
    @ValueSource(strings = {"1", "true", "[]", "{}"})
    void schemaNameMustBeAString(String value)
        {
        ConfigSchemaException e = assertThrows(ConfigSchemaException.class, () -> JsonConfigSchemaParser.parseJSON(
                "{\"NAME\": " + value + ", \"ENTRIES\": [{\"KEY\": \"a\"}]}", ctx));
        assertTrue(e.getMessage().contains("NAME must be a string"), e.getMessage());
        }

    @Test
    void namedFormIsCoveredToo()
        {
        ConfigSchemaException e = assertThrows(ConfigSchemaException.class, () -> JsonConfigSchemaParser.parseJSON(
                "{\"NAME\": \"network\", \"ENTRIES\": [{\"KEY\": \"api/key\", \"SECRET\": \"yes\"}]}", ctx));
        assertTrue(e.getMessage().contains("api/key"), e.getMessage());
        assertTrue(e.getMessage().contains("SECRET must be true or false"), e.getMessage());
        }
}
//___EOF___
