package org.metabit.platform.support.config.tool;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.dataformat.toml.TomlMapper;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.Tag;
import org.yaml.snakeyaml.representer.Representer;
import org.metabit.platform.support.config.ConfigEntry;
import org.metabit.platform.support.config.ConfigEntryType;
import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.ConfigEventList;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.Configuration;
import org.metabit.platform.support.config.spi.SecretRedaction;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class OutputFormatter
{
    /** exit code: the command ran, but its result may be incomplete, as a search path could not be read. */
    static final int EXIT_INCOMPLETE = 3;

    private OutputFormatter() { }

    /**
     * the locations of search paths that could not be read for lack of access rights.
     *
     * @param events the events of the factory; may be null
     * @return their location strings, in order; empty if there were none
     */
    static java.util.Set<String> unreadableSearchPaths(ConfigEventList events)
        {
        java.util.Set<String> found = new java.util.LinkedHashSet<>();
        if (events == null) return found;
        for (ConfigEvent event : events)
            {
            if (event.getKind() != ConfigEvent.Kind.SKIPPED_PERMISSION_DENIED) continue;
            found.add((event.getLocation() != null) ? event.getLocation().toLocationString() : "(unknown location)");
            }
        return found;
        }

    /**
     * an unreadable search path makes any result incomplete: another user, such as the service itself, may see
     * other values. Say so on stderr, so machine-readable output on stdout stays intact.
     *
     * @param events     the events of the factory
     * @param format     the output format
     * @param showEvents true if the events were printed already (-E)
     * @param exitCode   the exit code the command would return otherwise
     * @return {@link #EXIT_INCOMPLETE} if a search path could not be read and the command succeeded otherwise;
     * the given exit code else
     */
    static int reportIncompleteness(ConfigEventList events, Main.OutputFormat format, boolean showEvents, int exitCode)
        {
        java.util.Set<String> unreadable = unreadableSearchPaths(events);
        if (unreadable.isEmpty()) return exitCode;
        if (!(showEvents && format == Main.OutputFormat.HUMAN)) // human -E output lists them already
            {
            for (String where : unreadable)
                { System.err.println("Warning: search path not readable (permission denied): "+where); }
            }
        System.err.println("Warning: the result may be incomplete; a process with other access rights may see different values.");
        return (exitCode == 0) ? EXIT_INCOMPLETE : exitCode;
        }

    static String toJson(Object data)
        {
        return toJson(data, false);
        }

    static String toJson(Object data, boolean whitesmiths)
        {
        ObjectMapper mapper = new ObjectMapper();
        try
            {
            if (whitesmiths)
                {
                return mapper.writer().with(new ModerateWhitesmithsPrettyPrinter()).writeValueAsString(data);
                }
            return mapper.writer().withDefaultPrettyPrinter().writeValueAsString(data);
            }
        catch (Exception e)
            {
            throw new IllegalStateException("Failed to serialize JSON output.", e);
            }
        }

    static String toYaml(Object data)
        {
        return toYaml(data, false);
        }

    /**
     * YAML output through SnakeYAML: block style, one document with an explicit start marker, long values kept on
     * one line. YAML has no braces, so the Whitesmiths flag has no effect here.
     *
     * @param data        the tree to write: maps, lists, strings, booleans, numbers; other values as their text
     * @param whitesmiths ignored for YAML
     * @return the YAML text
     */
    static String toYaml(Object data, boolean whitesmiths)
        {
        DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setExplicitStart(true);
        options.setWidth(Integer.MAX_VALUE);
        options.setSplitLines(false);
        try
            {
            return new Yaml(new PlainRepresenter(options), options).dump(plainTree(data));
            }
        catch (RuntimeException e)
            {
            throw new IllegalStateException("Failed to serialize YAML output.", e);
            }
        }

    /**
     * copy of an output tree with only the types YAML writes without tags: string keys, lists for any collection or
     * array, the text of enums and other objects. Numbers, booleans and null stay as they are.
     */
    private static Object plainTree(Object value)
        {
        if (value == null || value instanceof String || value instanceof Boolean || value instanceof Number)
            { return value; }
        if (value instanceof Map)
            {
            Map<String, Object> copy = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet())
                { copy.put(String.valueOf(entry.getKey()), plainTree(entry.getValue())); }
            return copy;
            }
        if (value instanceof Iterable)
            {
            List<Object> copy = new ArrayList<>();
            for (Object element : (Iterable<?>) value)
                { copy.add(plainTree(element)); }
            return copy;
            }
        if (value instanceof Object[])
            {
            List<Object> copy = new ArrayList<>();
            for (Object element : (Object[]) value)
                { copy.add(plainTree(element)); }
            return copy;
            }
        if (value instanceof Enum)
            { return ((Enum<?>) value).name(); }
        return value.toString();
        }

    /**
     * SnakeYAML writes every BigDecimal as a float with {@code toString()}: {@code 8080} would come out as
     * {@code !!float '8080'}, large values in exponent form. Here a BigDecimal without fraction is a YAML int, any
     * other a YAML float, both in plain notation.
     */
    private static final class PlainRepresenter extends Representer
        {
        PlainRepresenter(DumperOptions options)
            {
            super(options);
            this.representers.put(BigDecimal.class, data ->
                {
                BigDecimal number = (BigDecimal) data;
                return representScalar((number.scale() <= 0) ? Tag.INT : Tag.FLOAT, number.toPlainString());
                });
            }
        }

    static String toToml(Object data)
        {
        return toToml(data, false);
        }

    static String toToml(Object data, boolean whitesmiths)
        {
        ObjectMapper mapper = new TomlMapper();
        try
            {
            if (whitesmiths)
                {
                return mapper.writer().with(new ModerateWhitesmithsPrettyPrinter()).writeValueAsString(data);
                }
            return mapper.writer().withDefaultPrettyPrinter().writeValueAsString(data);
            }
        catch (Exception e)
            {
            throw new IllegalStateException("Failed to serialize TOML output.", e);
            }
        }

    /**
     * value of an entry for structured output (JSON, YAML, TOML, tree).
     * Secret values are replaced by the redaction marker, as a string in every format (MLIB-130).
     */
    static Object entryValue(ConfigEntry entry)
        {
        return entryValue(entry, false);
        }

    /**
     * @param reveal true only for an explicit, single-key request (get --reveal)
     */
    static Object entryValue(ConfigEntry entry, boolean reveal)
        {
        if (!reveal && SecretRedaction.isConfidential(entry))
            { return SecretRedaction.REDACTED; }
        ConfigEntryType type = entry.getType();
        switch (type)
            {
            case BOOLEAN:
                try
                    {
                    return entry.getValueAsBoolean();
                    }
                catch (Exception e)
                    {
                    return safeString(entry);
                    }
            case NUMBER:
                try
                    {
                    return entry.getValueAsBigDecimal();
                    }
                catch (Exception ignored)
                    {
                    return safeString(entry);
                    }
            case MULTIPLE_STRINGS:
                try
                    {
                    return new ArrayList<>(entry.getValueAsStringList());
                    }
                catch (Exception ignored)
                    {
                    return safeString(entry);
                    }
            case BYTES:
            case STRING:
            default:
                return safeString(entry);
            }
        }

    /**
     * value of an entry for line-oriented output (human, CSV, monitor, messages).
     * Secret values are replaced by the redaction marker (MLIB-130).
     */
    static String displayString(ConfigEntry entry)
        {
        return displayString(entry, false);
        }

    /**
     * @param reveal true only for an explicit, single-key request (get --reveal)
     */
    static String displayString(ConfigEntry entry, boolean reveal)
        {
        if (entry == null)
            { return null; }
        if (!reveal && SecretRedaction.isConfidential(entry))
            { return SecretRedaction.REDACTED; }
        return safeString(entry);
        }

    private static String safeString(ConfigEntry entry)
        {
        try
            {
            return entry.getValueAsString();
            }
        catch (Exception e)
            {
            return "";
            }
        }

    static void putNestedValue(Map<String, Object> root, String key, Object value)
        {
        if (key == null || key.isEmpty())
            {
            return;
            }
        String[] nodes = key.split("/");
        Map<String, Object> current = root;
        for (int i = 0; i < nodes.length-1; i++)
            {
            String node = nodes[i];
            Object next = current.get(node);
            if (!(next instanceof Map))
                {
                Map<String, Object> created = new LinkedHashMap<>();
                current.put(node, created);
                next = created;
                }
            current = (Map<String, Object>) next;
            }
        if (nodes.length > 0)
            {
            current.put(nodes[nodes.length-1], value);
            }
        }

    static Map<String, Object> newLinkedMap()
        {
        return new LinkedHashMap<>();
        }

    static List<Map<String, Object>> newLinkedList()
        {
        return new ArrayList<>();
        }

    static void reportEvents(ConfigEventList events, Main.OutputFormat format)
        {
        if (events == null || events.isEmpty()) return;

        if (format == Main.OutputFormat.HUMAN)
            {
            System.err.println();
            System.err.println("--- Configuration Events ---");
            for (ConfigEvent event : events)
                {
                String severity = "[" + event.getSeverity() + "]";
                String location = event.getLocation() != null ? " at " + event.getLocation() : "";
                System.err.printf("%-10s %s%s%n", severity, event.getMessage(), location);
                if (event.getRemediation() != ConfigEvent.Remediation.NONE)
                    {
                    System.err.println("           Hint: " + event.getRemediationMessage());
                    }
                }
            System.err.println("----------------------------");
            }
        else if (format == Main.OutputFormat.JSON || format == Main.OutputFormat.YAML || format == Main.OutputFormat.TOML)
            {
            // We print to stderr to avoid breaking piped JSON output from stdout
            System.err.println("Events: " + events.size());
            }
        }

    static void printHierarchical(Map<String, Object> data, int indent, boolean verbose, Configuration cfg, String parentKey)
        {
        for (Map.Entry<String, Object> entry : data.entrySet())
            {
            String key = entry.getKey();
            Object value = entry.getValue();
            String fullKey = (parentKey == null || parentKey.isEmpty()) ? key : parentKey + "/" + key;

            for (int i = 0; i < indent; i++) System.out.print("  ");

            if (value instanceof Map)
                {
                System.out.println(key + ":");
                printHierarchical((Map<String, Object>) value, indent + 1, verbose, cfg, fullKey);
                }
            else
                {
                System.out.print(key + " = " + value);
                if (verbose && cfg != null)
                    {
                    ConfigEntry configEntry = cfg.getConfigEntryFromFullKey(fullKey, java.util.EnumSet.allOf(ConfigScope.class));
                    if (configEntry != null)
                        {
                        System.out.println();
                        for (int i = 0; i < indent + 1; i++) System.out.print("  ");
                        System.out.print("Source: " + configEntry.getLocation());
                        System.out.println();
                        for (int i = 0; i < indent + 1; i++) System.out.print("  ");
                        System.out.print("Scope:  " + configEntry.getScope());
                        }
                    }
                System.out.println();
                }
            }
        }
}
