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
                FactsCommand.class,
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

    /**
     * the command line as {@link #main} uses it; tests use it too, so they parse the way the tool does.
     * Unknown options and surplus arguments are reported (exit code 2), not ignored: an ignored {@code -o JSON}
     * left the output human-readable, without a message (since 0.9.2).
     *
     * @param main the instance to bind
     * @return the command line
     */
    public static CommandLine commandLine(Main main)
        {
        CommandLine cmd = new CommandLine(main);
        cmd.setCaseInsensitiveEnumValuesAllowed(true);
        return cmd;
        }

    public static void main(String[] args)
        {
        System.exit(run(args));
        }

    /**
     * what {@link #main} does, without ending the JVM.
     *
     * @param args the command line arguments
     * @return the exit code
     */
    static int run(String... args)
        {
        Main main = new Main();
        CommandLine cmd = commandLine(main);

        args = normalizeArgs(cmd, args);

        if (!applyExperimentalGate(cmd, main, args))
            { return 1; }
        return cmd.execute(args);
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
     *         True also if the command line does not parse: executing it then reports the error.
     */
    static boolean applyExperimentalGate(CommandLine cmd, Main main, String[] args)
        {
        // parse just enough to see if experimental is set
        CommandLine.ParseResult parseResult;
        try
            { parseResult = cmd.parseArgs(args); }
        catch (CommandLine.ParameterException e)
            { return true; } // cmd.execute() reports it, with the usage, exit code 2
        boolean experimental = main.commonOptions.experimental;
        if (parseResult.hasSubcommand())
            {
            // -X after the subcommand: an option of the subcommand (CommonOptions, or its own), or collected by
            // its @Unmatched field (propose-schema)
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
        /** secret directories, as {@code [SCOPE:][CONFIG=]DIR[/PREFIX*]} (MLIB-204) */
        public java.util.List<String> secretsDirs = new java.util.ArrayList<>();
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
            if (opts.secretsDirs != null) this.secretsDirs.addAll(opts.secretsDirs);
            if (main.commonOptions.secretsDirs != null) this.secretsDirs.addAll(main.commonOptions.secretsDirs);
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
            if (exclusive && paths.isEmpty() && secretsDirs.isEmpty()) throw new IllegalArgumentException("--exclusive needs at least one directory (-P, --secrets-dir) or a file.");
            for (String entry : paths)
                { splitScopedPath(entry); } // refuses an unknown scope name
            for (String entry : secretsDirs)
                { absoluteSecretsDir(entry); } // refuses an unknown scope name
            environmentDirectories(USER_DIRS_VARIABLE, System.getenv(USER_DIRS_VARIABLE), null);       // likewise
            environmentDirectories(RUNTIME_DIRS_VARIABLE, System.getenv(RUNTIME_DIRS_VARIABLE), null);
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
            return splitScopedPath(entry, null);
            }

        /**
         * as {@link #splitScopedPath(String)}, with a note if resolving changed the directory.
         *
         * @param entry {@code [SCOPE:]DIR}
         * @param notes receives the note; null: none
         * @return the scope (null: none given) and the path, absolute
         */
        static Object[] splitScopedPath(String entry, java.util.function.Consumer<String> notes)
            {
            return splitScopedPath("-P", entry, notes);
            }

        /** environment variables the CLI maps to the filesystem module's additional directories */
        static final String USER_DIRS_VARIABLE    = "MCONFIG_ADDITIONAL_USER_DIRECTORIES";
        static final String RUNTIME_DIRS_VARIABLE = "MCONFIG_ADDITIONAL_RUNTIME_DIRECTORIES";

        /**
         * the comma-separated directories of an environment variable, treated as {@code -P} entries: shell input is
         * outside data, so scope names are checked, paths made absolute and normalised, and a note says where that
         * changed the path (since 0.9.2; before, they reached the library unchanged). Empty entries are skipped
         * (an empty path would be the working directory).
         *
         * @param variable the variable's name, for messages
         * @param value    its value; may be null
         * @param notes    receives the notes; null: none
         * @return the entries for the setting, {@code [SCOPE:]ABSOLUTE_DIR}
         * @throws IllegalArgumentException for an unknown scope name
         */
        static java.util.List<String> environmentDirectories(String variable, String value, java.util.function.Consumer<String> notes)
            {
            java.util.List<String> result = new java.util.ArrayList<>();
            if (value == null)
                { return result; }
            for (String entry : value.split(","))
                {
                String trimmed = entry.trim();
                if (!trimmed.isEmpty())
                    { result.add(scopedDirectory("$"+variable, trimmed, notes)); }
                }
            return result;
            }

        /** a {@code [SCOPE:]DIR} entry as given to the setting, with its directory absolute and normalised */
        static String scopedDirectory(String option, String entry, java.util.function.Consumer<String> notes)
            {
            Object[] scoped = splitScopedPath(option, entry, notes);
            return (scoped[0] != null) ? ((org.metabit.platform.support.config.ConfigScope) scoped[0]).name()+":"+scoped[1] : (String) scoped[1];
            }

        /**
         * as {@link #splitScopedPath(String, java.util.function.Consumer)}, naming the option or variable in the note.
         */
        static Object[] splitScopedPath(String option, String entry, java.util.function.Consumer<String> notes)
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
            return new Object[]{scope, resolveDirectory(option, entry, path, notes)};
            }

        /**
         * a directory given on the command line, made absolute and normalized ({@code ..} resolved). The library
         * refuses {@code ..} in directories from its settings, which may come from outside data; here the operator
         * typed the path, so the CLI resolves it, and says so where the result differs from what was typed.
         *
         * @param option the option, for the note
         * @param entry  the option's whole value, for the note
         * @param dir    the directory part of the value
         * @param notes  receives a note if the resolved directory differs from {@code dir}; null: no note
         * @return the absolute, normalized directory
         */
        static String resolveDirectory(String option, String entry, String dir, java.util.function.Consumer<String> notes)
            {
            java.nio.file.Path given = java.nio.file.Paths.get(dir);
            java.nio.file.Path resolved = given.toAbsolutePath().normalize();
            if ((notes != null) && !resolved.equals(given))
                { notes.accept("Note: "+option+" \""+entry+"\" uses the directory "+resolved); }
            return resolved.toString();
            }

        /**
         * a {@code --secrets-dir} entry with its directory made absolute, as {@code -P} does; the library accepts only
         * absolute paths in {@code MOUNTED_SECRETS_DIRECTORIES}.
         *
         * @param entry {@code [SCOPE:][CONFIG=]DIR[/PREFIX*]}; a single letter before the colon is a Windows drive
         * @return the entry for the setting
         */
        static String absoluteSecretsDir(String entry)
            {
            return absoluteSecretsDir(entry, null);
            }

        /**
         * as {@link #absoluteSecretsDir(String)}, with a note if resolving changed the directory.
         *
         * @param entry {@code [SCOPE:][CONFIG=]DIR[/PREFIX*]}
         * @param notes receives the note; null: none
         * @return the entry for the setting
         */
        static String absoluteSecretsDir(String entry, java.util.function.Consumer<String> notes)
            {
            String rest = entry.trim();
            String scopePart = "";
            int colon = rest.indexOf(':');
            if ((colon > 1) && rest.substring(0, colon).matches("\\w+"))
                {
                java.util.List<org.metabit.platform.support.config.ConfigScope> parsed = parseScopes(rest.substring(0, colon));
                if (parsed == null || parsed.size() != 1)
                    throw new IllegalArgumentException("unknown scope \""+rest.substring(0, colon)+"\" in secrets directory \""+entry+"\"; valid: "
                            +java.util.Arrays.toString(org.metabit.platform.support.config.ConfigScope.values()));
                scopePart = parsed.get(0).name()+":";
                rest = rest.substring(colon+1);
                }
            String configPart = "";
            int eq = rest.indexOf('=');
            if ((eq > 0) && rest.substring(0, eq).trim().matches("[a-zA-Z0-9._\\-]+(?: [a-zA-Z0-9._\\-]+)*"))
                {
                configPart = rest.substring(0, eq).trim()+"=";
                rest = rest.substring(eq+1).trim();
                }
            String filePrefix = null; // the last segment with its '*'; not a valid path segment on Windows
            int star = rest.indexOf('*');
            if (star >= 0)
                {
                if (star != rest.length()-1)
                    throw new IllegalArgumentException("secrets directory \""+entry+"\": only a single trailing '*' is allowed, as a file-name prefix");
                if (configPart.isEmpty())
                    throw new IllegalArgumentException("secrets directory \""+entry+"\": a file-name prefix needs a configuration, CONFIG=DIR/PREFIX*");
                int sep = Math.max(rest.lastIndexOf('/'), rest.lastIndexOf(java.io.File.separatorChar));
                filePrefix = rest.substring(sep+1);
                if (sep < 0)
                    rest = ".";
                else if (sep == 0)
                    rest = rest.substring(0, 1);
                else if ((sep == 2) && (rest.charAt(1) == ':')) // C:\* - C: alone would be drive-relative
                    rest = rest.substring(0, 3);
                else
                    rest = rest.substring(0, sep);
                }
            String dir = resolveDirectory("--secrets-dir", entry, rest, notes);
            if (filePrefix != null)
                { dir = dir.endsWith(java.io.File.separator) ? dir+filePrefix : dir+java.io.File.separator+filePrefix; }
            return scopePart+configPart+dir;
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

            // additional directories from the shell environment (CLI-only mapping): outside data, treated as -P is
            // (scope names checked, absolute and normalised, a note where that changes the path; since 0.9.2)
            java.util.List<String> userDirs = environmentDirectories(USER_DIRS_VARIABLE, System.getenv(USER_DIRS_VARIABLE), System.err::println);
            if (!userDirs.isEmpty())
                {
                builder.setFeature(org.metabit.platform.support.config.source.filesystem.FilesystemFeatures.ADDITIONAL_USER_DIRECTORIES, userDirs);
                }

            // -P directories first (highest within their scope), then those from the environment
            java.util.List<String> runtimeDirs = new java.util.ArrayList<>();
            for (String entry : paths)
                {
                runtimeDirs.add(scopedDirectory("-P", entry, System.err::println));
                }
            runtimeDirs.addAll(environmentDirectories(RUNTIME_DIRS_VARIABLE, System.getenv(RUNTIME_DIRS_VARIABLE), System.err::println));
            if (!runtimeDirs.isEmpty())
                {
                builder.setFeature(org.metabit.platform.support.config.source.filesystem.FilesystemFeatures.ADDITIONAL_RUNTIME_DIRECTORIES, runtimeDirs);
                }
            // --secrets-dir: declared secret directories (MLIB-204)
            if (!secretsDirs.isEmpty())
                {
                java.util.List<String> declared = new java.util.ArrayList<>();
                for (String entry : secretsDirs)
                    { declared.add(absoluteSecretsDir(entry, System.err::println)); }
                builder.setFeature(org.metabit.platform.support.config.source.mounted.MountedSecretsFeatures.DIRECTORIES, declared);
                }
            if (exclusive)
                {
                // only the given directories: no standard directories, and no other storage (env vars, JAR, registry)
                builder.setFeature(org.metabit.platform.support.config.source.filesystem.FilesystemFeatures.NO_DEFAULT_DIRECTORIES, true);
                builder.setFeature(org.metabit.platform.support.config.ConfigFeature.STORAGE_TYPE_PRIORITIES, secretsDirs.isEmpty()
                        ? java.util.Collections.singletonList("files")
                        : java.util.Arrays.asList(org.metabit.platform.support.config.source.mounted.MountedSecretsFeatures.DECLARED_STORAGE_ID, "files"));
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
