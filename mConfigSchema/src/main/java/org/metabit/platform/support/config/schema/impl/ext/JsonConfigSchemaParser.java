package org.metabit.platform.support.config.schema.impl.ext;

import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.schema.ConfigSchemaEntry;
import org.metabit.platform.support.config.schema.ConfigSchemaException;
import org.metabit.platform.support.config.schema.InvalidValueHandling;

import org.metabit.library.format.json.JsonStreamParser;
import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigEntry;
import org.metabit.platform.support.config.ConfigEntryType;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.spi.LogSafe;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;
import java.util.regex.PatternSyntaxException;

import static org.metabit.library.format.json.JsonStreamWriter.jsonEscapeStringContent;

/**
 * Parses JSON config schema to internal runtime representation and provides methods for generating JSON schema output.
 */
public class JsonConfigSchemaParser
{
    private static final char   DOUBLE_QUOTE                = '\"';
    private static final char   COMMA                       = ',';
    private static final char   BACKSLASH                   = '\\';

        public static String generateJson(ConfigSchema schema, String name, boolean filterHidden, boolean sanitizeSecrets)
        {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"NAME\": \"").append(jsonEscapeStringContent(name)).append("\",\n");
        if (schema.getVersion() != null)
            {
            sb.append("  \"VERSION\": \"").append(jsonEscapeStringContent(schema.getVersion())).append("\",\n");
            }
        sb.append("  \"ENTRIES\": [\n");

        List<String> keys = new ArrayList<>(schema.getEntryKeys());
        Collections.sort(keys);

        boolean first = true;
        for (String key : keys)
            {
            ConfigSchemaEntry entry = (ConfigSchemaEntry) schema.getSpecification(key);
            if (filterHidden && entry.isHidden()) continue;

            if (!first) sb.append(",\n");
            sb.append("    ").append(generateEntryJson(entry, sanitizeSecrets));
            first = false;
            }

        sb.append("\n  ]\n");
        sb.append("}\n");
        return sb.toString();
        }

    private static String generateEntryJson(ConfigSchemaEntry entry, boolean sanitizeSecrets)
        {
        StringBuilder sb = new StringBuilder();
        sb.append("{");
        sb.append("\"KEY\": \"").append(jsonEscapeStringContent(entry.getKey())).append("\", ");
        sb.append("\"TYPE\": \"").append(entry.getType().name()).append("\"");

        if (entry.getDescription() != null && !entry.getDescription().isEmpty())
            {
            sb.append(", \"DESCRIPTION\": \"").append(jsonEscapeStringContent(entry.getDescription())).append("\"");
            }

        if (entry.getDefault() != null)
            {
            if (!sanitizeSecrets || !entry.isSecret())
                {
                sb.append(", \"DEFAULT\": \"").append(jsonEscapeStringContent(entry.getDefault())).append("\"");
                }
            }

        if (entry.getValidationPattern() != null)
            {
            sb.append(", \"PATTERN\": \"").append(jsonEscapeStringContent(entry.getValidationPattern())).append("\"");
            }

        if (entry.isSecret())
            {
            sb.append(", \"SECRET\": true");
            }

        if (entry.isHidden())
            {
            sb.append(", \"HIDDEN\": true");
            }

        if (entry.getWriteScope() != null)
            {
            sb.append(", \"WRITE_SCOPE\": \"").append(entry.getWriteScope().name()).append("\"");
            }

        if (entry.getOnInvalid() != null)
            {
            sb.append(", \"ON_INVALID\": \"").append(entry.getOnInvalid().name()).append("\"");
            }

        if (entry.getMinArity() != (entry.isMandatory() ? 1 : 0))
            {
            sb.append(", \"MINARITY\": ").append(entry.getMinArity());
            }

        if (entry.getMaxArity() != (entry.isList() ? -1 : 1))
            {
            sb.append(", \"MAXARITY\": ").append(entry.getMaxArity());
            }

        sb.append("}");
        return sb.toString();
        }

    /**
     * main parsing function.
     * convert all four format variants to a map of ConfigSchemas.
     * for the format variant without a name, the String key is "".
     *
     * @param jsonFormattedConfigSchema the string supposed to be a JSON ConfigSchema format
     * @param ctx                       the internal context to use in parsing
     * @return all ConfigSchemas parsed
     *
     * @throws org.metabit.platform.support.config.ConfigCheckedException if the input is not in a valid config schema format.
     */
    public static Map<String, ConfigSchema> parseJSON(String jsonFormattedConfigSchema, ConfigFactoryContext ctx)
            throws ConfigCheckedException
        {
        Map<String, ConfigSchema> resultmap = new HashMap<>();

        org.metabit.platform.support.config.interfaces.ConfigLoggingInterface logger = (ctx != null) ? ctx.getLogger() : null;
        MultiFormatConfigSchemaParser mfcsp = new MultiFormatConfigSchemaParser(resultmap, logger);
        try
            {
            JsonStreamParser.parseJson(jsonFormattedConfigSchema, mfcsp);
            }
        catch (JsonStreamParser.JsonParsingException ex)
            {
            // logger: the Schema was not good.
            throw new ConfigSchemaException(ex.getMessage(), ex, ex.getLine(), ex.getColumn());
            }
        catch (SchemaPropertyException ex)
            {
            // a property value the schema format does not accept: mConfig's own reason, naming entry and property
            throw new ConfigSchemaException("the schema is refused: "+ex.getMessage(), Collections.singletonList(ex.getMessage()));
            }
        catch (IllegalArgumentException ex)
            {
            // logger: the Schema was not good.
            throw new ConfigCheckedException(ex);
            }
        // an edition this reader does not know comes first: the other checks would judge the file by the wrong rules
        if (!mfcsp.getEditionProblems().isEmpty())
            {
            throw new ConfigSchemaException("the schema is refused: " + String.join("; ", mfcsp.getEditionProblems()), mfcsp.getEditionProblems());
            }
        // a schema is a contract, like code: entries without KEY, markers mConfig does not enforce (M4) and mistyped
        // keys refuse it as a whole, with all problems named at once
        List<String> contractProblems = new ArrayList<>(mfcsp.getMissingKeyProblems());
        contractProblems.addAll(mfcsp.getUnenforcedFlagProblems());
        contractProblems.addAll(mfcsp.getUnenforcedPropertyProblems());
        if (!contractProblems.isEmpty())
            {
            String hint;
            if (!mfcsp.getUnenforcedFlagProblems().isEmpty())
                { hint = ". Only MANDATORY is enforced among the FLAGS; READ_ONLY and WRITE_ONLY are not supported; for secrets use \"SECRET\": true."; }
            else if (!mfcsp.getMissingKeyProblems().isEmpty())
                { hint = ". Expected a JSON array of entry objects, each with its own KEY: [ { \"KEY\": \"server/port\", \"TYPE\": \"NUMBER\" } ]."; }
            else
                { hint = "; leave it out until mConfig enforces it."; }
            throw new ConfigSchemaException("the schema is refused: " + String.join("; ", contractProblems) + hint, contractProblems);
            }
        // a schema without entries is never intended; it is what a wrong shape parses to (M5).
        // Loading it silently would leave every entry without schema, including SECRET protection.
        if (resultmap.isEmpty())
            {
            throw new ConfigSchemaException("the schema contains no entries. Expected a JSON array of entry objects, each with its own KEY: "
                    +"[ { \"KEY\": \"server/port\", \"TYPE\": \"NUMBER\" } ]. An object keyed by configuration key is not a schema.", 0, 0);
            }
        for (Map.Entry<String, ConfigSchema> schema : resultmap.entrySet())
            {
            if (schema.getValue().getEntryKeys().isEmpty())
                {
                String name = schema.getKey().isEmpty() ? "the schema" : "schema '"+schema.getKey()+"'";
                throw new ConfigSchemaException(name+" contains no entries. Expected a JSON array of entry objects, each with its own KEY, "
                        +"or { \"NAME\": ..., \"ENTRIES\": [ ... ] }. An object keyed by configuration key is not a schema.", 0, 0);
                }
            }
        // a DEFAULT that cannot serve as a value: warned once per load (since 0.9.1); refusing the schema is for 0.9.10
        if (logger != null)
            {
            for (Map.Entry<String, ConfigSchema> schema : resultmap.entrySet())
                {
                if (schema.getValue() instanceof ConfigSchemaImpl)
                    { ((ConfigSchemaImpl) schema.getValue()).warnAboutInvalidDefaults(logger, schema.getKey()); }
                }
            }
        return resultmap;
        }

    /**
     * a schema property with a value it does not accept. Unchecked, since it is thrown from within the JSON stream
     * callbacks; {@link #parseJSON} turns it into a {@link ConfigSchemaException} naming entry and property. The
     * reason never quotes a DEFAULT or a boolean property's value.
     */
    static final class SchemaPropertyException extends IllegalArgumentException
    {
        private static final long serialVersionUID = 1L;

        SchemaPropertyException(String reason)
            {
            super(reason);
            }
    }

    /**
     * a JSON number without fractional part, as a long: 1, and also 1.0 or 1e0, which JSON and JSON Schema treat as the
     * same number (since 0.9.1; the meta-schema cannot tell them apart).
     *
     * @return the value; null for anything else, a fraction, and integers beyond the range of long
     */
    static Long integralValue(Object value)
        {
        if (value instanceof Integer || value instanceof Long)
            { return ((Number) value).longValue(); }
        if (!(value instanceof Double || value instanceof BigDecimal))
            { return null; }
        try
            {
            BigDecimal decimal = (value instanceof Double) ? BigDecimal.valueOf((Double) value) : (BigDecimal) value;
            return decimal.longValueExact();
            }
        catch (NumberFormatException | ArithmeticException e)
            { return null; } // infinite, a fraction, or beyond long
        }

    // mapping class internal to the Schema converter.
    static class ConfigSchemaSetter extends org.metabit.library.format.json.DummyJsonStreamConsumer
    {
        enum ConfigEntryLabel
        {NONE, TYPE, KEY, DESCRIPTION, FLAGS, DEFAULT, PATTERN, SCOPES, SECRET, WRITE_SCOPE}

        private final ConfigSchemaEntry   to;
        private final Map<String, Object> data = new HashMap<>();
        private String currentKey;
        private List<Object> currentArray;

        ConfigSchemaSetter(ConfigSchemaEntry target)
            {
            to = target;
            }

        @Override
        public void consumeObjectEntryStart(int line, int column, int level, String key)
            {
            currentKey = key;
            }

        @Override
        public void consumeObjectEntryEnd(int line, int column, int level)
            {
            currentKey = null;
            }

        @Override
        public void consumeString(int line, int column, int level, String string)
            {
            addValue(string);
            }

        @Override
        public void consumeTrue(int line, int column, int level)
            {
            addValue(Boolean.TRUE);
            }

        @Override
        public void consumeFalse(int line, int column, int level)
            {
            addValue(Boolean.FALSE);
            }

        private void addValue(Object value)
            {
            if (currentArray != null)
                {
                currentArray.add(value);
                }
            else if (currentKey != null)
                {
                data.put(currentKey, value);
                }
            }

        @Override
        public void consumeArrayStart(int line, int column, int level)
            {
            currentArray = new ArrayList<>();
            }

        @Override
        public void consumeArrayEnd(int line, int column, int level)
            {
            if (currentKey != null)
                {
                data.put(currentKey, currentArray);
                }
            currentArray = null;
            }

        @Override
        public void consumeObjectEnd(int line, int column, int level)
            {
            // For single entry parsing, we expect only one main object.
            // We apply data when that object ends.
            applyData(to, data);
            }

        static void applyData(ConfigSchemaEntry entry, Map<String, Object> data)
            {
            // use a normalized map for case-insensitive lookup
            Map<String, Object> norm = new HashMap<>();
            // When adding new features to the schema format, add the key to ENTRY_KEYS and handle it below.
            // Keys in the MANDATORY block are checked against knownMandatoryKeys.
            // See devdocs/config_schemas_internals.md for more details.
            data.forEach((k, v) -> norm.put(k.toUpperCase(), v));

            if (norm.containsKey("KEY"))
                {
                Object key = norm.get("KEY");
                if (!(key instanceof String))
                    { throw refused(entry, "KEY must be a string"); }
                entry.key = (String) key;
                }
            if (norm.containsKey("TYPE"))
                {
                entry.type = enumValue(entry, "TYPE", norm.get("TYPE"), ConfigEntryType.class, null);
                }

            if (norm.containsKey("MINARITY"))
                {
                entry.setMinArity(intValue(entry, "MINARITY", norm.get("MINARITY")));
                }
            if (norm.containsKey("MAXARITY"))
                {
                entry.setMaxArity(intValue(entry, "MAXARITY", norm.get("MAXARITY")));
                }
            if (norm.containsKey("ARITY"))
                {
                applyArity(entry, norm.get("ARITY"));
                }

            if (norm.containsKey("DESCRIPTION"))
                {
                Object desc = norm.get("DESCRIPTION");
                if (desc instanceof Map)
                    {
                    Map<?, ?> m = (Map<?, ?>) desc;
                    Map<String, String> descriptions = new HashMap<>();
                    m.forEach((k, v) -> descriptions.put(String.valueOf(k), String.valueOf(v)));
                    entry.setDescriptions(descriptions);
                    }
                else
                    {
                    entry.description = String.valueOf(desc);
                    }
                }
            if (norm.containsKey("DEFAULT"))
                {
                Object defaultValue = norm.get("DEFAULT");
                // an object has no value form; it was stored as its Java text "{x=1}". The value is not quoted.
                boolean scalarOrList = !(defaultValue instanceof Map);
                if (defaultValue instanceof List)
                    {
                    for (Object element : (List<?>) defaultValue)
                        {
                        if (element instanceof Map || element instanceof List)
                            { scalarOrList = false; }
                        }
                    }
                if (!scalarOrList)
                    { throw refused(entry, "DEFAULT must be a single value or a list of single values, not an object or a nested list"); }
                entry.defaultValue = normalizeDefaultValue(defaultValue);
                }

            if (norm.containsKey("PATTERN"))
                {
                Object pattern = norm.get("PATTERN");
                if (!(pattern instanceof String))
                    { throw refused(entry, "PATTERN must be a string"); }
                try
                    {
                    entry.setValidationPattern((String) pattern);
                    }
                catch (PatternSyntaxException e)
                    {
                    // the description names the problem, not the pattern; the meta-schema checks it as well (since 0.9.1)
                    throw refused(entry, "PATTERN is not a valid regular expression ("+e.getDescription()+" near index "+e.getIndex()+")");
                    }
                }

            // a JSON boolean only: "SECRET": "yes" used to mean false, leaving a credential unprotected without a word
            if (norm.containsKey("SECRET"))
                {
                entry.setSecret(booleanValue(entry, "SECRET", norm.get("SECRET")));
                }

            if (norm.containsKey("SCOPES"))
                {
                EnumSet<ConfigScope> set = EnumSet.noneOf(ConfigScope.class);
                for (Object s : listValue(entry, "SCOPES", norm.get("SCOPES")))
                    {
                    set.add(enumValue(entry, "SCOPES", s, ConfigScope.class, null));
                    }
                entry.setScopes(set);
                }

            if (norm.containsKey("FLAGS"))
                {
                EnumSet<ConfigEntry.ConfigEntryFlags> set = EnumSet.noneOf(ConfigEntry.ConfigEntryFlags.class);
                for (Object f : listValue(entry, "FLAGS", norm.get("FLAGS")))
                    {
                    // all flags parse; the ones not enforced are refused with their own reason (collectUnenforcedFlags)
                    set.add(enumValue(entry, "FLAGS", f, ConfigEntry.ConfigEntryFlags.class, "MANDATORY, SECRET"));
                    }
                entry.setFlags(set);
                }

            if (norm.containsKey("HIDDEN"))
                {
                entry.setHidden(booleanValue(entry, "HIDDEN", norm.get("HIDDEN")));
                }

            if (norm.containsKey("WRITE_SCOPE"))
                {
                entry.setWriteScope(enumValue(entry, "WRITE_SCOPE", norm.get("WRITE_SCOPE"), ConfigScope.class, null));
                }

            if (norm.containsKey("ON_INVALID"))
                {
                entry.setOnInvalid(parseOnInvalid(entry.key, norm.get("ON_INVALID")));
                }

            Object mandatoryBlock = norm.get("MANDATORY");
            if (mandatoryBlock != null && !(mandatoryBlock instanceof Map))
                {
                // "MANDATORY": true would otherwise be ignored, and the entry not be mandatory
                throw refused(entry, "MANDATORY must be an object (the block of requirements); for an entry that must be present, use \"FLAGS\": [\"MANDATORY\"]");
                }
            if (mandatoryBlock instanceof Map)
                {
                Map<?, ?> m = (Map<?, ?>) mandatoryBlock;

                // If a key is added here, it means older versions of the library will reject schemas
                // that use this feature inside a MANDATORY block, which is the intended future-proofing behavior.
                // Only keys mConfig checks belong here: a known key that is not checked defeats the block (since 0.9.1
                // SCHEME and REQUIRE_PATH are no longer listed; nothing checked them).
                List<String> knownMandatoryKeys = Arrays.asList("EXISTS", "IS_DIRECTORY", "IS_FILE", "CAN_WRITE", "AFTER", "BEFORE", "REQUIRE_OFFSET");
                for (Object k : m.keySet())
                    {
                    String blockKey = String.valueOf(k).toUpperCase(Locale.ROOT);
                    Object blockValue = m.get(k);
                    if ("AFTER".equals(blockKey) || "BEFORE".equals(blockKey))
                        {
                        if (!(blockValue instanceof String))
                            { throw refused(entry, "MANDATORY "+blockKey+" must be a string (ISO-8601, or \"now\")"); }
                        }
                    else if (knownMandatoryKeys.contains(blockKey) && !(blockValue instanceof Boolean))
                        {
                        // "EXISTS": "true" used to mean false: the requirement went unchecked
                        throw refused(entry, "MANDATORY "+blockKey+" must be true or false (a JSON boolean)");
                        }
                    // a check on a type it does not apply to was ignored; the block promises every requirement is met
                    String appliesTo = appliesTo(blockKey);
                    ConfigEntryType declared = (entry.type != null) ? entry.type : ConfigEntryType.STRING;
                    if (appliesTo != null && !Arrays.asList(appliesTo.split(" ")).contains(declared.name()))
                        {
                        throw refused(entry, "MANDATORY "+blockKey+" applies to "+appliesTo.replace(" ", ", ")+" entries only, not "
                                +declared.name()+((entry.type == null) ? " (no TYPE means STRING)" : ""));
                        }
                    }

                if (entry.type == ConfigEntryType.FILEPATH)
                    {
                    Map<String, Object> pathFlags = new HashMap<>();
                    List<String> pathKeys = Arrays.asList("EXISTS", "IS_DIRECTORY", "IS_FILE", "CAN_WRITE");
                    for (Object k : m.keySet())
                        {
                        String key = String.valueOf(k).toUpperCase();
                        if (pathKeys.contains(key))
                            {
                            pathFlags.put(key, m.get(k));
                            }
                        }
                    entry.setPathValidationFlags(pathFlags);
                    }

                if (entry.type == ConfigEntryType.DATE || entry.type == ConfigEntryType.TIME || entry.type == ConfigEntryType.DATETIME)
                    {
                    Map<String, Object> temporalFlags = new HashMap<>();
                    List<String> temporalKeys = Arrays.asList("AFTER", "BEFORE", "REQUIRE_OFFSET");
                    for (Object k : m.keySet())
                        {
                        String key = String.valueOf(k).toUpperCase();
                        if (temporalKeys.contains(key))
                            {
                            temporalFlags.put(key, m.get(k));
                            }
                        }
                    entry.setTemporalValidationFlags(temporalFlags);
                    }

                for (Object k : m.keySet())
                    {
                    String featureName = String.valueOf(k).toUpperCase();
                    if (!knownMandatoryKeys.contains(featureName))
                        {
                        entry.setHasUnknownMandatoryFeatures(true);
                        break;
                        }
                    }
                }
            }

        /**
         * normalize a DEFAULT value from JSON into the String form ConfigSchemaEntry stores.
         * <p>
         * JSON permits the value to be a string, a number, a boolean, or an array; schema
         * authors write all of these. ConfigSchemaEntry.defaultValue is a String, and is
         * converted to the declared TYPE on read, so every scalar is simply stringified.
         * Arrays become a comma-separated list, which is the form ConfigTypeConverter
         * .toStringList() expects for MULTIPLE_STRINGS entries.
         *
         * @param value the raw parsed JSON value, or null
         * @return the String form to store, or null
         */
        private static String normalizeDefaultValue(Object value)
            {
            if (value == null)
                {
                return null;
                }
            if (value instanceof List)
                {
                StringBuilder sb = new StringBuilder();
                for (Object element : (List<?>) value)
                    {
                    if (sb.length() > 0) sb.append(',');
                    sb.append(String.valueOf(element));
                    }
                return sb.toString();
                }
            return String.valueOf(value);
            }

        /**
         * ON_INVALID: FALLBACK or FAIL, case-insensitive. Anything else is a schema error, so a typo cannot turn a
         * FAIL meant by the schema author into a silent FALLBACK.
         */
        static InvalidValueHandling parseOnInvalid(String key, Object value)
            {
            String text = (value == null) ? "" : String.valueOf(value).trim().toUpperCase(Locale.ROOT);
            for (InvalidValueHandling handling : InvalidValueHandling.values())
                {
                if (handling.name().equals(text))
                    { return handling; }
                }
            throw new SchemaPropertyException(entryName(key)+": ON_INVALID must be FALLBACK or FAIL, not \""+LogSafe.text(String.valueOf(value))+"\"");
            }

        /**
         * ARITY: a non-negative number, or a range "min..max" with max a number, "*" or "n". Anything else refuses the
         * schema with a reason, instead of a NumberFormatException or ArrayIndexOutOfBoundsException.
         */
        private static void applyArity(ConfigSchemaEntry entry, Object value)
            {
            String hint = "ARITY must be a number or a range such as \"1..5\" or \"1..*\"";
            if (value instanceof Double || value instanceof BigDecimal)
                {
                Long integral = integralValue(value);
                if (integral == null)
                    { throw refused(entry, hint); }
                value = integral;
                }
            if (!(value instanceof String || value instanceof Integer || value instanceof Long))
                { throw refused(entry, hint); }
            String arity = String.valueOf(value).trim();
            String[] parts = arity.split("\\.\\.", -1);
            try
                {
                if (parts.length == 1)
                    {
                    int val = Integer.parseInt(parts[0].trim());
                    if (val < 0) { throw refused(entry, hint); }
                    entry.setMinArity(val);
                    entry.setMaxArity(val);
                    }
                else if (parts.length == 2)
                    {
                    int min = Integer.parseInt(parts[0].trim());
                    String upper = parts[1].trim();
                    int max = ("*".equals(upper) || "n".equalsIgnoreCase(upper)) ? -1 : Integer.parseInt(upper);
                    if (min < 0 || max < -1) { throw refused(entry, hint); }
                    entry.setMinArity(min);
                    entry.setMaxArity(max);
                    }
                else
                    { throw refused(entry, hint); }
                }
            catch (NumberFormatException e)
                { throw refused(entry, hint); }
            }

        /** @return the types a MANDATORY block key checks, separated by blanks; null for a key this reader does not know. */
        private static String appliesTo(String blockKey)
            {
            switch (blockKey)
                {
                case "EXISTS":
                case "IS_DIRECTORY":
                case "IS_FILE":
                case "CAN_WRITE":
                    return "FILEPATH";
                case "AFTER":
                case "BEFORE":
                    return "DATE TIME DATETIME";
                case "REQUIRE_OFFSET":
                    return "DATETIME";
                default:
                    return null;
                }
            }

        /** an integer property (MINARITY, MAXARITY): a JSON integer within int range; 1.0 counts as 1. */
        private static int intValue(ConfigSchemaEntry entry, String property, Object value)
            {
            Long integral = integralValue(value);
            if (integral != null && integral >= Integer.MIN_VALUE && integral <= Integer.MAX_VALUE)
                { return integral.intValue(); }
            throw refused(entry, property+" must be an integer (up to "+Integer.MAX_VALUE+")");
            }

        /** a boolean property: a JSON boolean only. The value is not quoted; it is next to SECRET. */
        private static boolean booleanValue(ConfigSchemaEntry entry, String property, Object value)
            {
            if (value instanceof Boolean)
                { return (Boolean) value; }
            throw refused(entry, property+" must be true or false (a JSON boolean, not a string)");
            }

        /** a list property (FLAGS, SCOPES): a JSON array. */
        private static List<?> listValue(ConfigSchemaEntry entry, String property, Object value)
            {
            if (value instanceof List)
                { return (List<?>) value; }
            throw refused(entry, property+" must be a list, e.g. [\"…\"]");
            }

        /**
         * a value naming an enum constant, case-insensitive.
         *
         * @param allowed the values to name in the reason; null names all constants
         */
        private static <E extends Enum<E>> E enumValue(ConfigSchemaEntry entry, String property, Object value, Class<E> type, String allowed)
            {
            if (value instanceof String)
                {
                String text = ((String) value).trim().toUpperCase(Locale.ROOT);
                for (E constant : type.getEnumConstants())
                    {
                    if (constant.name().equals(text))
                        { return constant; }
                    }
                }
            StringJoiner names = new StringJoiner(", ");
            if (allowed != null)
                { names.add(allowed); }
            else
                {
                for (E constant : type.getEnumConstants())
                    { names.add(constant.name()); }
                }
            String shown = (value instanceof String) ? "\""+LogSafe.text((String) value)+"\"" : "a "+jsonKind(value);
            throw refused(entry, property+" must be one of "+names+", not "+shown);
            }

        private static String jsonKind(Object value)
            {
            if (value instanceof Boolean) return "boolean";
            if (value instanceof Number) return "number";
            if (value instanceof List) return "list";
            if (value instanceof Map) return "object";
            return "value";
            }

        private static String entryName(String key)
            {
            return (key == null) ? "a schema entry without KEY" : "schema entry '"+LogSafe.text(key)+"'";
            }

        private static SchemaPropertyException refused(ConfigSchemaEntry entry, String reason)
            {
            return new SchemaPropertyException(entryName(entry.key)+": "+reason);
            }

        @Override public void consumeNumberInteger(int line, int column, int level, int i) { addValue(i); }
        @Override public void consumeNumberLong(int line, int column, int level, long l) { addValue(l); }
        @Override public void consumeNumberDouble(int line, int column, int level, double v) { addValue(v); }
        @Override public void consumeNumberBigInteger(int line, int column, int level, BigInteger bigInteger) { addValue(bigInteger); }
        @Override public void consumeNumberBigDecimal(int line, int column, int level, BigDecimal bigDecimal) { addValue(bigDecimal); }
    }

    /**
     * Implementation of {@link JsonStreamParser.JsonStreamConsumer} that handles
     * multiple JSON formats for configuration schemas.
     * 
     * <p><b>Implementation Note:</b> This parser uses a stack-based approach for 
     * state management to support hierarchical JSON structures (like the {@code MANDATORY} 
     * block). Future changes should ensure that any nested objects or arrays correctly 
     * push their parent state onto the respective stacks and pop it back during 
     * the end-of-structure consumption to maintain data integrity and linkage. 
     * See {@code devdocs/config_schemas_internals.md} for more details.</p>
     */
    private static class MultiFormatConfigSchemaParser extends org.metabit.library.format.json.DummyJsonStreamConsumer
    {
        private final ConfigLoggingInterface    logger;
        private final Map<String, ConfigSchema> resultStorage;
        private final List<String>              unenforcedFlagProblems = new ArrayList<>();
        private final List<String>              editionProblems        = new ArrayList<>();
        private final List<String>              missingKeyProblems     = new ArrayList<>();
        private final List<String>              unenforcedPropertyProblems = new ArrayList<>();

        /** the highest schema file format edition this reader understands (MLIB-135). */
        static final int SUPPORTED_EDITION = 1;

        /** the keys of a schema entry that are parsed (upper case). Keep in step with ConfigSchemaSetter.applyData. */
        static final Set<String> ENTRY_KEYS = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
                "KEY", "TYPE", "DESCRIPTION", "DEFAULT", "PATTERN", "SECRET", "SCOPES", "FLAGS", "MANDATORY", "HIDDEN",
                "MINARITY", "MAXARITY", "ARITY", "WRITE_SCOPE", "ON_INVALID")));
        /** documented as markers, but only as FLAGS values, and not enforced: refused as properties. */
        static final Set<String> NOT_PARSED_KEYS = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
                "SENSITIVE", "READ_ONLY", "WRITE_ONLY")));
        /**
         * parsed properties mConfig does not act on yet: refused, as a schema promising a restriction mConfig does not
         * apply would mislead (since 0.9.1). SCOPES (where an entry may be set) was read and never consulted.
         */
        static final Set<String> UNENFORCED_PROPERTIES = Collections.unmodifiableSet(new LinkedHashSet<>(Collections.singletonList(
                "SCOPES")));

        private enum ParsingScope { ROOT, SCHEMA_LIST, SCHEMA, ENTRY_LIST, ENTRY, NESTED_OBJECT, NESTED_ARRAY }
        private final Deque<ParsingScope> scopeStack = new ArrayDeque<>();
        private final Deque<String> keyStack = new ArrayDeque<>();
        
        private String currentKey;
        private Map<String, Object> currentObjectData;
        private final Deque<Map<String, Object>> objectStack = new ArrayDeque<>();
        private List<Object> currentArrayData;
        private final Deque<List<Object>> arrayStack = new ArrayDeque<>();

        public MultiFormatConfigSchemaParser(Map<String, ConfigSchema> result, ConfigLoggingInterface logger)
            {
            this.resultStorage = result;
            this.logger = logger;
            scopeStack.push(ParsingScope.ROOT);
            currentObjectData = new HashMap<>(); // Initialize root object
            }

        @Override
        public void consumeObjectStart(int line, int column, int level)
            {
            String key = (currentKey != null) ? currentKey : "";
            keyStack.push(key);
            
            ParsingScope parentScope = scopeStack.peek();
            if (parentScope == ParsingScope.ROOT || parentScope == ParsingScope.SCHEMA_LIST || parentScope == ParsingScope.ENTRY_LIST || (parentScope == ParsingScope.SCHEMA && "entries".equalsIgnoreCase(key)))
                {
                ParsingScope nextScope;
                if (parentScope == ParsingScope.ENTRY_LIST || (parentScope == ParsingScope.SCHEMA && "entries".equalsIgnoreCase(key)) || (parentScope == ParsingScope.SCHEMA_LIST && key.isEmpty()))
                    {
                    nextScope = ParsingScope.ENTRY;
                    }
                else
                    {
                    nextScope = ParsingScope.SCHEMA;
                    }
                scopeStack.push(nextScope);
                }
            else
                {
                scopeStack.push(ParsingScope.NESTED_OBJECT); 
                }
            
            if (currentObjectData != null)
                {
                objectStack.push(currentObjectData);
                }
            currentObjectData = new HashMap<>();
            currentKey = null; // Correctly reset currentKey here
            }

        @Override
        public void consumeObjectEnd(int line, int column, int level)
            {
            ParsingScope currentScope = scopeStack.pop();
            String objKey = keyStack.pop();
            Map<String, Object> data = currentObjectData;
            
            currentObjectData = objectStack.isEmpty() ? null : objectStack.pop();

            if (scopeStack.peek() == ParsingScope.NESTED_ARRAY)
                {
                // an object inside a value list (e.g. DEFAULT): it belongs to the list, so the property check sees it
                if (currentArrayData != null) currentArrayData.add(data);
                }
            else if (currentObjectData != null && !objKey.isEmpty())
                {
                currentObjectData.put(objKey, data);
                }

            if (currentScope == ParsingScope.ENTRY)
                {
                processEntry(data, objKey);
                }
            else if (currentScope == ParsingScope.SCHEMA)
                {
                boolean isEntry = data.containsKey("key") || data.containsKey("KEY");
                if (isEntry)
                    {
                    processEntry(data, objKey);
                    }
                else
                    {
                    processSchema(data, objKey);
                    }
                }
            }

        private void processSchema(Map<String, Object> data, String parentName)
            {
            Map<String, Object> norm = new HashMap<>();
            data.forEach((k, v) -> norm.put(k.toUpperCase(), v));

            Object nameValue = norm.getOrDefault("NAME", parentName);
            if (nameValue != null && !(nameValue instanceof String))
                { throw new SchemaPropertyException("schema NAME must be a string"); } // was a ClassCastException
            String name = (nameValue == null) ? "" : (String) nameValue;
            ConfigSchemaImpl schema = (ConfigSchemaImpl) resultStorage.computeIfAbsent(name, k -> new ConfigSchemaImpl(k));
            if (norm.containsKey("VERSION"))
                {
                schema.setVersion(String.valueOf(norm.get("VERSION")));
                }
            checkEdition(name, norm.get("EDITION"), norm.containsKey("EDITION"));
            Object entries = norm.get("ENTRIES");
            if (entries instanceof List)
                {
                List<?> entriesList = (List<?>) entries;
                for (Object entryObj : entriesList)
                    {
                    if (entryObj instanceof ConfigSchemaEntry)
                        {
                        schema.addSchemaEntry((ConfigSchemaEntry) entryObj);
                        }
                    else if (entryObj instanceof Map)
                        {
                        ConfigSchemaEntry entry = new ConfigSchemaEntry();
                        ConfigSchemaSetter.applyData(entry, (Map<String, Object>) entryObj);
                        collectUnenforcedFlags(entry);
                        checkEntryKeys(entry.getKey(), (Map<String, Object>) entryObj);
                        schema.addSchemaEntry(entry);
                        }
                    }
                }
            
            // Handle the case where entries were added to resultStorage with name "" but should have been here
            if (resultStorage.containsKey("") && name != null && !name.isEmpty())
                {
                ConfigSchema anonymous = resultStorage.get("");
                for (String key : anonymous.getEntryKeys())
                    {
                    schema.addSchemaEntry((ConfigSchemaEntry) anonymous.getSpecification(key));
                    }
                resultStorage.remove("");
                }
            }

        /**
         * Processes a single configuration entry from the parsed JSON data.
         * 
         * <p>If the entry contains unknown features within a {@code MANDATORY} block, 
         * a {@link ConfigException} with {@link ConfigException.ConfigExceptionReason#UNKNOWN_MANDATORY_FEATURE} 
         * is thrown to ensure future-proofing. See {@code devdocs/config_schemas_internals.md} 
         * for the mechanism details.</p>
         * 
         * @param data the map of parsed JSON properties for the entry
         * @param parentName the name of the parent schema (if any)
         */
        private void processEntry(Map<String, Object> data, String parentName)
            {
            ConfigSchemaEntry entry = new ConfigSchemaEntry();
            ConfigSchemaSetter.applyData(entry, data);
            
            if (entry.hasUnknownMandatoryFeatures())
                {
                throw new ConfigException(ConfigException.ConfigExceptionReason.UNKNOWN_MANDATORY_FEATURE, "Unknown mandatory feature for entry '" + entry.getKey() + "'");
                }
            collectUnenforcedFlags(entry);
            checkEntryKeys(entry.getKey(), data);

            ParsingScope parentScope = scopeStack.peek();
            if (parentScope == ParsingScope.ENTRY_LIST)
                {
                currentArrayData.add(entry);
                }
            else if (parentScope == ParsingScope.ROOT || parentScope == ParsingScope.SCHEMA_LIST || parentScope == ParsingScope.SCHEMA || parentScope == ParsingScope.ENTRY)
                {
                // Format 1 or 3: entries directly under the config name or at top
                String name = (parentScope == ParsingScope.SCHEMA_LIST || parentScope == ParsingScope.SCHEMA || parentScope == ParsingScope.ENTRY) ? parentName : "";
                if (name == null) name = "";
                ConfigSchema schema = resultStorage.computeIfAbsent(name, k -> new ConfigSchemaImpl(k));
                schema.addSchemaEntry(entry);
                }
            }

        /**
         * collect FLAGS values that are parsed, but not acted upon yet; the schema is refused if there are any.
         * <p>
         * Of the flags, only MANDATORY is enforced. The SECRET flag is the dangerous case:
         * secret handling reads the separate {@code "SECRET": true} property, so an entry
         * marked with the flag alone stays unprotected. A SECRET flag next to
         * {@code "SECRET": true} is merely redundant and accepted.
         * <p>
         * Since 0.9.0 (M4): a schema is a contract, so one that promises protection mConfig does not give is refused
         * as a whole, with every such entry named at once. 0.8.15 only warned.
         *
         * @param entry the parsed entry
         */
        @SuppressWarnings("deprecation") // READ_ONLY and WRITE_ONLY: dropped, refused by name until the constants go
        private void collectUnenforcedFlags(ConfigSchemaEntry entry)
            {
            EnumSet<ConfigEntry.ConfigEntryFlags> flags = entry.getFlags();
            List<String> unenforced = new ArrayList<>();
            List<String> unsupported = new ArrayList<>();
            if (flags.contains(ConfigEntry.ConfigEntryFlags.SECRET) && !entry.isSecret())
                {
                unenforced.add("SECRET (use \"SECRET\": true)");
                }
            for (ConfigEntry.ConfigEntryFlags flag : flags)
                {
                if (flag == ConfigEntry.ConfigEntryFlags.READ_ONLY || flag == ConfigEntry.ConfigEntryFlags.WRITE_ONLY)
                    { unsupported.add(flag.name()); } // dropped 2026-12-24 (MLIB-131): no use case in mConfig's model
                else if (flag == ConfigEntry.ConfigEntryFlags.SENSITIVE)
                    { unenforced.add(flag.name()); }
                }
            if (!unsupported.isEmpty())
                {
                unenforcedFlagProblems.add("'" + LogSafe.text(entry.getKey()) + "': FLAGS not supported: " + String.join(", ", unsupported));
                }
            if (!unenforced.isEmpty())
                {
                unenforcedFlagProblems.add("'" + LogSafe.text(entry.getKey()) + "': FLAGS not enforced yet: " + String.join(", ", unenforced));
                }
            }

        /**
         * check the keys of one schema entry (author decision 2026-12-04).
         * <ul>
         * <li>a key that looks like a mistake refuses the schema: close to a known key ({@code SECERT}, {@code DEFUALT}),
         *     or documented as a property but not parsed ({@code SENSITIVE}). A typo like {@code SECERT} would leave a
         *     credential unprotected without a word.</li>
         * <li>any other unknown key gets a WARNING and is ignored, so a schema written for a newer mConfig still loads
         *     (keys outside the MANDATORY block are optional by design).</li>
         * <li>keys starting with {@code x-} or {@code $} are annotations and pass silently.</li>
         * </ul>
         */
        private void checkEntryKeys(String entryKey, Map<String, Object> data)
            {
            // an entry without KEY applies to nothing; it is what a wrong shape parses to (since 0.9.1 refused, was a WARNING)
            if (entryKey == null || entryKey.isEmpty())
                {
                List<String> names = new ArrayList<>();
                for (String rawKey : new TreeSet<>(data.keySet()))
                    { names.add(LogSafe.text(rawKey)); }
                missingKeyProblems.add("an entry has no KEY (its properties: " + (names.isEmpty() ? "none" : String.join(", ", names)) + ")");
                }
            for (String rawKey : data.keySet())
                {
                String key = rawKey.toUpperCase(Locale.ROOT);
                if (UNENFORCED_PROPERTIES.contains(key))
                    {
                    unenforcedPropertyProblems.add("'" + LogSafe.text(entryKey) + "': " + key + " is not enforced yet");
                    continue;
                    }
                if (ENTRY_KEYS.contains(key) || key.startsWith("X-") || key.startsWith("$"))
                    { continue; }
                // a key containing SECRET (IS_SECRET, SECRET_KEY) is meant as SECRET; ignoring it would leave the value
                // unprotected, so it counts as a typo even beyond the edit distance
                String meant = key.contains("SECRET") ? "SECRET" : closestKnownKey(key);
                if (NOT_PARSED_KEYS.contains(key))
                    {
                    String reason = "SENSITIVE".equals(key) ? "not enforced yet" : "not supported";
                    unenforcedFlagProblems.add("'" + LogSafe.text(entryKey) + "': " + LogSafe.text(rawKey) + " is not a schema property (" + reason + ")");
                    }
                else if (meant != null)
                    {
                    unenforcedFlagProblems.add("'" + LogSafe.text(entryKey) + "': unknown key " + LogSafe.text(rawKey) + " (did you mean " + meant + "?)");
                    }
                else if (logger != null)
                    {
                    logger.warn("schema entry '" + LogSafe.text(entryKey) + "': unknown key " + LogSafe.text(rawKey)
                            + " ignored (from a newer schema format? prefix own annotations with x-)");
                    }
                }
            }

        /** @return the known key within edit distance 1 (keys up to 4 characters) or 2, or null. */
        static String closestKnownKey(String key)
            {
            int limit = (key.length() <= 4) ? 1 : 2;
            for (String known : ENTRY_KEYS)
                {
                if (editDistance(key, known, limit) <= limit)
                    { return known; }
                }
            return null;
            }

        /** Levenshtein distance with adjacent transpositions, stopping early above the limit. */
        static int editDistance(String a, String b, int limit)
            {
            if (Math.abs(a.length() - b.length()) > limit)
                { return limit + 1; }
            int[][] d = new int[a.length() + 1][b.length() + 1];
            for (int i = 0; i <= a.length(); i++) d[i][0] = i;
            for (int j = 0; j <= b.length(); j++) d[0][j] = j;
            for (int i = 1; i <= a.length(); i++)
                {
                for (int j = 1; j <= b.length(); j++)
                    {
                    int cost = (a.charAt(i - 1) == b.charAt(j - 1)) ? 0 : 1;
                    d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
                    if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1))
                        { d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1); }
                    }
                }
            return d[a.length()][b.length()];
            }

        /**
         * the schema file format edition (MLIB-135): an integer, absent = 1. A reader refuses an edition it does not
         * know, since a newer edition may change what properties mean; anything else would load it half-understood.
         * An edition that is not a positive integer is refused as well.
         */
        private void checkEdition(String schemaName, Object edition, boolean present)
            {
            if (!present)
                { return; }
            String which = schemaName.isEmpty() ? "the schema" : "schema '" + LogSafe.text(schemaName) + "'";
            long value;
            Long integral = integralValue(edition);
            if (integral != null)
                { value = integral; }
            else if (edition instanceof BigInteger)
                { value = Long.MAX_VALUE; } // beyond any edition this reader knows
            else
                {
                editionProblems.add(which + ": EDITION must be a positive integer, not " + LogSafe.text(String.valueOf(edition)));
                return;
                }
            if (value < 1)
                {
                editionProblems.add(which + ": EDITION must be a positive integer, not " + value);
                }
            else if (value > SUPPORTED_EDITION)
                {
                editionProblems.add(which + " has EDITION " + LogSafe.text(String.valueOf(edition))
                        + ", this mConfig reads schema files up to EDITION " + SUPPORTED_EDITION + "; a newer mConfig is needed");
                }
            }

        /** @return one line per schema with an EDITION this reader refuses; empty if none. */
        List<String> getEditionProblems()
            {
            return editionProblems;
            }

        /** @return one line per entry using FLAGS values that are not enforced; empty if none. */
        List<String> getUnenforcedFlagProblems()
            {
            return unenforcedFlagProblems;
            }

        /** @return one line per entry using a property that is not enforced yet; empty if none. */
        List<String> getUnenforcedPropertyProblems()
            {
            return unenforcedPropertyProblems;
            }

        /** @return one line per entry without KEY; empty if none. */
        List<String> getMissingKeyProblems()
            {
            return missingKeyProblems;
            }

        @Override
        public void consumeObjectEntryStart(int line, int column, int level, String key)
            {
            currentKey = key;
            }

        @Override
        public void consumeObjectEntryEnd(int line, int column, int level)
            {
            currentKey = null; 
            }

        @Override
        public void consumeArrayStart(int line, int column, int level)
            {
            String key = currentKey != null ? currentKey : "";
            keyStack.push(key);
            ParsingScope parentScope = scopeStack.peek();
            if (parentScope == ParsingScope.ROOT)
                {
                scopeStack.push(ParsingScope.SCHEMA_LIST); // Could be Format 1 or 3
                }
            else if (parentScope == ParsingScope.SCHEMA && "entries".equalsIgnoreCase(currentKey))
                {
                scopeStack.push(ParsingScope.ENTRY_LIST);
                }
            else
                {
                scopeStack.push(ParsingScope.NESTED_ARRAY);
                }
            currentArrayData = new ArrayList<>();
            arrayStack.push(currentArrayData);
            }

        @Override
        public void consumeArrayEnd(int line, int column, int level)
            {
            scopeStack.pop();
            String arrKey = keyStack.pop();
            List<Object> data = arrayStack.pop();
            currentArrayData = arrayStack.peek();

            if (scopeStack.peek() == ParsingScope.NESTED_ARRAY)
                {
                // a list inside a value list: it belongs to the outer list
                if (currentArrayData != null) currentArrayData.add(data);
                }
            else if (currentObjectData != null && !arrKey.isEmpty())
                {
                currentObjectData.put(arrKey, data);
                }
            }

        @Override
        public void consumeString(int line, int column, int level, String string)
            {
            addValue(string);
            }

        @Override
        public void consumeTrue(int line, int column, int level)
            {
            addValue(Boolean.TRUE);
            }

        @Override
        public void consumeFalse(int line, int column, int level)
            {
            addValue(Boolean.FALSE);
            }

        private void addValue(Object value)
            {
            ParsingScope scope = scopeStack.peek();
            if (scope == ParsingScope.SCHEMA_LIST || scope == ParsingScope.ENTRY_LIST || scope == ParsingScope.NESTED_ARRAY)
                {
                if (currentArrayData != null) currentArrayData.add(value);
                }
            else if (currentObjectData != null && currentKey != null)
                {
                currentObjectData.put(currentKey, value);
                }
            }

        @Override
        public void consumeNumberInteger(int line, int column, int level, int i)
            {
            addValue(i);
            }

        @Override
        public void consumeNumberLong(int line, int column, int level, long l)
            {
            addValue(l);
            }

        @Override
        public void consumeNumberDouble(int line, int column, int level, double v)
            {
            addValue(v);
            }

        @Override
        public void consumeNumberBigInteger(int line, int column, int level, BigInteger bigInteger)
            {
            addValue(bigInteger);
            }

        @Override
        public void consumeNumberBigDecimal(int line, int column, int level, BigDecimal bigDecimal)
            {
            addValue(bigDecimal);
            }
    }
}
