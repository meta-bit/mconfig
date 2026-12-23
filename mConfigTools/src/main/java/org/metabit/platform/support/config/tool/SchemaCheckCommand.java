package org.metabit.platform.support.config.tool;

import org.metabit.platform.support.config.spi.LogSafe;
import picocli.CommandLine;
import picocli.CommandLine.Command;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * {@code mconfig schema check <file|dir>...}: checks schema files with the rules and the parser mConfig uses at run
 * time, without a factory. Exit code 0 if mConfig would accept every file, 1 if it would refuse one (with
 * {@code --strict} also if one has warnings), 2 if an argument does not exist.
 */
@Command(name = "check", mixinStandardHelpOptions = true,
        description = {"Check schema files the way mConfig reads them at run time.",
                "Directories are searched recursively for *.mconfig-schema.json.",
                "Exit code: 0 all accepted, 1 a file refused (with --strict: or has warnings), 2 a file or directory not found."})
public class SchemaCheckCommand implements Callable<Integer>
{
    static final int EXIT_OK      = 0;
    static final int EXIT_REFUSED = 1;
    static final int EXIT_MISSING = 2;

    @CommandLine.Parameters(arity = "1..*", paramLabel = "FILE|DIR", description = "schema files, or directories to search")
    List<Path> paths;

    @CommandLine.Option(names = {"-f", "--format"}, description = "Output format: HUMAN, JSON, YAML, TOML", defaultValue = "HUMAN")
    Main.OutputFormat format;

    @CommandLine.Option(names = {"--strict"}, description = "Treat warnings as failures (exit code 1)")
    boolean strict;

    @CommandLine.Option(names = {"-W", "--whitesmiths"}, description = "Use Moderate Whitesmiths indentation for JSON/YAML/TOML output")
    boolean whitesmiths;

    @Override
    public Integer call()
        {
        List<Path> missing = new ArrayList<>();
        List<Path> files;
        try
            {
            files = SchemaChecker.expand(paths, missing);
            }
        catch (Exception e)
            {
            System.err.println("Error: cannot search the directories ("+e.getClass().getSimpleName()+")");
            return EXIT_MISSING;
            }
        SchemaChecker checker = new SchemaChecker();
        List<SchemaChecker.FileResult> results = new ArrayList<>();
        for (Path file : files)
            { results.add(checker.check(file)); }

        if (format == Main.OutputFormat.HUMAN || format == Main.OutputFormat.CSV)
            { printHuman(results, missing); }
        else
            {
            Map<String, Object> data = toMap(results, missing);
            switch (format)
                {
                case YAML: System.out.print(OutputFormatter.toYaml(data, whitesmiths)); break;
                case TOML: System.out.print(OutputFormatter.toToml(data, whitesmiths)); break;
                default:   System.out.println(OutputFormatter.toJson(data, whitesmiths)); break;
                }
            }
        return exitCode(results, missing, strict);
        }

    static int exitCode(List<SchemaChecker.FileResult> results, List<Path> missing, boolean strict)
        {
        if (!missing.isEmpty()) return EXIT_MISSING;
        for (SchemaChecker.FileResult r : results)
            {
            if (r.status() == SchemaChecker.Status.REFUSED) return EXIT_REFUSED;
            if (strict && r.status() == SchemaChecker.Status.WARNINGS) return EXIT_REFUSED;
            }
        return EXIT_OK;
        }

    /** one line per file, its problems and warnings indented below; outside text escaped (one line stays one line). */
    static void printHuman(List<SchemaChecker.FileResult> results, List<Path> missing)
        {
        int refused = 0;
        int withWarnings = 0;
        for (Path m : missing)
            { System.out.println("NOT FOUND  "+LogSafe.text(m)); }
        for (SchemaChecker.FileResult r : results)
            {
            SchemaChecker.Status status = r.status();
            if (status == SchemaChecker.Status.REFUSED) refused++;
            if (status == SchemaChecker.Status.WARNINGS) withWarnings++;
            String label = (status == SchemaChecker.Status.OK) ? "OK       " : (status == SchemaChecker.Status.WARNINGS) ? "WARNINGS " : "REFUSED  ";
            String names = r.configNames.isEmpty() ? "" : "  ("+LogSafe.text(String.join(", ", r.configNames))+")";
            System.out.println(label+"  "+LogSafe.text(r.file)+names);
            for (SchemaChecker.Problem p : r.problems)
                {
                String where = (p.line > 0 || p.column > 0) ? "line "+p.line+", column "+p.column+": " : "";
                System.out.println("    error: "+where+LogSafe.text(p.message));
                }
            for (String w : r.warnings)
                { System.out.println("    warning: "+LogSafe.text(w)); }
            }
        System.out.println(results.size()+" file(s) checked: "+refused+" refused, "+withWarnings+" with warnings"
                +(missing.isEmpty() ? "" : ", "+missing.size()+" not found")+".");
        }

    static Map<String, Object> toMap(List<SchemaChecker.FileResult> results, List<Path> missing)
        {
        Map<String, Object> data = OutputFormatter.newLinkedMap();
        List<Map<String, Object>> files = OutputFormatter.newLinkedList();
        int refused = 0;
        int withWarnings = 0;
        for (SchemaChecker.FileResult r : results)
            {
            Map<String, Object> f = OutputFormatter.newLinkedMap();
            f.put("file", r.file.toString());
            f.put("status", r.status().name());
            f.put("configs", new ArrayList<>(r.configNames));
            List<Map<String, Object>> problems = OutputFormatter.newLinkedList();
            for (SchemaChecker.Problem p : r.problems)
                {
                Map<String, Object> pm = OutputFormatter.newLinkedMap();
                pm.put("line", p.line);
                pm.put("column", p.column);
                pm.put("message", p.message);
                problems.add(pm);
                }
            f.put("errors", problems);
            f.put("warnings", new ArrayList<>(r.warnings));
            files.add(f);
            if (r.status() == SchemaChecker.Status.REFUSED) refused++;
            if (r.status() == SchemaChecker.Status.WARNINGS) withWarnings++;
            }
        List<String> notFound = new ArrayList<>();
        for (Path m : missing)
            { notFound.add(m.toString()); }
        data.put("valid", refused == 0 && missing.isEmpty());
        data.put("checked", results.size());
        data.put("refused", refused);
        data.put("withWarnings", withWarnings);
        data.put("notFound", notFound);
        data.put("files", files);
        return data;
        }
}
//___EOF___
