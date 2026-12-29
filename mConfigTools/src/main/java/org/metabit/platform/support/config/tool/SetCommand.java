package org.metabit.platform.support.config.tool;

import org.metabit.platform.support.config.spi.BooleanLiterals;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.spi.ConfigEntryFactory;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.spi.SecretRedaction;
import org.metabit.platform.support.config.interfaces.ConfigEntrySpecification;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.schema.ConfigSchema;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;

@Command(name = "set", description = "Set or update a configuration entry.", mixinStandardHelpOptions = true)
public class SetCommand implements Callable<Integer>
{
    @ParentCommand
    private Main main;

    @CommandLine.Parameters(index = "0", arity = "0..1", description = "Shortened syntax: [COMPANY:]APPLICATION[:SUBDIR...]:CONFIGNAME[@KEY] (key=value supported); just CONFIGNAME if company and application are set (MCONFIG_COMPANY/MCONFIG_APP or -c/-a)")
    private String shortened;

    @CommandLine.Parameters(index = "1", arity = "0..1", description = "Shortened key=value syntax")
    private String keyValue;

    @CommandLine.Mixin
    public CommonOptions commonOptions = new CommonOptions();

    @Option(names = {"-V", "--value"}, description = "Value to set (or use key=value)")
    private String value;

    @Option(names = {"-S", "--scope"}, description = "Target scope (USER, HOST, SESSION, RUNTIME, etc.)")
    private ConfigScope scope;

    @Option(names = {"-T", "--type"}, description = "Config entry type (STRING, NUMBER, BOOLEAN, BYTES, MULTIPLE_STRINGS)")
    private ConfigEntryType type;

    @Option(names = {"-d", "--dry-run"}, description = "Display what would happen without making changes")
    private boolean dryRun;

    @Option(names = {"-m", "--comment"}, description = "Comment for the configuration entry")
    private String comment;

    @Option(names = {"--create"}, description = "Create configuration file and directories if missing")
    private boolean create;

    @Option(names = {"-F", "--file-format"}, description = "Preferred file format for new files (TOML, YAML, JSON, JSON5, PROPERTIES, INI)")
    private FileFormat fileFormat;

    enum FileFormat
    {
        TOML,
        YAML,
        JSON,
        JSON5,
        PROPERTIES,
        INI
    }

    @Override
    public Integer call()
        {
        String context = shortened;
        String kv = keyValue;
        if (context != null && context.contains("="))
            {
            // If it's the shortened syntax e.g. company:app:config@key=value
            // we need to split it carefully.
            int lastAt = context.lastIndexOf('@');
            int lastColon = context.lastIndexOf(':');
            int lastSeparator = Math.max(lastAt, lastColon);
            
            if (lastSeparator >= 0)
                {
                // we must be careful NOT to treat a path as a key=value
                // A key=value pair MUST contain '='.
                String potentialKv = context.substring(lastSeparator + 1);
                if (potentialKv.contains("="))
                    {
                    kv = potentialKv;
                    context = context.substring(0, lastSeparator);
                    }
                else
                    {
                    // No '=' in the last segment, so it's not a shortened key=value
                    }
                }
            else
                {
                // No colon or @, but contains '='.
                // Only treat it as kv if kv wasn't already set
                if (kv == null)
                    {
                    kv = context;
                    context = null;
                    }
                }
            }

        if (kv != null)
            {
            int eq = kv.indexOf('=');
            if (eq <= 0 || eq == kv.length()-1)
                {
                System.err.println("Error: key=value syntax is invalid: "+kv);
                return 1;
                }
            String keyPart = kv.substring(0, eq);
            if ("key".equalsIgnoreCase(keyPart) || "value".equalsIgnoreCase(keyPart))
                {
                System.err.println("Error: Ambiguous shortened syntax: '"+kv+"' looks like a missing '--' for parameter '"+keyPart+"'.");
                System.err.println("Please use --key=\""+keyPart+"\" if you really want to set a key named '"+keyPart+"'.");
                return 1;
                }
            if (commonOptions.key != null || value != null)
                {
                System.err.println("Error: Use either --key/--value or key=value, not both.");
                return 1;
                }
            commonOptions.key = keyPart;
            value = kv.substring(eq+1);
            }

        if (context != null)
            {
            main.shortened = context;
            }

        if (value == null)
            {
            System.err.println("Error: Missing value. Use --value or key=value syntax.");
            return 1;
            }
        Main.ConfigContext ctx = new Main.ConfigContext(main, commonOptions, true);
        try
            {
            ctx.validate(true, true, true);
            if (ctx.scopes.size() > 1)
                { throw new IllegalArgumentException("set writes to one scope; the suffix names "+ctx.scopes+"."); }
            if (scope == null && !ctx.scopes.isEmpty())
                { scope = ctx.scopes.get(0); } // the %SCOPE suffix; -S wins
            ConfigFactoryBuilder builder = ctx.createBuilder();

            if (create)
                {
                builder.setFeature(ConfigFeature.CREATE_MISSING_PATHS, true);
                }

            FileFormat effectiveFormat = fileFormat;
            if (effectiveFormat == null && commonOptions.format != null)
                {
                try
                    {
                    effectiveFormat = FileFormat.valueOf(commonOptions.format.name());
                    }
                catch (IllegalArgumentException ignored) { }
                }

            if (effectiveFormat != null)
                {
                // the format IDs for this format: the native module, SnakeYAML (keeps comments), then Jackson
                builder.setFeature(ConfigFeature.FILE_FORMAT_WRITING_PRIORITIES,
                        Arrays.asList(effectiveFormat.name(), effectiveFormat.name()+"withSnakeYAML", effectiveFormat.name()+"withJackson"));
                }

            try (ConfigFactory configFactory = builder.build())
                {
                Configuration lcfg = configFactory.getConfig(ctx.configName);
                if (!lcfg.isWriteable())
                    {
                    System.err.println("Error: Configuration is not writeable.");
                    return 1;
                    }

                if (ctx.verbose)
                    {
                    System.out.println("Config Locations:");
                    for (ConfigLocation loc : lcfg.getSourceLocations())
                        {
                        System.out.println(" - "+loc.getScope()+": "+loc.toLocationString()+" (writeable: "+loc.isWriteable()+")");
                        }
                    }

                ConfigSchema schema = lcfg.getConfigSchema();
                ConfigEntrySpecification spec = (schema != null) ? schema.getSpecification(ctx.key) : null;
                // the value was supplied by the caller, but stdout reaches logs and terminals: never echo secrets (MLIB-130)
                boolean secret = ((spec != null) && spec.isSecret())
                        || SecretRedaction.isConfidential(lcfg.getConfigEntryFromFullKey(ctx.key, java.util.EnumSet.allOf(ConfigScope.class)));
                String shownValue = secret ? SecretRedaction.REDACTED : value;

                // Determine scope
                ConfigScope targetScope = scope;
                if (targetScope == null && spec != null)
                    {
                    targetScope = spec.getWriteScope();
                    }
                if (targetScope == null)
                    {
                    targetScope = ConfigScope.USER; // Default to USER if none specified or in schema
                    }

                // Determine type
                ConfigEntryType targetType = type;
                if (targetType == null && spec != null)
                    {
                    targetType = spec.getType();
                    }
                if (targetType == null)
                    {
                    targetType = ConfigEntryType.STRING;
                    }

                // Convert value
                Object convertedValue = convertValue(value, targetType);

                // Create a temporary entry for validation
                ConfigEntry entryToValidate = ConfigEntryFactory.createEntry(ctx.key, convertedValue, targetType, schema, null);

                // 1. Validation
                if (spec != null)
                    {
                    if (!spec.validateEntry(entryToValidate))
                        {
                        System.err.println("Validation failed: Value '"+shownValue+"' does not match specification for key '"+ctx.key+"'");
                        if (spec.getValueLimitations() != null)
                            {
                            System.err.println("Limitations: "+spec.getValueLimitations());
                            }
                        return 1;
                        }
                    }

                // 2. Display dry run or hierarchy if verbose
                if (dryRun || ctx.verbose)
                    {
                    showInformation(lcfg, ctx.key, secret ? SecretRedaction.REDACTED : convertedValue, targetType, targetScope, dryRun, ctx.verbose);
                    }

                // 3. Perform
                if (!dryRun)
                    {
                    try
                        {
                        ConfigWriteResult result;
                        if (targetType == ConfigEntryType.BYTES)
                            {
                            result = lcfg.put(ctx.key, (byte[]) convertedValue, targetScope);
                            }
                        else if (targetType == ConfigEntryType.MULTIPLE_STRINGS)
                            {
                            result = lcfg.put(ctx.key, (List<String>) convertedValue, targetScope);
                            }
                        else if (targetType == ConfigEntryType.BOOLEAN)
                            {
                            result = lcfg.put(ctx.key, (Boolean) convertedValue, targetScope);
                            }
                        else if (targetType == ConfigEntryType.NUMBER)
                            {
                            if (convertedValue instanceof BigInteger)
                                {
                                result = lcfg.put(ctx.key, (BigInteger) convertedValue, targetScope);
                                }
                            else if (convertedValue instanceof BigDecimal)
                                {
                                result = lcfg.put(ctx.key, (BigDecimal) convertedValue, targetScope);
                                }
                            else if (convertedValue instanceof Double)
                                {
                                result = lcfg.put(ctx.key, (Double) convertedValue, targetScope);
                                }
                            else if (convertedValue instanceof Long)
                                {
                                result = lcfg.put(ctx.key, (Long) convertedValue, targetScope);
                                }
                            else if (convertedValue instanceof Integer)
                                {
                                result = lcfg.put(ctx.key, (Integer) convertedValue, targetScope);
                                }
                            else
                                {
                                result = lcfg.put(ctx.key, value, targetScope);
                                }
                            }
                        else
                            {
                            result = lcfg.put(ctx.key, value, targetScope);
                            }

                        // First flush to ensure the key exists in the target layer
                        int flushed = lcfg.flush();

                        // Now apply comment (if any) on the persisted entry and flush again
                        if (comment != null)
                            {
                            ConfigEntry entry = lcfg.getConfigEntryForWriting(targetScope, ctx.key);
                            if (entry != null)
                                {
                                entry.setComment(comment);
                                flushed += lcfg.flush();
                                }
                            }

                        if (ctx.verbose)
                            {
                            System.out.println("Flushed "+flushed+" changes.");
                            }
                        System.out.println("Successfully set '"+ctx.key+"' to '"+shownValue+"' in "+targetScope+" scope.");
                        if (!result.isEffective())
                            {
                            // stored, but not what is read: say where the value read comes from (no exit code; the write succeeded)
                            ConfigLocation winner = result.getShadowingLocation();
                            System.err.println("Warning: '"+ctx.key+"' was written to "+LogSafe.text(result.getLocation().toLocationString())
                                    +", but ["+winner.getScope()+"] "+LogSafe.text(winner.toLocationString())
                                    +" holds the key and ranks higher; reading '"+ctx.key+"' returns the value from there.");
                            }
                        }
                    catch (Exception e)
                        {
                        reportError(e, lcfg, targetScope);
                        if (ctx.showEvents)
                            {
                            OutputFormatter.reportEvents(configFactory.getEvents(), ctx.format);
                            OutputFormatter.reportEvents(lcfg.getEvents(), ctx.format);
                            }
                        return 1;
                        }
                    }
                if (ctx.showEvents)
                    {
                    OutputFormatter.reportEvents(configFactory.getEvents(), ctx.format);
                    OutputFormatter.reportEvents(lcfg.getEvents(), ctx.format);
                    }
                // the write is complete; the warning is for what was shown and for which file wins (no exit code)
                OutputFormatter.reportIncompleteness(configFactory.getEvents(), ctx.format, ctx.showEvents, 0);
                }
            }
        catch (Exception e)
            {
            System.err.println("Error: "+e.getMessage());
            if (main.commonOptions.verbose)
                {
                e.printStackTrace();
                }
            return 1;
            }
        return 0;
        }

    private Object convertValue(String value, ConfigEntryType type)
            throws ConfigCheckedException
        {
        switch (type)
            {
            case STRING:
                return value;
            case NUMBER:
                try
                    {
                    if (value.contains(".")) return Double.valueOf(value);
                    return Long.valueOf(value);
                    }
                catch (NumberFormatException e)
                    {
                    throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.CONVERSION_FAILURE);
                    }
            case BOOLEAN:
                {
                Boolean flag = BooleanLiterals.parse(value);
                if (flag == null)
                    { throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.CONVERSION_FAILURE); }
                return flag;
                }
            case BYTES:
                // We cannot use ConfigIOUtil.hexDecode because it is not exported.
                // We will implement a simple hex decoder here if needed, or just use string bytes.
                // For now, let's just use string bytes to avoid complexity, or skip it.
                return value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            case MULTIPLE_STRINGS:
                return Arrays.asList(value.split(","));
            default:
                return value;
            }
        }

    private void showInformation(Configuration lcfg, String key, Object value, ConfigEntryType type, ConfigScope scope, boolean dryRun, boolean verbose)
        {
        if (dryRun)
            {
            System.out.println("--- DRY RUN ---");
            }

        System.out.println("Key:           "+key);
        System.out.println("Value:         "+value);
        System.out.println("Type:          "+type);
        System.out.println("Target Scope:  "+scope);

        // Find target layer
        ConfigLayerInterface targetLayer = null;
        List<ConfigLayerInterface> configs = lcfg.getSourceLocations().stream()
                .filter(loc->loc instanceof ConfigLayerInterface)
                .map(loc->(ConfigLayerInterface) loc)
                .collect(Collectors.toList());

        // Re-getting layers is tricky since they are private in LayeredConfiguration.
        // But we can get locations.

        if (verbose)
            {
            System.out.println("\nConfiguration Hierarchy (most specific first):");
            int i = 0;
            for (ConfigLocation loc : lcfg.getSourceLocations())
                {
                boolean isTarget = (loc.getScope() == scope && loc.isWriteable());
                String marker = isTarget ? " [TARGET]" : "";
                System.out.println(String.format("%2d. %-10s %s%s", ++i, loc.getScope(), loc.toLocationString(), marker));

                // For -vv, we could show if the key already exists there
                // But we don't have easy access to individual layers' content here without casting.
                }
            }

        if (dryRun)
            {
            System.out.println("\nAction: Would write to the first writeable layer in "+scope+" scope.");
            System.out.println("--- END DRY RUN ---");
            }
        }

    private void reportError(Exception e, Configuration lcfg, ConfigScope scope)
        {
        System.err.println("Failed to set configuration entry.");
        if (e instanceof ConfigException && e.getCause() instanceof ConfigCheckedException)
            {
            ConfigCheckedException ce = (ConfigCheckedException) e.getCause();
            System.err.println("Reason: "+ce.getReason());
            }
        else
            {
            System.err.println("Error message: "+e.getMessage());
            }

        // Try to find if there are any writeable layers in that scope
        boolean foundWriteable = false;
        for (ConfigLocation loc : lcfg.getSourceLocations())
            {
            if (loc.getScope() == scope && loc.isWriteable())
                {
                foundWriteable = true;
                System.err.println("Attempted to write to: "+loc.toLocationString());
                break;
                }
            }

        if (!foundWriteable)
            {
            System.err.println("No writeable configuration layer found for scope: "+scope);
            }

        if (e.getCause() != null && e.getCause().getCause() != null)
            {
            System.err.println("Underlying cause: "+e.getCause().getCause().getMessage());
            }
        }
}
