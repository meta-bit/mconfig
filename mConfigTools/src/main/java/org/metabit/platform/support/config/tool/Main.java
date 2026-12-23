package org.metabit.platform.support.config.tool;

import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.Configuration;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.IVersionProvider;
import picocli.CommandLine.Parameters;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Callable;

/**
 * mConfig command line tool. entry point.
 */
@Command(name = "mconfig", mixinStandardHelpOptions = true,
        versionProvider = Main.VersionProvider.class,
        description = "mConfig command line tool.",
        subcommands = {
                ListCommand.class,
                ShowCommand.class,
                GetCommand.class,
                SearchPathsCommand.class,
                ModulesCommand.class,
                SchemaCommand.class,
                ProposeSchemaCommand.class,
                ValidateCommand.class,
                SetCommand.class,
                MonitorCommand.class,
                CompletionCommand.class,
                KubernetesRbacCommand.class
        })
public class Main implements Callable<Integer>
{
    @CommandLine.Mixin
    public CommonOptions commonOptions = new CommonOptions();

    public enum OutputFormat
    {HUMAN, JSON, CSV, YAML, TOML}

    @Parameters(index = "0", arity = "0..1", description = "Shortened syntax: [COMPANY:]APPLICATION[:SUBDIR...]:CONFIGNAME[@KEY]")
    public String shortened;

    public static String[] normalizeArgs(CommandLine cmd, String[] args)
        {
        if (args.length > 1)
            {
            String first = args[0];
            String second = args[1];
            if (!cmd.getSubcommands().containsKey(first) && !first.startsWith("-"))
                {
                // if second argument IS a subcommand, swap them
                if (cmd.getSubcommands().containsKey(second))
                    {
                    String[] swapped = new String[args.length];
                    swapped[0] = second;
                    swapped[1] = first;
                    System.arraycopy(args, 2, swapped, 2, args.length - 2);
                    return swapped;
                    }
                }
            }
        return args;
        }

    public static void main(String[] args)
        {
        Main main = new Main();
        CommandLine cmd = new CommandLine(main);
        cmd.setCaseInsensitiveEnumValuesAllowed(true);
        cmd.setUnmatchedArgumentsAllowed(true);

        args = normalizeArgs(cmd, args);

        if (!applyExperimentalGate(cmd, main, args))
            {
            System.exit(1);
            }

        int exitCode = cmd.execute(args);
        System.exit(exitCode);
        }

    /**
     * commands that are not complete yet: hidden from the help, and refused without --experimental.
     * Remove a name in the same change that completes the command (MLIB-151).
     */
    static final Set<String> EXPERIMENTAL_COMMANDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "validate",         // MLIB-151
            "propose-schema",   // rewrite in 0.9.6, MLIB-137
            "kubernetes-rbac"   // least-privilege generator in 0.9.7, MLIB-150
    )));

    /**
     * hide the experimental commands unless --experimental is given, and refuse calling one without it.
     *
     * @param cmd  the command line for main
     * @param main the Main instance bound to cmd
     * @param args the (normalized) arguments
     * @return false if an experimental command was called without --experimental; an error was printed.
     */
    static boolean applyExperimentalGate(CommandLine cmd, Main main, String[] args)
        {
        // parse just enough to see if experimental is set
        CommandLine.ParseResult parseResult = cmd.parseArgs(args);
        boolean experimental = main.commonOptions.experimental;
        if (parseResult.hasSubcommand())
            {
            // -X after the subcommand: an option where the subcommand has CommonOptions, otherwise unmatched
            CommandLine.ParseResult sub = parseResult.subcommand();
            if ((sub.commandSpec().findOption("--experimental") != null && sub.hasMatchedOption("--experimental"))
                    || sub.unmatched().contains("-X") || sub.unmatched().contains("--experimental"))
                {
                experimental = true;
                }
            }
        for (String name : EXPERIMENTAL_COMMANDS)
            {
            CommandLine sub = cmd.getSubcommands().get(name);
            if (sub != null) sub.getCommandSpec().usageMessage().hidden(!experimental);
            }
        if (!experimental && parseResult.hasSubcommand())
            {
            String subName = parseResult.subcommand().commandSpec().name();
            if (EXPERIMENTAL_COMMANDS.contains(subName))
                {
                System.err.println("Command '" + subName + "' is experimental and requires --experimental (-X) flag.");
                return false;
                }
            }
        return true;
        }

    @Override
    public Integer call()
        {
        CommandLine.usage(this, System.out);
        return 0;
        }

    public static class VersionProvider implements IVersionProvider
    {
        @Override
        public String[] getVersion()
            {
            // Reads version from configuration; returns fallback on failure
            try (ConfigFactory factory = ConfigFactoryBuilder
                    .create("metabit", "mconfig")
                    .setFeature(ConfigFeature.EXCEPTION_WHEN_CONFIGURATION_NOT_FOUND, true)
                    .setFeature(ConfigFeature.EXCEPTION_ON_MISSING_ENTRY, true)
                    .build())
                {
                Configuration config = factory.getConfig("version");
                String version = config.getString("version");
                return new String[]{"mconfig " + version};
                }
            catch (Exception e)
                { return new String[]{"mconfig version unknown"}; }
            }
    }

    public static class ConfigContext
    {
        public String            company;
        public String            application;
        public String            subPath;
        public String            configName;
        public String            key;
        public Main.OutputFormat format;
        public boolean           verbose;
        public boolean           debug;
        public boolean           showEvents;
        public String            language;
        /** directories to search in addition (or, with exclusive, only), as {@code [SCOPE:]DIR} */
        public java.util.List<String> paths = new java.util.ArrayList<>();
        public boolean           exclusive;
        /** scopes from the {@code %SCOPE[,SCOPE]} suffix of the shortened syntax; empty if none */
        public java.util.List<org.metabit.platform.support.config.ConfigScope> scopes = new java.util.ArrayList<>();
        /** the file named instead of the shortened syntax, or null */
        public java.nio.file.Path file;

        /**
         * context for a command that works on company/application only (list, search-paths):
         * a single word in the shortened syntax is the application.
         *
         * @param main the parent command
         * @param opts the options of the subcommand
         */
        public ConfigContext(Main main, CommonOptions opts)
            {
            this(main, opts, false);
            }

        /**
         * @param main                the parent command
         * @param opts                the options of the subcommand
         * @param configNameExpected  true for commands working on one configuration (show, get, set, ...):
         *                            if company and application are already given (environment or -c/-a),
         *                            a single word in the shortened syntax is the configuration name.
         */
        public ConfigContext(Main main, CommonOptions opts, boolean configNameExpected)
            {
            // Subcommand options take precedence over Main options if set
            this.company = opts.company != null ? opts.company : main.commonOptions.company;
            this.application = opts.application != null ? opts.application : main.commonOptions.application;
            this.configName = opts.config != null ? opts.config : main.commonOptions.config;
            this.key = opts.key != null ? opts.key : main.commonOptions.key;
            this.format = opts.format != Main.OutputFormat.HUMAN ? opts.format : main.commonOptions.format;
            this.verbose = opts.verbose || main.commonOptions.verbose;
            this.debug = opts.debug || main.commonOptions.debug;
            this.showEvents = opts.showEvents || main.commonOptions.showEvents;
            this.language = (opts.language != null && !opts.language.equals("en")) ? opts.language : main.commonOptions.language;
            if (opts.paths != null) this.paths.addAll(opts.paths);
            if (main.commonOptions.paths != null) this.paths.addAll(main.commonOptions.paths);
            this.exclusive = opts.exclusive || main.commonOptions.exclusive;

            String vector = main.shortened;
            // 0a. a %SCOPE[,SCOPE...] suffix: only if every name after the last % is a scope, else it is part of the key
            if (vector != null)
                {
                int percent = vector.lastIndexOf('%');
                if (percent >= 0)
                    {
                    java.util.List<org.metabit.platform.support.config.ConfigScope> parsed = parseScopes(vector.substring(percent+1));
                    if (parsed != null)
                        {
                        this.scopes.addAll(parsed);
                        vector = vector.substring(0, percent);
                        }
                    }
                }
            // 0b. a file instead of the shortened syntax: FILE or FILE@KEY. Its directory is searched, and only that.
            if (vector != null && !vector.isEmpty())
                {
                java.nio.file.Path named = existingFile(vector);
                String fileKey = null;
                int at = vector.lastIndexOf('@');
                if (named == null && at > 0)
                    {
                    named = existingFile(vector.substring(0, at));
                    fileKey = vector.substring(at+1);
                    }
                if (named != null)
                    {
                    this.file = named.toAbsolutePath().normalize();
                    java.nio.file.Path directory = this.file.getParent();
                    this.paths.add(0, directory.toString());
                    this.exclusive = true;
                    String fileName = this.file.getFileName().toString();
                    int dot = fileName.lastIndexOf('.');
                    this.configName = (dot > 0) ? fileName.substring(0, dot) : fileName;
                    if (fileKey != null && !fileKey.isEmpty()) this.key = fileKey;
                    if (this.application == null || this.application.isEmpty())
                        {
                        // names the factory only; the directory is searched as it is, without company/application
                        java.nio.file.Path dirName = directory.getFileName();
                        this.application = (dirName != null) ? dirName.toString() : "mconfig";
                        }
                    vector = null; // consumed
                    }
                }

            // parse shortened notation with : and @ separators
            if (vector != null && !vector.isEmpty())
                {
                // 1. handle @key
                int atIdx = vector.lastIndexOf('@');
                if (atIdx >= 0)
                    {
                    this.key = vector.substring(atIdx + 1);
                    vector = vector.substring(0, atIdx);
                    }

                // 2. handle company:app:subdir:config
                if (!vector.isEmpty())
                    {
                    boolean hasLeadingColon = vector.startsWith(":");
                    String[] parts = (hasLeadingColon ? vector.substring(1) : vector).split(":");

                    if (hasLeadingColon)
                        {
                        // Leading colon means company is empty (no company)
                        this.company = "";
                        if (parts.length >= 1) this.application = parts[0];
                        if (parts.length >= 2) this.configName = parts[parts.length - 1];
                        if (parts.length > 2)
                            {
                            this.subPath = String.join("/", java.util.Arrays.copyOfRange(parts, 1, parts.length - 1));
                            }
                        }
                    else
                        {
                        // No leading colon
                        if (parts.length == 1)
                            {
                            if (configNameExpected && this.company != null
                                    && this.application != null && !this.application.isEmpty())
                                {
                                // company and application known already: the single segment is the config name
                                this.configName = parts[0];
                                }
                            else
                                {
                                // Single segment is application
                                this.application = parts[0];
                                }
                            }
                        else if (parts.length == 2)
                            {
                            // Two segments: company:app
                            this.company = parts[0];
                            this.application = parts[1];
                            }
                        else if (parts.length >= 3)
                            {
                            this.company = parts[0];
                            this.application = parts[1];
                            this.configName = parts[parts.length - 1];
                            if (parts.length > 3)
                                {
                                this.subPath = String.join("/", java.util.Arrays.copyOfRange(parts, 2, parts.length - 1));
                                }
                            }
                        }
                    }
                }
            // fallback to ENV direct setting
            if (this.company == null) this.company = System.getenv("MCONFIG_COMPANY");
            if (this.application == null) this.application = System.getenv("MCONFIG_APP");
            if (this.configName == null) this.configName = System.getenv("MCONFIG_CONFIG");
            
            // normalization
            if (this.company == null || this.company.equals("null")) this.company = "";
            if (this.application != null && this.application.equals("null")) this.application = "";
            if (this.configName != null && this.configName.equals("null")) this.configName = "";

            return;
            }

        /**
         * @param text comma-separated scope names, any case
         * @return the scopes, or null if the text is empty or any name is not a scope
         */
        static java.util.List<org.metabit.platform.support.config.ConfigScope> parseScopes(String text)
            {
            if (text == null || text.isEmpty()) return null;
            java.util.List<org.metabit.platform.support.config.ConfigScope> result = new java.util.ArrayList<>();
            for (String name : text.split(",", -1))
                {
                try
                    { result.add(org.metabit.platform.support.config.ConfigScope.valueOf(name.trim().toUpperCase(java.util.Locale.ROOT))); }
                catch (IllegalArgumentException e)
                    { return null; }
                }
            return result;
            }

        /** @return the path if the text names an existing regular file, else null (also for text that is no path) */
        static java.nio.file.Path existingFile(String text)
            {
            try
                {
                java.nio.file.Path p = java.nio.file.Paths.get(text);
                return java.nio.file.Files.isRegularFile(p) ? p : null;
                }
            catch (java.nio.file.InvalidPathException e)
                { return null; }
            }

        /**
         * as {@link #validate(boolean, boolean)}, for a command that takes scopes ({@code get}, {@code set}).
         *
         * @param requireConfig  a configuration name is needed
         * @param requireKey     a key is needed
         * @param acceptsScopes  the command uses the {@code %SCOPE} suffix; otherwise a suffix is refused
         */
        public void validate(boolean requireConfig, boolean requireKey, boolean acceptsScopes)
            {
            if (!acceptsScopes && !scopes.isEmpty()) throw new IllegalArgumentException("This command takes no scope; remove the %"+scopes+" suffix.");
            if (exclusive && paths.isEmpty()) throw new IllegalArgumentException("--exclusive needs at least one directory (-P) or a file.");
            for (String entry : paths)
                { splitScopedPath(entry); } // refuses an unknown scope name
            if (application == null || application.isEmpty()) throw new IllegalArgumentException("Application name missing. Use -a, MCONFIG_APP env var, or shortened syntax.");
            if (requireConfig && (configName == null || configName.isEmpty())) throw new IllegalArgumentException("Config name missing. Use --config, MCONFIG_CONFIG env var, or shortened syntax.");
            if (requireKey && (key == null || key.isEmpty())) throw new IllegalArgumentException("Key missing. Use --key (-K) or shortened syntax.");
            return; // validated OK
            }

        /**
         * @param entry {@code [SCOPE:]DIR}; a single letter before the colon is a Windows drive
         * @return the scope (null: none given) and the path, absolute
         */
        static Object[] splitScopedPath(String entry)
            {
            org.metabit.platform.support.config.ConfigScope scope = null;
            String path = entry;
            int colon = entry.indexOf(':');
            if (colon > 1)
                {
                java.util.List<org.metabit.platform.support.config.ConfigScope> parsed = parseScopes(entry.substring(0, colon));
                if (parsed == null || parsed.size() != 1)
                    throw new IllegalArgumentException("unknown scope \""+entry.substring(0, colon)+"\" in path \""+entry+"\"; valid: "
                            +java.util.Arrays.toString(org.metabit.platform.support.config.ConfigScope.values()));
                scope = parsed.get(0);
                path = entry.substring(colon+1);
                }
            return new Object[]{scope, java.nio.file.Paths.get(path).toAbsolutePath().normalize().toString()};
            }

        /** for a command that takes no scope: a {@code %SCOPE} suffix is refused. */
        public void validate(boolean requireConfig, boolean requireKey)
            {
            validate(requireConfig, requireKey, false);
            }

        public ConfigFactoryBuilder createBuilder()
            {
            ConfigFactoryBuilder builder = (subPath != null && !subPath.isEmpty())
                    ? ConfigFactoryBuilder.create(company, application, subPath)
                    : ConfigFactoryBuilder.create(company, application);
            builder.setFeature(org.metabit.platform.support.config.ConfigFeature.COMMENTS_READING, true);
            builder.setFeature(org.metabit.platform.support.config.ConfigFeature.COMMENTS_WRITING, true);

            // Handle additional directories from environment (CLI-only mapping)
            String addUserDirs = System.getenv("MCONFIG_ADDITIONAL_USER_DIRECTORIES");
            if (addUserDirs != null && !addUserDirs.isEmpty())
                {
                builder.setFeature(org.metabit.platform.support.config.ConfigFeature.ADDITIONAL_USER_DIRECTORIES, 
                        java.util.Arrays.asList(addUserDirs.split(",")));
                }

            // -P directories first (highest within their scope), then those from the environment
            java.util.List<String> runtimeDirs = new java.util.ArrayList<>();
            for (String entry : paths)
                {
                Object[] scoped = splitScopedPath(entry);
                runtimeDirs.add((scoped[0] != null) ? ((org.metabit.platform.support.config.ConfigScope) scoped[0]).name()+":"+scoped[1] : (String) scoped[1]);
                }
            String addRuntimeDirs = System.getenv("MCONFIG_ADDITIONAL_RUNTIME_DIRECTORIES");
            if (addRuntimeDirs != null && !addRuntimeDirs.isEmpty())
                {
                runtimeDirs.addAll(java.util.Arrays.asList(addRuntimeDirs.split(",")));
                }
            if (!runtimeDirs.isEmpty())
                {
                builder.setFeature(org.metabit.platform.support.config.ConfigFeature.ADDITIONAL_RUNTIME_DIRECTORIES, runtimeDirs);
                }
            if (exclusive)
                {
                // only the given directories: no standard directories, and no other storage (env vars, JAR, registry)
                builder.setFeature(org.metabit.platform.support.config.ConfigFeature.NO_DEFAULT_DIRECTORIES, true);
                builder.setFeature(org.metabit.platform.support.config.ConfigFeature.STORAGE_TYPE_PRIORITIES, java.util.Collections.singletonList("files"));
                builder.setFeature(org.metabit.platform.support.config.ConfigFeature.STORAGE_TYPE_ALLOW_ALL_STORAGES, false);
                }

            // Enable test mode only when explicitly requested via system property (used by integration tests)
            String testDirs = System.getProperty("TESTMODE_DIRECTORIES");
            if (testDirs != null && !testDirs.isEmpty())
                {
                org.metabit.platform.support.config.ConfigFactoryBuilder.permitTestMode();
                builder.setTestMode(true);
                java.util.List<String> dirs = java.util.Arrays.asList(testDirs.split(","));
                builder.setFeature(org.metabit.platform.support.config.ConfigFeature.TESTMODE_DIRECTORIES, dirs);
                }

            // Apply debug logging if requested via CLI flag
            if (this.debug)
                {
                builder.setFeature(org.metabit.platform.support.config.ConfigFeature.LOGLEVEL_NUMBER, 5);
                // only the internal logger reads LOGLEVEL_NUMBER; slf4j filters by its own backend's level
                builder.setFeature(org.metabit.platform.support.config.ConfigFeature.LOGGING_REDIRECT_TARGET, "stderr");
                }

            builder.setFeature(org.metabit.platform.support.config.ConfigFeature.COMMENTS_READING, true);
            builder.setFeature(org.metabit.platform.support.config.ConfigFeature.COMMENTS_WRITING, true);

            return builder;
            }
    }
}
//___EOF___
