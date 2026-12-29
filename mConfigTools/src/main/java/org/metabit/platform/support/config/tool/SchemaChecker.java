package org.metabit.platform.support.config.tool;

import org.metabit.platform.support.config.impl.source.filesystem.FilesystemConfigSchemaProvider;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.schema.ConfigSchemaException;
import org.metabit.platform.support.config.source.filesystem.FilesystemFeatures;
import org.metabit.platform.support.config.spi.ConfigToolContexts;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * checks schema files the way mConfig reads them at run time: the same file rules (regular file, size limit, UTF-8)
 * and the same parser, without a factory. Collects every problem of a file, and the warnings the parser gives.
 * <p>
 * No file content goes into a result where a secret could be affected: a file that mentions {@code SECRET} anywhere
 * gets line, column and the kind of problem only, never the parser's text, which may quote a value.
 */
final class SchemaChecker
{
    static final String SCHEMA_FILE_SUFFIX = ".mconfig-schema.json";

    enum Status
    {OK, WARNINGS, REFUSED}

    /** one problem: line and column 0 if it concerns the file or schema as a whole. */
    static final class Problem
    {
        final int    line;
        final int    column;
        final String message;

        Problem(int line, int column, String message)
            {
            this.line = line;
            this.column = column;
            this.message = message;
            }
    }

    /** the result for one file. */
    static final class FileResult
    {
        final Path          file;
        final List<String>  configNames = new ArrayList<>(); // the configurations the schema is for
        final List<Problem> problems    = new ArrayList<>(); // refusal reasons
        final List<String>  warnings    = new ArrayList<>();

        FileResult(Path file) { this.file = file; }

        Status status()
            {
            if (!problems.isEmpty()) return Status.REFUSED;
            return warnings.isEmpty() ? Status.OK : Status.WARNINGS;
            }
    }

    private final long maxBytes;

    SchemaChecker()
        {
        this(((Number) FilesystemFeatures.MAX_SIZE.getDefaultValue()).longValue());
        }

    SchemaChecker(long maxBytes)
        {
        this.maxBytes = maxBytes;
        }

    /**
     * the files to check: a file as given (whatever its name), a directory searched recursively for schema files.
     *
     * @param arguments files and directories
     * @param missing   receives the arguments that do not exist
     * @return the files, directories expanded in sorted order
     * @throws IOException if a directory cannot be walked
     */
    static List<Path> expand(List<Path> arguments, List<Path> missing) throws IOException
        {
        List<Path> files = new ArrayList<>();
        for (Path argument : arguments)
            {
            if (Files.isDirectory(argument))
                {
                try (Stream<Path> walk = Files.walk(argument))
                    {
                    files.addAll(walk.filter(p->p.getFileName().toString().endsWith(SCHEMA_FILE_SUFFIX))
                            .filter(p->!Files.isDirectory(p))
                            .sorted()
                            .collect(Collectors.toList()));
                    }
                }
            else if (Files.exists(argument))
                {
                files.add(argument);
                }
            else
                {
                missing.add(argument);
                }
            }
        return files;
        }

    /**
     * @param file the schema file
     * @return what mConfig would make of it
     */
    FileResult check(Path file)
        {
        FileResult result = new FileResult(file);
        String fileName = file.getFileName().toString();
        if (!fileName.endsWith(SCHEMA_FILE_SUFFIX))
            {
            result.warnings.add("the file name does not end in "+SCHEMA_FILE_SUFFIX+"; mConfig does not look for it at run time");
            }
        String json;
        try
            {
            json = FilesystemConfigSchemaProvider.readSchemaFile(file, maxBytes);
            }
        catch (FilesystemConfigSchemaProvider.SchemaFileRefusedException e)
            {
            result.problems.add(new Problem(0, 0, e.getReason()));
            return result;
            }
        catch (IOException e)
            {
            result.problems.add(new Problem(0, 0, "cannot be read ("+e.getClass().getSimpleName()+")"));
            return result;
            }
        boolean secretMayBeAffected = json.toUpperCase(Locale.ROOT).contains("SECRET");

        CollectingLogger logger = new CollectingLogger();
        ConfigFactoryContext ctx = ConfigToolContexts.standalone(FactorySettings.of(Collections.emptyMap()), logger);
        try
            {
            Map<String, ConfigSchema> schemas = ConfigSchema.fromJSON(json, ctx);
            for (String name : new TreeSet<>(schemas.keySet()))
                {
                result.configNames.add(name.isEmpty() ? configNameOf(fileName) : name);
                }
            }
        catch (ConfigSchemaException e)
            {
            if (e.getLine() > 0 || e.getColumn() > 0)
                {
                // a syntax error: the parser's text may quote the file
                String message = secretMayBeAffected
                        ? "not valid JSON (details withheld: the file mentions SECRET)"
                        : "not valid JSON: "+describe(e.getCause() != null ? e.getCause() : e).replaceFirst(" at \\d+:\\d+$", "");
                result.problems.add(new Problem(e.getLine(), e.getColumn(), message));
                }
            else
                {
                // mConfig's own refusal reasons name keys and properties, not values
                for (String problem : e.getProblems())
                    { result.problems.add(new Problem(0, 0, problem)); }
                }
            }
        catch (Exception e)
            {
            // e.g. a value a schema property does not accept; such a message may quote it
            String message = secretMayBeAffected
                    ? "refused: "+e.getClass().getSimpleName()+" (details withheld: the file mentions SECRET)"
                    : "refused: "+describe(e);
            result.problems.add(new Problem(0, 0, message));
            }
        result.warnings.addAll(logger.warnings);
        return result;
        }

    /** the innermost useful message of an exception chain. */
    private static String describe(Throwable t)
        {
        Throwable cause = t;
        while (cause.getCause() != null && cause.getCause() != cause)
            { cause = cause.getCause(); }
        String message = cause.getMessage();
        return (message == null || message.isEmpty()) ? cause.getClass().getSimpleName() : message;
        }

    private static String configNameOf(String fileName)
        {
        return fileName.endsWith(SCHEMA_FILE_SUFFIX) ? fileName.substring(0, fileName.length()-SCHEMA_FILE_SUFFIX.length()) : fileName;
        }

    /** keeps what the parser warns about (and errors), drops the rest. */
    static final class CollectingLogger implements ConfigLoggingInterface
    {
        final List<String> warnings = new ArrayList<>();

        private static String format(String format, Object... arguments)
            {
            StringBuilder sb = new StringBuilder();
            int argument = 0;
            int from = 0;
            int at;
            while ((at = format.indexOf("{}", from)) >= 0)
                {
                sb.append(format, from, at);
                sb.append((arguments != null && argument < arguments.length) ? String.valueOf(arguments[argument++]) : "{}");
                from = at+2;
                }
            sb.append(format.substring(from));
            return sb.toString();
            }

        @Override public String getServiceModuleName() { return "schema-check"; }
        @Override public int getServiceModulePriority() { return 0; }
        @Override public boolean init(FactorySettings settings) { return true; }
        @Override public void exit() { }

        @Override public void error(String msg) { warnings.add(msg); }
        @Override public void error(String msg, Throwable t) { warnings.add(msg); }
        @Override public void error(String format, Object... arguments) { warnings.add(format(format, arguments)); }
        @Override public void warn(String msg) { warnings.add(msg); }
        @Override public void warn(String msg, Throwable t) { warnings.add(msg); }
        @Override public void warn(String format, Object... arguments) { warnings.add(format(format, arguments)); }
        @Override public void info(String msg) { }
        @Override public void info(String msg, Throwable t) { }
        @Override public void info(String format, Object... arguments) { }
        @Override public void debug(String msg) { }
        @Override public void debug(String msg, Throwable t) { }
        @Override public void debug(String format, Object... arguments) { }
        @Override public void trace(String msg) { }
        @Override public void trace(String msg, Throwable t) { }
        @Override public void trace(String format, Object... arguments) { }
        @Override public boolean isErrorEnabled() { return true; }
        @Override public boolean isWarnEnabled() { return true; }
        @Override public boolean isInfoEnabled() { return false; }
        @Override public boolean isDebugEnabled() { return false; }
        @Override public boolean isTraceEnabled() { return false; }
    }
}
//___EOF___
