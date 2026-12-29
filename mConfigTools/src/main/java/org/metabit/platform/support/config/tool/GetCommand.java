package org.metabit.platform.support.config.tool;

import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.spi.SecretRedaction;
import org.metabit.platform.support.config.interfaces.ConfigEntrySpecification;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.schema.ValidationResult;
import org.metabit.platform.support.config.schema.ConfigSchemaEntry;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.ParentCommand;

import java.util.EnumSet;
import java.util.concurrent.Callable;

@Command(name = "get", description = "State value and metadata for a specific entry.", mixinStandardHelpOptions = true)
public class GetCommand implements Callable<Integer>
{
    @ParentCommand
    private Main main;

    @CommandLine.Parameters(index = "0", arity = "0..1", description = "Shortened syntax: [COMPANY:]APPLICATION[:SUBDIR...]:CONFIGNAME[@KEY]; just CONFIGNAME if company and application are set (MCONFIG_COMPANY/MCONFIG_APP or -c/-a)")
    private String shortened;

    @CommandLine.Parameters(index = "1", arity = "0..1", description = "Key (optional)")
    private String keyArg;

    @CommandLine.Mixin
    public CommonOptions commonOptions = new CommonOptions();

    @CommandLine.Option(names = {"-S", "--scope"}, description = "Scopes to search (comma-separated)", split = ",")
    private ConfigScope[] scopes;

    @CommandLine.Option(names = {"--reveal"}, description = "Show the value of a secret entry in plain text. Secret values are redacted otherwise.")
    private boolean reveal;

    @CommandLine.Option(names = {"--trace"}, description = "Show every entry for the key, highest priority first: where the value comes from and what it overrides, rejected values and the schema default included.")
    private boolean trace;

    @Override
    public Integer call()
        {
        if (shortened != null)
            {
            main.shortened = shortened;
            }
        if (keyArg != null && commonOptions.key == null)
            {
            commonOptions.key = keyArg;
            }
        Main.ConfigContext ctx = new Main.ConfigContext(main, commonOptions, true);
        try
            {
            ctx.validate(true, true, true);
            try (ConfigFactory configFactory = ctx.createBuilder().build())
                {
                Configuration cfg = configFactory.getConfig(ctx.configName);
                EnumSet<ConfigScope> scopeSet = EnumSet.allOf(ConfigScope.class);
                if (scopes != null && scopes.length > 0)
                    {
                    scopeSet = EnumSet.copyOf(java.util.Arrays.asList(scopes));
                    }
                else if (!ctx.scopes.isEmpty())
                    {
                    scopeSet = EnumSet.copyOf(ctx.scopes); // the %SCOPE suffix
                    }
                if (trace)
                    {
                    int exit = printTrace(cfg, ctx, scopeSet);
                    if (ctx.showEvents)
                        {
                        OutputFormatter.reportEvents(configFactory.getEvents(), ctx.format);
                        OutputFormatter.reportEvents(cfg.getEvents(), ctx.format);
                        }
                    return OutputFormatter.reportIncompleteness(configFactory.getEvents(), ctx.format, ctx.showEvents, exit);
                    }
                ConfigEntry entry = cfg.getConfigEntryFromFullKey(ctx.key, scopeSet);
                if (entry == null)
                    {
                    System.err.println("Key not found: "+ctx.key);
                    return OutputFormatter.reportIncompleteness(configFactory.getEvents(), ctx.format, false, 1);
                    }

                boolean secret = SecretRedaction.isConfidential(entry);
                if (ctx.format == Main.OutputFormat.HUMAN)
                    {
                    System.out.println("Key:         "+ctx.key);
                    System.out.println("Value:       "+OutputFormatter.displayString(entry, reveal));
                    if (secret)
                        {
                        System.out.println("Secret:      yes"+(reveal ? " (revealed)" : ", value not shown; use --reveal to show it"));
                        }
                    System.out.println("Type:        "+entry.getType());
                    if (ctx.verbose || entry.getStoredType() != entry.getType())
                        {
                        System.out.println("Stored as:   "+entry.getStoredType());
                        }
                    System.out.println("Scope:       "+entry.getScope());
                    System.out.println("Source:      "+entry.getLocation());

                    try
                        {
                        ConfigEntrySpecification spec = entry.getSpecification();
                        if (spec != null)
                            {
                            String desc = spec.getDescription();
                            // Simple logic to try and parse a JSON-like description for multi-language
                            if (desc != null && desc.startsWith("{") && desc.contains(ctx.language))
                                {
                                try
                                    {
                                    // Extremely primitive parsing since we don't want to add a JSON parser dependency just for this
                                    String langKey = "\""+ctx.language+"\":";
                                    int start = desc.indexOf(langKey);
                                    if (start != -1)
                                        {
                                        start += langKey.length();
                                        int end = desc.indexOf("\"", start);
                                        if (end != -1)
                                            {
                                            end = desc.indexOf("\"", end+1);
                                            if (end != -1)
                                                {
                                                desc = desc.substring(desc.indexOf("\"", start)+1, end);
                                                }
                                            }
                                        }
                                    }
                                catch (Exception ignored) { }
                                }
                            System.out.println("Description: "+desc);
                            if (spec.getDefaultEntry() != null)
                                {
                                boolean hideDefault = (secret || spec.isSecret()) && !reveal;
                                // as written in the schema; the typed entry would show BYTES as decoded bytes
                                String written = (spec instanceof ConfigSchemaEntry) ? ((ConfigSchemaEntry) spec).getDefault() : spec.getDefaultEntry().getValueAsString();
                                System.out.println("Default:     "+(hideDefault ? SecretRedaction.REDACTED : written));
                                }
                            }
                        }
                    catch (ConfigCheckedException ignored) { }

                    if (ctx.verbose)
                        {
                        String comment = entry.getComment();
                        if (comment != null && !comment.isEmpty())
                            {
                            System.out.println("Comment:     "+comment);
                            }
                        }
                    }
                else if (ctx.format == Main.OutputFormat.CSV)
                    {
                    System.out.println("Key,Value,Type,Scope,URI");
                    System.out.printf("%s,%s,%s,%s,%s%n", ctx.key, OutputFormatter.displayString(entry, reveal), entry.getType(), entry.getScope(), entry.getLocation());
                    }
                else if (ctx.format == Main.OutputFormat.JSON)
                    {
                    java.util.Map<String, Object> data = OutputFormatter.newLinkedMap();
                    data.put("key", ctx.key);
                    data.put("value", OutputFormatter.entryValue(entry, reveal));
                    if (secret)
                        { data.put("secret", true); }
                    data.put("type", entry.getType().toString());
                    data.put("scope", entry.getScope().toString());
                    data.put("uri", entry.getLocation().toString());
                    System.out.println(OutputFormatter.toJson(data, commonOptions.whitesmiths));
                    }
                else if (ctx.format == Main.OutputFormat.YAML || ctx.format == Main.OutputFormat.TOML)
                    {
                    java.util.Map<String, Object> data = OutputFormatter.newLinkedMap();
                    data.put("key", ctx.key);
                    data.put("value", OutputFormatter.entryValue(entry, reveal));
                    if (secret)
                        { data.put("secret", true); }
                    data.put("type", entry.getType().toString());
                    data.put("scope", entry.getScope().toString());
                    data.put("uri", entry.getLocation().toString());
                    if (ctx.format == Main.OutputFormat.YAML)
                        {
                        System.out.print(OutputFormatter.toYaml(data, commonOptions.whitesmiths));
                        }
                    else
                        {
                        System.out.print(OutputFormatter.toToml(data, commonOptions.whitesmiths));
                        }
                    }
                if (ctx.showEvents)
                    {
                    OutputFormatter.reportEvents(configFactory.getEvents(), ctx.format);
                    OutputFormatter.reportEvents(cfg.getEvents(), ctx.format);
                    }
                return OutputFormatter.reportIncompleteness(configFactory.getEvents(), ctx.format, ctx.showEvents, 0);
                }
            }
        catch (Exception e)
            {
            System.err.println("Error: "+e.getMessage());
            return 1;
            }
        }

    /** storage IDs of the layers holding schema defaults (schema module, core) */
    private static final java.util.Set<String> SCHEMA_DEFAULTS_STORAGE_IDS = new java.util.HashSet<>(java.util.Arrays.asList("schema-defaults", "defaults"));

    /**
     * {@code --trace}: every entry for the key, highest priority first (MLIB-189). Values as in {@code get}: redacted
     * when confidential, unless {@code --reveal}; where an entry is stored is always shown.
     *
     * @return the exit code: 0, or 1 if no layer holds the key
     */
    private int printTrace(Configuration cfg, Main.ConfigContext ctx, EnumSet<ConfigScope> scopeSet)
        {
        java.util.List<ConfigEntry> entries;
        boolean complete = true;
        try
            { entries = cfg.getEntryTrace(ctx.key, scopeSet); }
        catch (UnsupportedOperationException e)
            {
            complete = false;
            ConfigEntry winner = cfg.getConfigEntryFromFullKey(ctx.key, scopeSet);
            entries = (winner == null) ? java.util.Collections.emptyList() : java.util.Collections.singletonList(winner);
            }
        if (entries.isEmpty())
            {
            System.err.println("Key not found: "+LogSafe.text(ctx.key));
            return 1;
            }

        // the schema type belongs to the key, the stored type to each entry (author, 2026-12-28: "storedAs")
        String schemaType = schemaTypeOf(cfg, ctx.key);
        java.util.List<java.util.Map<String, Object>> rows = OutputFormatter.newLinkedList();
        boolean winnerFound = false;
        for (ConfigEntry entry : entries)
            {
            java.util.Map<String, Object> row = OutputFormatter.newLinkedMap();
            ValidationResult result = entry.getValidationResult();
            boolean inUse = result.isValid() && !winnerFound;
            winnerFound |= inUse;
            if (entry.getScope() != null) // no null values: TOML has none; an entry without scope was set in code
                { row.put("scope", entry.getScope().toString()); }
            row.put("value", OutputFormatter.entryValue(entry, reveal));
            if (SecretRedaction.isConfidential(entry))
                { row.put("secret", true); }
            row.put("storedAs", String.valueOf(entry.getStoredType()));
            // location and uri separately (author, 2026-12-28; MLIB-214): no field holds what it is not named for
            if (entry.getLocation() != null)
                { row.put("location", entry.getLocation().toLocationString()); }
            java.net.URI uri = uriOf(entry);
            if (uri != null)
                { row.put("uri", uri.toString()); }
            row.put("inUse", inUse);
            row.put("schemaDefault", isSchemaDefault(entry));
            if (!result.isValid())
                {
                row.put("rejected", String.valueOf(result.getReason()));
                if (result.getRule() != null)
                    { row.put("rule", result.getRule()); }
                }
            rows.add(row);
            }

        switch (ctx.format)
            {
            case HUMAN:
                System.out.println("Key:         "+LogSafe.text(ctx.key));
                System.out.println("Schema type: "+((schemaType == null) ? "(not in the schema)" : schemaType));
                System.out.println("Trace:       "+(complete ? "highest priority first" : "the value in use only; full trace not supported by this implementation"));
                int number = 0;
                for (int i = 0; i < entries.size(); i++)
                    {
                    java.util.Map<String, Object> row = rows.get(i);
                    StringBuilder line = new StringBuilder(String.format("%3d. %-12s %s  %s", ++number,
                            (row.get("scope") == null) ? "-" : row.get("scope"), humanValue(entries.get(i)), LogSafe.text(whereOf(entries.get(i)))));
                    if (ctx.verbose && (schemaType != null) && !schemaType.equals(row.get("storedAs"))) // -v only (author, 2026-12-28)
                        { line.append("  stored as ").append(row.get("storedAs")); }
                    if (Boolean.TRUE.equals(row.get("schemaDefault")))
                        { line.append("  (schema default)"); }
                    if (row.containsKey("rejected"))
                        {
                        line.append("  rejected: ").append(row.get("rejected"));
                        if (row.containsKey("rule"))
                            { line.append(' ').append(LogSafe.text(row.get("rule"))); }
                        }
                    if (Boolean.TRUE.equals(row.get("inUse")))
                        { line.append("  <- in use"); }
                    System.out.println(line);
                    }
                if (reveal && rows.stream().anyMatch(r->r.containsKey("secret")))
                    { System.out.println("Secret:      values revealed"); }
                break;
            case CSV:
                // flat: the key's schema type repeats on every row
                System.out.println("Key,SchemaType,Number,Scope,Value,StoredAs,InUse,SchemaDefault,Rejected,Location,URI");
                for (int i = 0; i < entries.size(); i++)
                    {
                    java.util.Map<String, Object> row = rows.get(i);
                    System.out.println(String.join(",", ModulesCommand.csv(ctx.key), ModulesCommand.csv(schemaType), String.valueOf(i+1),
                            ModulesCommand.csv((String) row.get("scope")), ModulesCommand.csv(OutputFormatter.displayString(entries.get(i), reveal)),
                            ModulesCommand.csv((String) row.get("storedAs")), String.valueOf(row.get("inUse")), String.valueOf(row.get("schemaDefault")),
                            ModulesCommand.csv((String) row.get("rejected")), ModulesCommand.csv((String) row.get("location")), ModulesCommand.csv((String) row.get("uri"))));
                    }
                break;
            default: // JSON, YAML, TOML
                java.util.Map<String, Object> data = OutputFormatter.newLinkedMap();
                data.put("key", ctx.key);
                if (schemaType != null) // left out for keys the schema does not know; TOML has no null
                    { data.put("schemaType", schemaType); }
                data.put("complete", complete);
                data.put("trace", rows);
                if (ctx.format == Main.OutputFormat.JSON)
                    { System.out.println(OutputFormatter.toJson(data, commonOptions.whitesmiths)); }
                else if (ctx.format == Main.OutputFormat.YAML)
                    { System.out.print(OutputFormatter.toYaml(data, commonOptions.whitesmiths)); }
                else
                    { System.out.print(OutputFormatter.toToml(data, commonOptions.whitesmiths)); }
                break;
            }
        return 0;
        }

    /**
     * a value in the HUMAN trace, as {@code ConfigUtil.traceKey()} shows it: in quotes, so empty strings and spaces
     * are visible (author, 2026-12-28); {@code [REDACTED]} without quotes unless {@code --reveal}
     */
    private String humanValue(ConfigEntry entry)
        {
        if (!reveal && SecretRedaction.isConfidential(entry))
            { return SecretRedaction.REDACTED; }
        try
            {
            String value = entry.getValueAsString();
            return (value == null) ? "(null)" : "\""+LogSafe.text(value)+"\"";
            }
        catch (ConfigCheckedException e)
            { return "(not readable as text)"; }
        }

    /** for people: the URI where there is one, else the location string */
    private static String whereOf(ConfigEntry entry)
        {
        ConfigLocation location = entry.getLocation();
        if (location == null)
            { return "(no location: set in code)"; }
        java.net.URI uri = uriOf(entry);
        return (uri != null) ? uri.toString() : location.toLocationString();
        }

    /** @return the entry's URI; null where it has none, or its storage cannot build one (MLIB-214: Vault) */
    private static java.net.URI uriOf(ConfigEntry entry)
        {
        if (entry.getLocation() == null)
            { return null; }
        try
            { return entry.getURI(); }
        catch (RuntimeException e)
            { return null; }
        }

    /** @return the type the schema declares for the key, as text; null if the schema does not know the key */
    private static String schemaTypeOf(Configuration cfg, String key)
        {
        org.metabit.platform.support.config.schema.ConfigSchema schema = cfg.getConfigSchema();
        if (schema == null)
            { return null; }
        ConfigEntrySpecification specification = schema.getSpecification(key);
        if ((specification == null) || (specification instanceof org.metabit.platform.support.config.schema.NullConfigEntrySpecification))
            { return null; }
        return String.valueOf(specification.getType());
        }

    private static boolean isSchemaDefault(ConfigEntry entry)
        {
        ConfigLocation location = entry.getLocation();
        return (location instanceof ConfigStorageLocation)
                && (((ConfigStorageLocation) location).getStorage() != null)
                && SCHEMA_DEFAULTS_STORAGE_IDS.contains(((ConfigStorageLocation) location).getStorage().getProviderID());
        }
}
