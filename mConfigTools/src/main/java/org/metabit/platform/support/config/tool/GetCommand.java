package org.metabit.platform.support.config.tool;

import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.spi.SecretRedaction;
import org.metabit.platform.support.config.interfaces.ConfigEntrySpecification;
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
                    if (ctx.verbose || entry.getStorageType() != entry.getType())
                        {
                        System.out.println("Stored as:   "+entry.getStorageType());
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
}
