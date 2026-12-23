package org.metabit.platform.support.config.schema.impl.ext;

import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.schema.ConfigSchemaEntry;
import org.metabit.platform.support.config.schema.NullConfigEntrySpecification;
import org.metabit.platform.support.config.schema.ValidationResult;
import org.metabit.platform.support.config.spi.LogSafe;

import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.interfaces.DefaultsSink;
import org.metabit.platform.support.config.interfaces.ConfigEntrySpecification;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;

import java.util.*;

/**
 * Current implementation uses, for code simplicity, the approach to check every value in its String representation.
 * This may be replaced by a more efficient, yet complex, implementation which uses different types.
 *
 * 
 * @version $Id: $Id
 */
public class ConfigSchemaImpl implements ConfigSchema
{
    private final Map<String, ConfigSchemaEntry> lut;

    private       String                     version;
    private final SchemaDefaultConfigStorage schemaDefaultConfigSource;
    private final String                     name; // of the configuration; names the location of the defaults

    public ConfigSchemaImpl()
        {
        this("schema");
        }

    /**
     * @param name name of the configuration this schema is for; shown as the location of its defaults
     * @since 0.9.1
     */
    public ConfigSchemaImpl(String name)
        {
        this.lut = new HashMap<>();
        this.schemaDefaultConfigSource = new SchemaDefaultConfigStorage();
        this.name = (name == null || name.isEmpty()) ? "schema" : name;
        }


    /**
     * warn about each DEFAULT that does not pass its own entry's check: it is not used, so the key needs a
     * configured value (since 0.9.1; refusing such a schema is planned for 0.9.10).
     *
     * @param logger     where to warn
     * @param schemaName the name the schema was loaded under; may be empty for a schema file in array form
     */
    void warnAboutInvalidDefaults(ConfigLoggingInterface logger, String schemaName)
        {
        String which = (schemaName == null || schemaName.isEmpty()) ? "a schema" : "schema \""+LogSafe.text(schemaName)+"\"";
        Map<String, ConfigSchemaEntry> sorted = new TreeMap<>(Comparator.nullsFirst(Comparator.<String>naturalOrder())); // an entry without KEY has none
        sorted.putAll(lut);
        for (Map.Entry<String, ConfigSchemaEntry> entry : sorted.entrySet())
            {
            if (!entry.getValue().hasValidDefault())
                {
                logger.warn(which+": the DEFAULT of key \""+LogSafe.text(entry.getKey())
                        +"\" does not match its TYPE or PATTERN; it is not used, the key needs a configured value.");
                }
            }
        }


    /**
     * parse inputs to ConfigSchemas
     *
     * @param jsonFormattedConfigSchema input to be parsed
     * @param ctx                       context to be parsed in
     * @return parsing result
     * @throws org.metabit.platform.support.config.ConfigCheckedException if the input is not in a valid config schema format.
     */
    public static Map<String, ConfigSchema> fromJSON(final String jsonFormattedConfigSchema, ConfigFactoryContext ctx)
            throws ConfigCheckedException
        {
        return JsonConfigSchemaParser.parseJSON(jsonFormattedConfigSchema, ctx);
        }

    /**
     * create a ConfigSchema from prepared ConfigSchemaEntry instances.
     *
     * @param entries entries to combine
     * @return the config schema
     * @throws org.metabit.platform.support.config.ConfigCheckedException if one of the parameter is invalid
     */
    public static ConfigSchema fromEntries(Set<ConfigSchemaEntry> entries)
            throws ConfigCheckedException
        {
        ConfigSchema ct = new ConfigSchemaImpl();
        for (ConfigSchemaEntry entry : entries)
            {
            ct.addSchemaEntry(entry);
            }
        return ct;
        }


    // cli = new ConfigSchemeDefaultLayer(settings);
    /** {@inheritDoc} */
    public void transferDefaults(DefaultsSink defaultLayer)
        {
        // a stable, readable handle: the configuration's name (was the storage object, printed as a hash code).
        // A schema file in array form does not name its configuration; the defaults layer it fills does.
        Object sinkHandle = (defaultLayer.getLocation() != null) ? defaultLayer.getLocation().getHandle() : null;
        String configName = (sinkHandle instanceof String && !((String) sinkHandle).isEmpty()) ? (String) sinkHandle : name;
        ConfigStorageLocation defaultLayerSchemaLocation = ConfigStorageLocations.of(ConfigScope.PRODUCT, schemaDefaultConfigSource, null, configName);
        for (Map.Entry<String, ConfigSchemaEntry> entry : lut.entrySet())
            {
            String key = entry.getKey();
            ConfigSchemaEntry cse = entry.getValue();
            if (cse.getDefault() == null) continue;
            // typed as declared (since 0.9.1); a default failing its own check stays text, is rejected on read and
            // reported by validate(); init() warned about it
            defaultLayer.putEntry(key, cse.createDefaultEntry(defaultLayerSchemaLocation));
            }
        return;
        }

    /** {@inheritDoc} */
    @Override
    public Set<String> getEntryKeys()
        {
        return Collections.unmodifiableSet(lut.keySet());
        }

    @Override
    public ConfigEntrySpecification getSpecification(String fullKey)
        {
        ConfigSchemaEntry entry = lut.get(fullKey);
        return (entry != null) ? entry : NullConfigEntrySpecification.INSTANCE;
        }


    /** {@inheritDoc} */
    @Override
    public boolean checkConfigEntryValidity(final String fullKey, final ConfigEntry entry)
        {
        return validateConfigEntry(fullKey, entry).isValid();
        }

    /** {@inheritDoc} */
    @Override
    public ValidationResult validateConfigEntry(final String fullKey, final ConfigEntry entry)
        {
        ConfigSchemaEntry matchingSchemaEntry = lut.get(fullKey);
        if (matchingSchemaEntry != null)
            {
            return matchingSchemaEntry.validate(entry);
            }
        // a key the schema does not declare passes; SCHEMA_STRICT_MODE is applied by the configuration
        return ValidationResult.VALID;
        }

    @Override
    public void addSchemaEntry(final String format1)
        {
        throw new UnsupportedOperationException("Condensed string format support removed. Use JSON or programmatic addSchemaEntry.");
        }


    /** {@inheritDoc} */
    @Override
    public void addSchemaEntry(final String fullKey, ConfigEntryType type, final String validitySchema, final Object defaultValue, final String description, EnumSet<ConfigEntry.ConfigEntryFlags> flags, EnumSet<ConfigScope> scopes)
            throws ConfigCheckedException
        {
        // 1. check fullKey for validity.
        if (fullKey == null || fullKey.isEmpty())
            {
            throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.KEY_FORMAT_INVALID);
            }

        // 2. create minimal entry
        ConfigSchemaEntry tmp = new ConfigSchemaEntry(fullKey, type);

        if (validitySchema != null && !validitySchema.isEmpty())
            {
            // depending on type, parse validity schema and set in entry.
            switch (type)
                {
                case ENUM:
                case ENUM_SET:
                case STRING:
                case MULTIPLE_STRINGS:
                    tmp.setValidationPattern(validitySchema);
                    break;
                case NUMBER:
                    tmp.setValidationPattern(validitySchema);
                    break;
                case BOOLEAN:
                case BYTES:
                default:
                    break;
                }
            }

        if (defaultValue != null)
            {
            String stringDefault;
            switch (type)
                {
                case ENUM:
                case STRING:
                    if (!(defaultValue instanceof String))
                        { throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.OBJECT_CLASS_MISMATCHING_WITH_TYPE); }
                    stringDefault = (String) defaultValue;
                    break;
                case BOOLEAN:
                    if (!(defaultValue instanceof Boolean))
                        { throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.OBJECT_CLASS_MISMATCHING_WITH_TYPE); }
                    stringDefault = defaultValue.toString();
                    break;
                case NUMBER:
                    if (!(defaultValue instanceof Number))
                        { throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.OBJECT_CLASS_MISMATCHING_WITH_TYPE); }
                    stringDefault = defaultValue.toString();
                    break;
                case BYTES:
                    if (defaultValue instanceof byte[])
                        {
                        byte[] value = (byte[]) defaultValue;
                        stringDefault = "base64:"+Base64.getEncoder().encodeToString(value);
                        }
                    else
                        { throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.OBJECT_CLASS_MISMATCHING_WITH_TYPE); }
                    break;
                case ENUM_SET:
                case MULTIPLE_STRINGS:
                    if (defaultValue instanceof List)
                        {
                        // simplistic implementation for now
                        stringDefault = defaultValue.toString();
                        }
                    else
                        { throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.OBJECT_CLASS_MISMATCHING_WITH_TYPE); }
                    break;
                default:
                    stringDefault = defaultValue.toString();
                }
            tmp.setDefault(stringDefault);
            }

        if (description != null)
            {
            tmp.setDescription(description);
            }
        if (flags != null)
            tmp.setFlags(flags);
        if (scopes != null)
            tmp.setScopes(scopes);
        lut.put(fullKey, tmp);
        return;
        }

    /** {@inheritDoc} */
    @Override
    public void addSchemaEntry(ConfigSchemaEntry entry)
        {
        if (entry.hasUnknownMandatoryFeatures())
            {
            throw new ConfigException(ConfigException.ConfigExceptionReason.UNKNOWN_MANDATORY_FEATURE, entry.getKey());
            }
        lut.put(entry.getKey(), entry);
        }

    @Override
    public String getVersion()
        {
        return version;
        }

    public void setVersion(String version)
        {
        this.version = version;
        }

    @Override
    public boolean isCompatible(String version)
        {
        if (this.version == null || version == null) return true;
        try {
            String[] v1 = this.version.split("\\.");
            String[] v2 = version.split("\\.");
            return v1[0].equals(v2[0]); // Simple major version compatibility
        } catch (Exception e) {
            return true;
        }
        }

    @Override
    public String toJSON(String name, boolean filterHidden, boolean sanitizeSecrets)
        {
        return JsonConfigSchemaParser.generateJson(this, name, filterHidden, sanitizeSecrets);
        }

}
