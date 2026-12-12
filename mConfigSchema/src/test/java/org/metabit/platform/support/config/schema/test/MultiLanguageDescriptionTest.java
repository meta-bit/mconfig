package org.metabit.platform.support.config.schema.test;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigEntryType;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.schema.ConfigSchemaEntry;
import org.metabit.platform.support.config.schema.ConfigSchemaFactory;
import org.metabit.platform.support.config.spi.ConfigToolContexts;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class MultiLanguageDescriptionTest {

    @Test
    public void testMultiLanguageDescription() {
        ConfigSchemaEntry entry = new ConfigSchemaEntry("test", ConfigEntryType.STRING);
        entry.setDescription("Default Description");
        entry.setDescription("en", "English Description");
        entry.setDescription("de", "Deutsche Beschreibung");

        assertEquals("English Description", entry.getDescription(Locale.ENGLISH));
        assertEquals("Deutsche Beschreibung", entry.getDescription(Locale.GERMAN));
        assertEquals("English Description", entry.getDescription(Locale.UK));
        assertEquals("Default Description", entry.getDescription(Locale.FRENCH));
    }

    @Test
    public void testJsonParsingWithMultiLanguageDescription() throws Exception {
        String json = "{\n" +
                "  \"name\": \"testScheme\",\n" +
                "  \"entries\": [\n" +
                "    {\n" +
                "      \"KEY\": \"myKey\",\n" +
                "      \"TYPE\": \"STRING\",\n" +
                "      \"DESCRIPTION\": {\n" +
                "        \"en\": \"English JSON Description\",\n" +
                "        \"de\": \"Deutsche JSON Beschreibung\"\n" +
                "      }\n" +
                "    }\n" +
                "  ]\n" +
                "}";

        ConfigSchemaFactory schemaFactory = ConfigSchemaFactory.create();
        java.util.Map<String, ConfigSchema> schemes = schemaFactory.createSchemasFromJSON(json, ConfigToolContexts.standalone(null, null));
        ConfigSchema schema = schemes.get("testScheme");
        ConfigSchemaEntry entry = (ConfigSchemaEntry) schema.getSpecification("myKey");

        assertEquals("English JSON Description", entry.getDescription(Locale.ENGLISH));
        assertEquals("Deutsche JSON Beschreibung", entry.getDescription(Locale.GERMAN));
    }
}
