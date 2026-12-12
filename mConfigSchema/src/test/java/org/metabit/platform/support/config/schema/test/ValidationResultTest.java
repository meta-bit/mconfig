package org.metabit.platform.support.config.schema.test;

import org.metabit.platform.support.config.interfaces.DefaultsSink;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigEntry;
import org.metabit.platform.support.config.ConfigEntryType;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigToolContexts;
import org.metabit.platform.support.config.spi.GenericConfigEntryLeaf;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.schema.ConfigSchemaEntry;
import org.metabit.platform.support.config.schema.InvalidValueHandling;
import org.metabit.platform.support.config.schema.ValidationResult;
import org.metabit.platform.support.config.schema.ValidationResult.Reason;
import org.metabit.platform.support.config.schema.impl.ext.ConfigSchemaImpl;
import org.metabit.platform.support.config.schema.impl.ext.JsonConfigSchemaParser;

import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-172 D2: validation tells why a value fails, without the value; ON_INVALID in the schema format.
 */
class ValidationResultTest
{
    private static ConfigEntry text(String key, String value)
        { return new GenericConfigEntryLeaf(key, value, ConfigEntryType.STRING, null); }

    private static ConfigSchemaEntry entry(String key, ConfigEntryType type, String pattern)
        {
        ConfigSchemaEntry e = new ConfigSchemaEntry(key, type);
        e.setValidationPattern(pattern);
        return e;
        }

    private static void assertRejected(ValidationResult result, Reason reason, String rule)
        {
        assertFalse(result.isValid(), result.toString());
        assertEquals(reason, result.getReason());
        assertEquals(rule, result.getRule());
        }

    @Test
    void validValueGivesValid()
        {
        ValidationResult result = entry("n", ConfigEntryType.NUMBER, "[22, 256]").validate(text("n", "100"));
        assertTrue(result.isValid());
        assertSame(ValidationResult.VALID, result);
        assertNull(result.getReason());
        }

    @Test
    void reasonPerKindOfFailure()
        {
        assertRejected(entry("n", ConfigEntryType.NUMBER, "[22, 256]").validate(text("n", "8")), Reason.RANGE, "[22, 256]");
        assertRejected(entry("n", ConfigEntryType.NUMBER, null).validate(text("n", "eight")), Reason.TYPE, "NUMBER");
        assertRejected(entry("b", ConfigEntryType.BOOLEAN, null).validate(text("b", "maybe")), Reason.TYPE, "BOOLEAN");
        assertRejected(entry("e", ConfigEntryType.ENUM, "embedded|mariadb|postgres").validate(text("e", "bogus")), Reason.ENUM, "embedded|mariadb|postgres");
        assertRejected(entry("s", ConfigEntryType.STRING, "[a-z]+").validate(text("s", "ABC")), Reason.PATTERN, "[a-z]+");
        assertRejected(entry("m", ConfigEntryType.STRING, "email").validate(text("m", "not-an-address")), Reason.FORMAT, "email");
        assertRejected(entry("p", ConfigEntryType.NUMBER, "port").validate(text("p", "70000")), Reason.FORMAT, "port");
        assertRejected(entry("x", ConfigEntryType.STRING, null).validate(null), Reason.NO_ENTRY, null);

        ConfigSchemaEntry list = new ConfigSchemaEntry("l", ConfigEntryType.MULTIPLE_STRINGS).setMinArity(2).setMaxArity(3);
        ConfigEntry one = new GenericConfigEntryLeaf("l", Arrays.asList("a"), ConfigEntryType.MULTIPLE_STRINGS, null);
        assertRejected(list.validate(one), Reason.ARITY, "2..3");
        }

    @Test
    void booleanVariantAgreesWithResult()
        {
        ConfigSchemaEntry e = entry("n", ConfigEntryType.NUMBER, "[22, 256]");
        assertFalse(e.validateEntry(text("n", "8")));
        assertTrue(e.validateEntry(text("n", "22")));
        }

    @Test
    void resultNeverContainsTheValue()
        {
        ValidationResult result = entry("s", ConfigEntryType.STRING, "[a-z]+").validate(text("s", "TOPSECRET"));
        assertFalse(result.toString().contains("TOPSECRET"));
        assertFalse(String.valueOf(result.getRule()).contains("TOPSECRET"));
        }

    @Test
    void strictSchemaRejectsUndefinedKeys() throws ConfigCheckedException
        {
        FactorySettings settings = FactorySettings.of(Map.of(ConfigFeature.SCHEMA_STRICT_MODE, true));
        ConfigSchemaImpl schema = new ConfigSchemaImpl();
        schema.addSchemaEntry(entry("known", ConfigEntryType.STRING, null));
        schema.init(ConfigToolContexts.standalone(settings, null));
        assertRejected(schema.validateConfigEntry("unknown", text("unknown", "v")), Reason.UNDEFINED_KEY, null);
        assertFalse(schema.checkConfigEntryValidity("unknown", text("unknown", "v")));
        assertTrue(schema.validateConfigEntry("known", text("known", "v")).isValid());
        }

    @Test
    void defaultMethodsWrapBooleanOnlyImplementations()
        {
        // a ConfigSchema written before 0.9.0 implements only the boolean method
        ConfigSchema legacy = new ConfigSchema()
            {
            @Override public boolean checkConfigEntryValidity(String fullKey, ConfigEntry entry) { return false; }
            @Override public void addSchemaEntry(String format1) { }
            @Override public void addSchemaEntry(String k, ConfigEntryType t, String v, Object d, String desc,
                                                 java.util.EnumSet<ConfigEntry.ConfigEntryFlags> f,
                                                 java.util.EnumSet<org.metabit.platform.support.config.ConfigScope> s) { }
            @Override public void addSchemaEntry(ConfigSchemaEntry entry) { }
            @Override public void init(ConfigFactoryContext ctx) { }
            @Override public void transferDefaults(DefaultsSink defaultLayer) { }
            @Override public java.util.Set<String> getEntryKeys() { return java.util.Set.of("k"); }
            @Override public org.metabit.platform.support.config.interfaces.ConfigEntrySpecification getSpecification(String fullKey)
                { return entry("k", ConfigEntryType.STRING, "[a-z]+"); }
            };
        assertRejected(legacy.validateConfigEntry("k", text("k", "v")), Reason.UNSPECIFIED, "[a-z]+");
        }

    // ---------------------------------------------------------------------------------------------------------------
    // ON_INVALID in the schema format

    private static ConfigSchema parse(String entries) throws ConfigCheckedException
        {
        Map<String, ConfigSchema> schemas = JsonConfigSchemaParser.parseJSON("[" + entries + "]", ConfigToolContexts.standalone(null, null));
        return schemas.values().iterator().next();
        }

    @Test
    void onInvalidIsParsedCaseInsensitively() throws ConfigCheckedException
        {
        ConfigSchema schema = parse("{ \"KEY\": \"a\", \"TYPE\": \"NUMBER\", \"ON_INVALID\": \"FAIL\" },"
                + "{ \"KEY\": \"b\", \"TYPE\": \"NUMBER\", \"ON_INVALID\": \"fallback\" },"
                + "{ \"KEY\": \"c\", \"TYPE\": \"NUMBER\" }");
        assertEquals(InvalidValueHandling.FAIL, schema.getSpecification("a").getOnInvalid());
        assertEquals(InvalidValueHandling.FALLBACK, schema.getSpecification("b").getOnInvalid());
        assertNull(schema.getSpecification("c").getOnInvalid());
        }

    @Test
    void unknownOnInvalidValueFailsTheSchema()
        {
        Exception ex = assertThrows(Exception.class, () -> parse("{ \"KEY\": \"a\", \"TYPE\": \"NUMBER\", \"ON_INVALID\": \"FAIL_HARD\" }"));
        String text = String.valueOf(ex.getMessage()) + " " + String.valueOf(ex.getCause());
        assertTrue(text.contains("ON_INVALID"), text);
        }

    @Test
    void onInvalidSurvivesExport() throws ConfigCheckedException
        {
        ConfigSchema schema = parse("{ \"KEY\": \"a\", \"TYPE\": \"NUMBER\", \"ON_INVALID\": \"FAIL\" }");
        String json = schema.toJSON("x", false, true);
        assertTrue(json.contains("\"ON_INVALID\": \"FAIL\""), json);
        ConfigSchema reparsed = JsonConfigSchemaParser.parseJSON(json, ConfigToolContexts.standalone(null, null)).values().iterator().next();
        assertEquals(InvalidValueHandling.FAIL, reparsed.getSpecification("a").getOnInvalid());
        }
}
//___EOF___
