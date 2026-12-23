package org.metabit.platform.support.config.schema;

import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.spi.BooleanLiterals;
import org.metabit.platform.support.config.spi.ConfigEntryMetadata;
import org.metabit.platform.support.config.spi.GenericConfigEntryLeaf;
import org.metabit.platform.support.config.interfaces.ConfigEntrySpecification;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.schema.impl.*;

import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.regex.Pattern;

/**
 * <p>ConfigSchemaEntry class.</p>
 *
 * @version $Id: $Id
 */
public class ConfigSchemaEntry implements ConfigEntrySpecification
{
    public  ConfigEntryType                                                   type;   // from enum
    public  String                                                            key; // the name/key this is referenced by
    public  String                                                            description;
    private Map<String, String>                                               descriptions;
    public  EnumSet<ConfigEntry.ConfigEntryFlags>                             flags;
    public  Pattern                                                           validationPattern;
    public  String                                                            defaultValue;
    private EnumSet<ConfigScope>                                              scopes;
    private boolean                                                           isSecret                    = false; // contains sensitive data
    private boolean                                                           isHidden                    = false; // hidden from documentation
    private boolean                                                           hasUnknownMandatoryFeatures = false;
    private int                                                               minArity                    = -1; // -1 means use default from isMandatory()
    private int                                                               maxArity                    = 0;  // 0 means use default from type
    private ConfigScope                                                       writeScope;
    private RangeValidator                                                    rangeValidator;
    private EnumValidator                                                     enumValidator;
    private String                                                            enumPattern;
    private FilePathValidator                                                 filePathValidator;
    private TemporalValidator                                                 temporalValidator;
    private Map<String, Object>                                               temporalValidationFlags;
    private Map<String, Object>                                               pathValidationFlags;
    private EmailValidator                                                    emailValidator;
    private DurationValidator                                                 durationValidator;
    private SizeValidator                                                     sizeValidator;
    private String                                                            patternText; // PATTERN as written in the schema, for reports
    private InvalidValueHandling                                              onInvalid; // ON_INVALID; null = not set

    /**
     * <p>Constructor for ConfigSchemaEntry.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param type    a {@link org.metabit.platform.support.config.ConfigEntryType} object
     */
    public ConfigSchemaEntry(String fullKey, ConfigEntryType type)
        {
        this.type = type;
        this.key = fullKey;
        this.flags = EnumSet.noneOf(ConfigEntry.ConfigEntryFlags.class);
        this.scopes = EnumSet.allOf(ConfigScope.class);
        this.description = "";
        this.validationPattern = null;
        this.defaultValue = null;
        }


    public ConfigSchemaEntry()
        {
        this.flags = EnumSet.noneOf(ConfigEntry.ConfigEntryFlags.class);
        this.scopes = EnumSet.allOf(ConfigScope.class);
        this.description = "";
        } // internal use only, by the scheme parsers


    /**
     * <p>setDefault.</p>
     *
     * @param defaultStringValue a {@link java.lang.String} object
     * @return a {@link ConfigSchemaEntry} object
     *
     * @throws org.metabit.platform.support.config.ConfigCheckedException if any.
     */
    public ConfigSchemaEntry setDefault(String defaultStringValue)
            throws ConfigCheckedException
        {
        if (defaultStringValue == null)
            {
            this.defaultValue = null;
            }
        else
            {
            if (validationPattern != null)
                {
                if (!validationPattern.matcher(defaultStringValue).matches())
                    {
                    throw new ConfigException(ConfigException.ConfigExceptionReason.DEFAULT_VALIDATOR_MISMATCH);
                    }
                }
            // Pattern already validated above
            this.defaultValue = defaultStringValue;
            }
        return this;
        }

    /**
     * <p>validateEntry.</p>
     *
     * @param entry a {@link org.metabit.platform.support.config.ConfigEntry} object
     * @return true if the entry passes; see {@link #validate(ConfigEntry)} for the reason when it does not.
     */
    public boolean validateEntry(final ConfigEntry entry)
        {
        return validate(entry).isValid();
        }

    /**
     * validate an entry against this schema entry, with the reason if it fails.
     *
     * @param entry the entry to check
     * @return {@link ValidationResult#VALID}, or the reason and the rule the value broke. The value is never part of it.
     * @since 0.9.0
     */
    @Override
    public ValidationResult validate(final ConfigEntry entry)
        {
        if (entry == null) return ValidationResult.invalid(ValidationResult.Reason.NO_ENTRY, null);
        // an entry without TYPE declares STRING (since 0.9.1; before, its check failed with a NullPointerException)
        final ConfigEntryType type = (this.type != null) ? this.type : ConfigEntryType.STRING;
        final ValidationResult typeMismatch = ValidationResult.invalid(ValidationResult.Reason.TYPE, type.name());
        // the storage's type: an entry seen through this schema reports the schema's type (getType(), since 0.9.1)
        final ConfigEntryType stored = entry.getStorageType();
        if (type != stored)
            {
            // Flat configuration sources (such as .properties or environment variables) produce
            // STRING entries. Allow string-encoded entries to be coerced and validated against
            // the schema's declared target type.
            if (stored != ConfigEntryType.STRING) return typeMismatch;
            }

        // Arity validation for list types
        if (type == ConfigEntryType.MULTIPLE_STRINGS || type == ConfigEntryType.ENUM_SET)
            {
            int min = getMinArity();
            int max = getMaxArity();
            String arityRule = min+".."+((max == -1) ? "*" : String.valueOf(max));
            try
                {
                java.util.List<String> list = entry.getValueAsStringList();
                int size = (list == null) ? 0 : list.size();
                if (size < min) return ValidationResult.invalid(ValidationResult.Reason.ARITY, arityRule);
                if (max != -1 && size > max) return ValidationResult.invalid(ValidationResult.Reason.ARITY, arityRule);
                }
            catch (ConfigCheckedException e)
                {
                return typeMismatch;
                }
            }

        // Basic type validation
        try
            {
            switch (type)
                {
                case NUMBER:
                    entry.getValueAsBigDecimal(); // Just check if it's a valid number
                    break;
                case BOOLEAN:
                    if (stored == ConfigEntryType.STRING)
                        {
                        // Boolean.valueOf() maps any non-"true" string to false; require an actual boolean literal.
                        if (!BooleanLiterals.isBoolean(entry.getValueAsString())) return typeMismatch;
                        }
                    else
                        {
                        entry.getValueAsBoolean();
                        }
                    break;
                case ENUM_SET:
                    entry.getValueAsStringList();
                    break;
                case ENUM:
                case STRING:
                case URI:
                case FILEPATH:
                case DATE:
                case TIME:
                case DATETIME:
                    entry.getValueAsString();
                    break;
                default:
                    break;
                }
            }
        catch (ConfigCheckedException|IllegalArgumentException ex)
            {
            return typeMismatch;
            }

        if (type == ConfigEntryType.URI)
            {
            try { entry.getValueAsURI(); }
            catch (ConfigCheckedException|IllegalArgumentException e) { return typeMismatch; }
            }
        else if (type == ConfigEntryType.FILEPATH)
            {
            try { entry.getValueAsPath(); }
            catch (ConfigCheckedException|IllegalArgumentException e) { return typeMismatch; }
            }
        else if (type == ConfigEntryType.DATE)
            {
            try { entry.getValueAsLocalDate(); }
            catch (ConfigCheckedException|DateTimeParseException e) { return typeMismatch; }
            }
        else if (type == ConfigEntryType.TIME)
            {
            try { entry.getValueAsLocalTime(); }
            catch (ConfigCheckedException|DateTimeParseException e) { return typeMismatch; }
            }
        else if (type == ConfigEntryType.DATETIME)
            {
            try { entry.getValueAsOffsetDateTime(); }
            catch (ConfigCheckedException|DateTimeParseException e)
                {
                try { entry.getValueAsLocalDateTime(); }
                catch (ConfigCheckedException|DateTimeParseException e2)
                    {
                    try { entry.getValueAsZonedDateTime(); }
                    catch (ConfigCheckedException|DateTimeParseException e3) { return typeMismatch; }
                    }
                }
            }
        else if (type == ConfigEntryType.DURATION)
            {
            try { entry.getValueAsDuration(); }
            catch (ConfigCheckedException|java.time.format.DateTimeParseException e) { return typeMismatch; }
            }

        if (rangeValidator != null)
            {
            if (!rangeValidator.validate(entry))
                {
                return (rangeValidator instanceof PortValidator)
                        ? ValidationResult.invalid(ValidationResult.Reason.FORMAT, "port")
                        : ValidationResult.invalid(ValidationResult.Reason.RANGE, patternText);
                }
            }

        if (enumValidator != null)
            {
            if (!enumValidator.validate(entry)) return ValidationResult.invalid(ValidationResult.Reason.ENUM, enumPattern);
            }

        if (filePathValidator != null)
            {
            if (!filePathValidator.validate(entry)) return ValidationResult.invalid(ValidationResult.Reason.PATH, String.valueOf(pathValidationFlags));
            }

        if (temporalValidator != null)
            {
            if (!temporalValidator.validate(entry)) return ValidationResult.invalid(ValidationResult.Reason.TEMPORAL, String.valueOf(temporalValidationFlags));
            }

        if (emailValidator != null)
            {
            if (!emailValidator.validate(entry)) return ValidationResult.invalid(ValidationResult.Reason.FORMAT, "email");
            }
        if (durationValidator != null)
            {
            if (!durationValidator.validate(entry)) return ValidationResult.invalid(ValidationResult.Reason.FORMAT, "duration");
            }
        if (sizeValidator != null)
            {
            if (!sizeValidator.validate(entry)) return ValidationResult.invalid(ValidationResult.Reason.FORMAT, "size");
            }

        if (validationPattern != null)
            {
            try
                {
                if (!validationPattern.matcher(entry.getValueAsString()).matches())
                    return ValidationResult.invalid(ValidationResult.Reason.PATTERN, validationPattern.pattern());
                }
            catch (ConfigCheckedException cex)
                {
                return typeMismatch;
                }
            }
        return ValidationResult.VALID;
        }

    /**
     * Checks whether the configuration entry is marked as hidden from
     * automatic documentation (e.g. commandline --help features)
     *
     * @return true if the configuration entry is hidden, false otherwise.
     */
    @Override
    public boolean isHidden()
        {
        return false;
        }


    /**
     * <p>Setter for the field <code>scopes</code>.</p>
     *
     * @param scopes a {@link java.util.EnumSet} object
     */
    public void setScopes(EnumSet<ConfigScope> scopes) { this.scopes = scopes; }

    /** {@inheritDoc} */
    @Override
    public String toString() { return key+":"+type; }

    /**
     * <p>Getter for the field <code>key</code>.</p>
     *
     * @return a {@link java.lang.String} object
     */
    public String getKey() { return key; }

    /**
     * <p>Getter for the field <code>type</code>.</p>
     *
     * @return a {@link org.metabit.platform.support.config.ConfigEntryType} object
     */
    public ConfigEntryType getType() { return type; }

    /**
     * <p>Getter for the field <code>scopes</code>.</p>
     *
     * @return a {@link java.util.EnumSet} object
     */
    public EnumSet<ConfigScope> getScopes() { return scopes; }

    /**
     * <p>getDefault.</p>
     *
     * @return a {@link java.lang.String} object
     */
    public String getDefault() { return defaultValue; }

    /**
     * <p>Getter for the field <code>flags</code>.</p>
     *
     * @return a {@link java.util.EnumSet} object
     */
    public EnumSet<ConfigEntry.ConfigEntryFlags> getFlags() { return flags; }

    /**
     * <p>Getter for the field <code>description</code>.</p>
     *
     * @return a {@link java.lang.String} object
     */
    public String getDescription() { return description; }

    @Override
    public String getDescription(Locale locale)
        {
        if (descriptions != null && locale != null)
            {
            String localized = descriptions.get(locale.getLanguage());
            if (localized != null) return localized;
            }

        if (description == null || description.isEmpty()) return description;
        try
            {
            // We search for messages.properties in standard locations
            // This is a simplified lookup for now.
            ResourceBundle bundle = ResourceBundle.getBundle(".config.messages", locale);
            if (bundle.containsKey(description))
                {
                return bundle.getString(description);
                }
            }
        catch (Exception e)
            {
            // Fallback to plain string if no bundle found or error
            }
        return description;
        }

    /**
     * <p>Getter for the field <code>validationPattern</code>.</p>
     *
     * @return a {@link java.lang.String} object
     */
    public String getValidationPattern() { return (validationPattern != null) ? this.validationPattern.pattern() : null; }

    /**
     * <p>Setter for the field <code>description</code>.</p>
     *
     * @param description a {@link java.lang.String} object
     * @return a {@link ConfigSchemaEntry} object
     */
    public ConfigSchemaEntry setDescription(final String description)
        {
        this.description = (description != null) ? description : "";
        return this;
        }

    /**
     * <p>Set description for a specific language.</p>
     *
     * @param lang language code (e.g. "en", "de")
     * @param text description text
     * @return this entry
     */
    public ConfigSchemaEntry setDescription(String lang, String text)
        {
        if (descriptions == null)
            {
            descriptions = new HashMap<>();
            }
        descriptions.put(lang, text);
        return this;
        }

    /**
     * <p>Set multiple localized descriptions at once.</p>
     *
     * @param descriptions map of language codes to description texts
     * @return this entry
     */
    public ConfigSchemaEntry setDescriptions(Map<String, String> descriptions)
        {
        this.descriptions = descriptions;
        return this;
        }

    /**
     * <p>Setter for the field <code>flags</code>.</p>
     *
     * @param flags a {@link java.util.EnumSet} object
     * @return a {@link ConfigSchemaEntry} object
     */
    public ConfigSchemaEntry setFlags(EnumSet<ConfigEntry.ConfigEntryFlags> flags)
        {
        if (flags != null) { this.flags = flags; }
        else { this.flags = EnumSet.noneOf(ConfigEntry.ConfigEntryFlags.class); }
        return this;
        }

    /**
     * <p>setValidator.</p>
     *
     * @param validator a {@link java.util.regex.Pattern} object
     * @return a {@link ConfigSchemaEntry} object
     */
    public ConfigSchemaEntry setValidator(final Pattern validator)
        {
        if (validator != null)
            {
            this.validationPattern = validator;
            this.patternText = validator.pattern();
            }
        return this;
        }

    /**
     * Set a validation pattern string (range, enum, or regex).
     *
     * @param pattern pattern string
     * @return this entry
     */
    public ConfigSchemaEntry setValidationPattern(String pattern)
        {
        if (pattern == null || pattern.isEmpty()) return this;

        String p = pattern.trim();
        this.patternText = pattern;
        if (p.equals("email") && (type == ConfigEntryType.STRING || type == ConfigEntryType.MULTIPLE_STRINGS))
            {
            this.emailValidator = new EmailValidator();
            return this;
            }
        if (p.equals("size") && type == ConfigEntryType.NUMBER)
            {
            this.sizeValidator = new SizeValidator();
            return this;
            }
        if (p.equals("duration") && type == ConfigEntryType.DURATION)
            {
            this.durationValidator = new DurationValidator();
            return this;
            }
        if (p.equals("port") && type == ConfigEntryType.NUMBER)
            {
            this.rangeValidator = new PortValidator();
            return this;
            }

        if (type == ConfigEntryType.NUMBER)
            {
            RangeValidator rv = new RangeValidator(pattern);
            if (rv.isValid())
                {
                this.rangeValidator = rv;
                return this;
                }
            }
        else if (type == ConfigEntryType.ENUM || type == ConfigEntryType.ENUM_SET)
            {
            this.enumPattern = pattern;
            this.enumValidator = new EnumValidator(pattern, type == ConfigEntryType.ENUM_SET);
            return this;
            }
        else if (type == ConfigEntryType.DATE || type == ConfigEntryType.TIME || type == ConfigEntryType.DATETIME)
            {
            // For simple string pattern, treat as regex for now. 
            // Advanced flags are handled via setTemporalValidationFlags.
            }

        // Default to regex if not a range/enum or for other types
        this.validationPattern = Pattern.compile(pattern, Pattern.UNICODE_CHARACTER_CLASS);
        return this;
        }

    @Override
    public String getValueLimitations()
        {
        if (type == ConfigEntryType.ENUM || type == ConfigEntryType.ENUM_SET)
            {
            return enumPattern;
            }
        return getValidationPattern();
        }

    @Override
    public ConfigEntry getDefaultEntry()
        {
        return createDefaultEntry(null);
        }

    /**
     * the default as an entry of the declared type (since 0.9.1): BOOLEAN as a Boolean, NUMBER as a BigDecimal,
     * BYTES as the bytes its text stands for (Base64, else hex); other types keep their text, read through the type's
     * conversion. A schema entry without TYPE gives STRING.
     * <p>
     * A default that does not pass this entry's own check stays text (STRING), as before 0.9.1: the schema check
     * rejects it on read like any configured value, and {@code validate()} reports it. See {@link #hasValidDefault()}.
     *
     * @param location the location the entry reports; may be null
     * @return the entry; null if there is no default
     * @since 0.9.1
     */
    public ConfigEntry createDefaultEntry(ConfigStorageLocation location)
        {
        if (defaultValue == null) return null;
        ConfigEntryMetadata meta = new ConfigEntryMetadata(location);
        meta.setSpecification(this);
        ConfigEntry text = new GenericConfigEntryLeaf(key, defaultValue, ConfigEntryType.STRING, meta);
        if (!validate(text).isValid())
            { return text; }
        ConfigEntryType declared = (type != null) ? type : ConfigEntryType.STRING;
        Object value;
        switch (declared)
            {
            case BOOLEAN:
                value = org.metabit.platform.support.config.impl.util.ConfigTypeConverter.toBoolean(defaultValue);
                break;
            case NUMBER:
                value = org.metabit.platform.support.config.impl.util.ConfigTypeConverter.toBigDecimal(defaultValue); // as the check read it
                break;
            case BYTES:
                value = org.metabit.platform.support.config.impl.util.ConfigIOUtil.decodeBinaryText(defaultValue);
                break;
            default:
                value = defaultValue; // lists, enums, dates, paths, ...: the type's conversion reads the text
                break;
            }
        return new GenericConfigEntryLeaf(key, value, declared, meta);
        }

    /**
     * @return true if there is no default, or the default passes this entry's own check (type, pattern, range, ...)
     * @since 0.9.1
     */
    public boolean hasValidDefault()
        {
        if (defaultValue == null) return true;
        ConfigEntryMetadata meta = new ConfigEntryMetadata(null);
        meta.setSpecification(this);
        return validate(new GenericConfigEntryLeaf(key, defaultValue, ConfigEntryType.STRING, meta)).isValid();
        }

    @Override
    public boolean isMandatory()
        {
        return flags.contains(ConfigEntry.ConfigEntryFlags.MANDATORY);
        }

    @Override
    public boolean isSecret()
        {
        return isSecret;
        }

    public ConfigSchemaEntry setSecret(boolean secret)
        {
        this.isSecret = secret;
        return this;
        }

    @Override
    public int getMinArity()
        {
        return (minArity == -1) ? ConfigEntrySpecification.super.getMinArity() : minArity;
        }

    public ConfigSchemaEntry setMinArity(int minArity)
        {
        this.minArity = minArity;
        return this;
        }

    @Override
    public int getMaxArity()
        {
        return (maxArity == 0) ? ConfigEntrySpecification.super.getMaxArity() : maxArity;
        }

    public ConfigSchemaEntry setMaxArity(int maxArity)
        {
        this.maxArity = maxArity;
        return this;
        }

    @Override
    public boolean hasUnknownMandatoryFeatures()
        {
        return hasUnknownMandatoryFeatures;
        }

    @Override
    public ConfigScope getWriteScope()
        {
        return writeScope;
        }

    public ConfigSchemaEntry setWriteScope(ConfigScope writeScope)
        {
        this.writeScope = writeScope;
        return this;
        }

    public void setHasUnknownMandatoryFeatures(boolean hasUnknownMandatoryFeatures)
        {
        this.hasUnknownMandatoryFeatures = hasUnknownMandatoryFeatures;
        }

    public void setPathValidationFlags(Map<String, Object> flags)
        {
        if (flags != null && !flags.isEmpty())
            {
            this.pathValidationFlags = flags;
            this.filePathValidator = new FilePathValidator(flags);
            }
        }

    public void setTemporalValidationFlags(Map<String, Object> flags)
        {
        if (flags != null && !flags.isEmpty())
            {
            this.temporalValidationFlags = flags;
            this.temporalValidator = new TemporalValidator(this.type, flags);
            }
        }

    public Map<String, Object> getTemporalValidationFlags()
        {
        return temporalValidationFlags;
        }

    public Map<String, Object> getPathValidationFlags()
        {
        return pathValidationFlags;
        }

    @Override
    public InvalidValueHandling getOnInvalid()
        {
        return onInvalid;
        }

    /**
     * set what happens when a configured value fails validation (schema key {@code ON_INVALID}).
     *
     * @param onInvalid the handling; null for "not set" (the global setting decides).
     * @return this entry
     * @since 0.9.0
     */
    public ConfigSchemaEntry setOnInvalid(InvalidValueHandling onInvalid)
        {
        this.onInvalid = onInvalid;
        return this;
        }

    public void setHidden(boolean hidden)
        {
        isHidden = hidden;
        }
}
//___EOF___
