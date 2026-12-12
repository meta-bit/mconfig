package org.metabit.platform.support.config.impl.format.jsonschema;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigEntryType;
import org.metabit.platform.support.config.spi.ConfigEntryMetadata;
import org.metabit.platform.support.config.spi.GenericConfigEntryLeaf;
import org.metabit.platform.support.config.schema.InvalidValueHandling;
import org.metabit.platform.support.config.schema.ValidationResult;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-172: {@code x-mconfig-on-invalid}, and rejection reasons from the failing JSON Schema keyword.
 */
class JsonSchemaOnInvalidTest
{
    private static String schema(String onInvalid)
        {
        return "{\"$schema\": \"http://json-schema.org/draft-07/schema#\", \"type\": \"object\", \"properties\": {"
                +"\"token\": { \"type\": \"object\", \"properties\": {"
                +"   \"length\": { \"type\": \"integer\", \"minimum\": 22, \"maximum\": 256"
                +((onInvalid == null) ? "" : ", \"x-mconfig-on-invalid\": \""+onInvalid+"\"")+" } } },"
                +"\"mode\": { \"type\": \"string\", \"enum\": [\"a\", \"b\"] },"
                +"\"secret\": { \"type\": \"string\", \"pattern\": \"^[a-z]+$\", \"x-mconfig-secret\": true }"
                +"} }";
        }

    private static GenericConfigEntryLeaf leaf(String key, String value, ConfigEntryType type)
        { return new GenericConfigEntryLeaf(key, value, type, new ConfigEntryMetadata(null)); }

    @Test
    void onInvalidIsMapped()
        {
        assertEquals(InvalidValueHandling.FAIL, new JsonSchemaConfigSchema(schema("FAIL")).getSpecification("token/length").getOnInvalid());
        assertEquals(InvalidValueHandling.FALLBACK, new JsonSchemaConfigSchema(schema("fallback")).getSpecification("token/length").getOnInvalid());
        assertNull(new JsonSchemaConfigSchema(schema(null)).getSpecification("token/length").getOnInvalid());
        }

    @Test
    void unknownOnInvalidValueFailsLoudly()
        {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> new JsonSchemaConfigSchema(schema("SOMETIMES")));
        assertTrue(ex.getMessage().contains("x-mconfig-on-invalid"), ex.getMessage());
        }

    @Test
    void reasonComesFromTheKeywordNotFromTheValidatorMessage()
        {
        JsonSchemaConfigSchema s = new JsonSchemaConfigSchema(schema(null));
        ValidationResult range = s.validateConfigEntry("token/length", leaf("token/length", "8", ConfigEntryType.NUMBER));
        assertEquals(ValidationResult.Reason.RANGE, range.getReason());
        assertEquals("minimum", range.getRule());

        assertEquals(ValidationResult.Reason.ENUM, s.validateConfigEntry("mode", leaf("mode", "c", ConfigEntryType.STRING)).getReason());

        ValidationResult pattern = s.validateConfigEntry("secret", leaf("secret", "NOT-Lower-7", ConfigEntryType.STRING));
        assertEquals(ValidationResult.Reason.PATTERN, pattern.getReason());
        assertFalse(pattern.toString().contains("NOT-Lower-7"), pattern.toString());

        assertTrue(s.validateConfigEntry("token/length", leaf("token/length", "64", ConfigEntryType.NUMBER)).isValid());
        }
}
//___EOF___
