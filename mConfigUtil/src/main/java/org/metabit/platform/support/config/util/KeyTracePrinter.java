package org.metabit.platform.support.config.util;

import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigEntry;
import org.metabit.platform.support.config.ConfigEntryType;
import org.metabit.platform.support.config.ConfigLocation;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.Configuration;
import org.metabit.platform.support.config.interfaces.ConfigEntrySpecification;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.schema.NullConfigEntrySpecification;
import org.metabit.platform.support.config.schema.ValidationResult;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.spi.SecretRedaction;

import java.net.URI;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

/**
 * renders {@link Configuration#getEntryTrace(String)} for people: every entry for one key, highest priority first,
 * with scope, value and where it is stored; the entry in use, rejected values and the schema default marked.
 * Confidential values ({@link SecretRedaction#isConfidential(ConfigEntry)}) are shown as {@code [REDACTED]}; where
 * they are stored is always shown. Values, locations and URIs come from outside the program and are escaped with
 * {@link LogSafe#text(Object)}.
 */
final class KeyTracePrinter
{
    /**
     * storage IDs of the layers holding schema defaults: the schema module's {@code SchemaDefaultConfigStorage},
     * and core's {@code DefaultLayerStorage}
     */
    private static final java.util.Set<String> SCHEMA_DEFAULTS_STORAGE_IDS = java.util.Collections.unmodifiableSet(
            new java.util.HashSet<>(java.util.Arrays.asList("schema-defaults", "defaults")));

    private KeyTracePrinter() { }

    static String render(final Configuration cfg, final String fullKey)
        {
        String key = fullKey.trim();
        List<ConfigEntry> trace;
        boolean complete = true;
        try
            { trace = cfg.getEntryTrace(key); }
        catch (UnsupportedOperationException e)
            {
            // an implementation that cannot trace: show what it can tell, and say so
            complete = false;
            ConfigEntry winner = cfg.getConfigEntryFromFullKey(key, EnumSet.allOf(ConfigScope.class));
            trace = (winner == null) ? Collections.emptyList() : Collections.singletonList(winner);
            }

        StringBuilder sb = new StringBuilder();
        sb.append("Key \"").append(LogSafe.text(key)).append("\" in configuration \"").append(LogSafe.text(cfg.getConfigName())).append('"');
        ConfigEntryType schemaType = schemaTypeOf(cfg, trace.isEmpty() ? key : trace.get(0).getKey());
        sb.append((schemaType == null) ? ", not in the schema" : ", schema type "+schemaType);
        if (trace.isEmpty())
            {
            sb.append(": not set in any layer").append(System.lineSeparator());
            return sb.toString();
            }
        sb.append(complete ? ": highest priority first" : ": the value in use only; full trace not supported by this implementation")
                .append(System.lineSeparator());

        boolean winnerFound = false;
        int number = 0;
        for (ConfigEntry entry : trace)
            {
            number++;
            ValidationResult result = entry.getValidationResult();
            sb.append(String.format("%3d. %-12s %s  %s", number, scopeOf(entry), valueOf(entry), whereOf(entry)));
            if (isSchemaDefault(entry))
                { sb.append("  (schema default)"); }
            if (!result.isValid())
                {
                sb.append("  rejected: ").append(result.getReason());
                if (result.getRule() != null)
                    { sb.append(' ').append(LogSafe.text(result.getRule())); }
                }
            else if (!winnerFound)
                {
                winnerFound = true;
                sb.append("  <- in use");
                }
            sb.append(System.lineSeparator());
            }
        return sb.toString();
        }

    /** @return the type the schema declares for the key; null if the schema does not know the key */
    private static ConfigEntryType schemaTypeOf(final Configuration cfg, final String key)
        {
        ConfigSchema schema = cfg.getConfigSchema();
        if (schema == null)
            { return null; }
        ConfigEntrySpecification specification = schema.getSpecification(key);
        if ((specification == null) || (specification instanceof NullConfigEntrySpecification))
            { return null; }
        return specification.getType();
        }

    private static String scopeOf(final ConfigEntry entry)
        {
        ConfigScope scope = entry.getScope();
        return (scope == null) ? "-" : scope.name();
        }

    private static String valueOf(final ConfigEntry entry)
        {
        if (SecretRedaction.isConfidential(entry))
            { return SecretRedaction.REDACTED; }
        try
            {
            String value = entry.getValueAsString();
            return (value == null) ? "(null)" : "\""+LogSafe.text(value)+"\"";
            }
        catch (ConfigCheckedException e)
            { return "(not readable as text)"; }
        }

    private static String whereOf(final ConfigEntry entry)
        {
        ConfigLocation location = entry.getLocation();
        if (location == null)
            { return "(no location: set in code)"; }
        URI uri = null;
        try
            { uri = entry.getURI(); }
        catch (RuntimeException ignored)
            { /* a storage that cannot name a URI: the location string below */ }
        return LogSafe.text((uri != null) ? uri.toString() : location.toLocationString());
        }

    private static boolean isSchemaDefault(final ConfigEntry entry)
        {
        ConfigLocation location = entry.getLocation();
        return (location instanceof ConfigStorageLocation)
                && (((ConfigStorageLocation) location).getStorage() != null)
                && SCHEMA_DEFAULTS_STORAGE_IDS.contains(((ConfigStorageLocation) location).getStorage().getProviderID());
        }
}
//___EOF___
