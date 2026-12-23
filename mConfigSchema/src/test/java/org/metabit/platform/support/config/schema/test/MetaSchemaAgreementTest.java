package org.metabit.platform.support.config.schema.test;

import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.schema.impl.ext.JsonConfigSchemaParser;
import org.metabit.platform.support.config.spi.ConfigToolContexts;
import org.mockito.invocation.Invocation;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * the meta-schema for schema files and the parser agree (since 0.9.1): every file the meta-schema accepts, mConfig
 * accepts. The meta-schema promises this in its description; editors and CI jobs rely on it.
 * <p>
 * The other direction does not hold, by design: mConfig also reads property names and values in other case and
 * ignores unknown properties with a warning, the meta-schema accepts the canonical form only.
 * <p>
 * The meta-schema is read from this module's JAR (copied there by the build from
 * {@code documentation/src/site/markdown/schemas/}, where the documentation site publishes it), so the test checks
 * what ships. Cases: generated single-entry and named schemas covering every property with values of the right and
 * the wrong kind, hand-written files ({@code src/test/resources/metaschema/}), and the schema files of this
 * repository.
 */
public class MetaSchemaAgreementTest
{
    static final String META_SCHEMA_RESOURCE = "/META-INF/mconfig/mconfig-schema.meta.json";

    private static final String[] TYPES = {null, "STRING", "NUMBER", "BOOLEAN", "BYTES", "MULTIPLE_STRINGS", "ENUM",
            "ENUM_SET", "URI", "FILEPATH", "DATE", "TIME", "DATETIME", "DURATION"};

    private static final String[] SCALARS_AND_MORE = {"\"x\"", "\"\"", "0", "1", "-1", "1.0", "1.5", "true", "false",
            "null", "[]", "{}"};

    private static Schema metaSchema;

    @BeforeAll
    static void loadMetaSchema() throws IOException
        {
        try (InputStream in = JsonConfigSchemaParser.class.getResourceAsStream(META_SCHEMA_RESOURCE))
            {
            assertNotNull(in, "the meta-schema is missing from the JAR: " + META_SCHEMA_RESOURCE
                    + " (the build copies it from documentation/src/site/markdown/schemas)");
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            metaSchema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_7).getSchema(text);
            }
        }

    // ------------------------------------------------------------------ the two judges

    /** how meta-schema and parser judge one file. */
    static final class Verdict
    {
        final String       json;
        final List<String> metaErrors;
        final String       parserRefusal; // null: accepted
        final List<String> parserWarnings;

        Verdict(String json, List<String> metaErrors, String parserRefusal, List<String> parserWarnings)
            {
            this.json = json;
            this.metaErrors = metaErrors;
            this.parserRefusal = parserRefusal;
            this.parserWarnings = parserWarnings;
            }

        boolean metaAccepts()   { return metaErrors.isEmpty(); }
        boolean parserAccepts() { return parserRefusal == null; }

        /** a crash is never a refusal: whatever the input, the parser refuses with a reason. */
        boolean parserCrashed()
            {
            return parserRefusal != null && !parserRefusal.startsWith("ConfigSchemaException")
                    && !parserRefusal.startsWith("ConfigException");
            }

        @Override
        public String toString()
            {
            return json + "\n      meta-schema: " + (metaAccepts() ? "accepts" : "refuses " + metaErrors)
                    + "\n      parser:      " + (parserAccepts() ? "accepts" + (parserWarnings.isEmpty() ? "" : ", warns " + parserWarnings) : "refuses: " + parserRefusal);
            }
    }

    static Verdict judge(String json)
        {
        List<String> metaErrors;
        try
            {
            metaErrors = metaSchema.validate(json, InputFormat.JSON).stream()
                    .map(e -> e.getInstanceLocation() + " " + e.getMessage()).collect(Collectors.toList());
            }
        catch (RuntimeException e)
            {
            // not JSON: the generator writes valid JSON only, the hand-written files may not
            metaErrors = List.of("not JSON: " + e.getClass().getSimpleName());
            }
        ConfigLoggingInterface logger = mock(ConfigLoggingInterface.class);
        String refusal = null;
        try
            {
            JsonConfigSchemaParser.parseJSON(json, ConfigToolContexts.standalone(null, logger));
            }
        catch (Exception e)
            {
            refusal = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
        List<String> warnings = new ArrayList<>();
        for (Invocation call : mockingDetails(logger).getInvocations())
            {
            String method = call.getMethod().getName();
            if (method.equals("warn") || method.equals("error"))
                { warnings.add(String.valueOf(call.getArguments()[0])); }
            }
        return new Verdict(json, metaErrors, refusal, warnings);
        }

    // ------------------------------------------------------------------ generated cases

    /** one schema entry per TYPE (and none) for each property with each value, plus combinations and named schemas. */
    static List<String> generatedCases()
        {
        Map<String, String[]> values = new LinkedHashMap<>();
        values.put("DESCRIPTION", new String[]{"\"d\"", "\"\"", "{\"en\": \"d\", \"de\": \"d\"}", "{\"en\": 1}", "{\"en\": {}}", "{}", "1", "true", "[]", "[\"d\"]", "null"});
        values.put("DEFAULT", concat(SCALARS_AND_MORE, "\"PT30S\"", "\"2020-01-01\"", "\"12:00\"", "\"2020-01-01T00:00:00Z\"",
                "\"file:/x\"", "\"A\"", "\"A,B\"", "\"dGVzdA==\"", "99999999999999999999", "1e400",
                "[\"a\", \"b\"]", "[1, true]", "[\"\"]", "[[1]]", "[{}]", "[null]", "{\"a\": 1}"));
        values.put("PATTERN", new String[]{"\"^a+$\"", "\"[\"", "\"(\"", "\"\"", "\"[1, 10]\"", "\"[10, 1]\"", "\"(0,1]\"",
                "\"[1,\"", "\"uint16\"", "\"int8\"", "\"port\"", "\"email\"", "\"size\"", "\"duration\"", "\"A|B\"", "\"A|\"",
                "\"|\"", "\"nonsense\"", "\"(0,1]\\n\"", "\"[1, 10]\\n\"", "\"( 0 , 1 ]\"", "\"(a,b]\"", "\"[1,10]x\"",
                "\"a{,3}\"", "\"\\\\p{L}+\"", "\"a*+\"", "\"(?<n>x)\"", "\"\\\\\"", "\"  \"", "1", "true", "[]", "{}", "null"});
        values.put("SECRET", new String[]{"true", "false", "\"true\"", "1", "null", "[]", "{}"});
        values.put("HIDDEN", new String[]{"true", "false", "\"false\"", "0", "null"});
        values.put("WRITE_SCOPE", new String[]{"\"USER\"", "\"POLICY\"", "\"PRODUCT\"", "\"user\"", "\" USER \"", "\"NOPE\"", "\"\"", "1", "[\"USER\"]", "null"});
        values.put("ON_INVALID", new String[]{"\"FAIL\"", "\"FALLBACK\"", "\"fail\"", "\" FAIL\"", "\"NOPE\"", "\"\"", "1", "true", "null"});
        values.put("ARITY", new String[]{"\"0\"", "\"1\"", "\"3\"", "\"0..1\"", "\"1..5\"", "\"5..1\"", "\"0..0\"", "\"1..*\"",
                "\"1..n\"", "\"1..N\"", "\"0..*\"", "\"*\"", "\"..\"", "\"1..\"", "\"..5\"", "\"1..5..9\"", "\"-1\"", "\"1..-1\"",
                "\"1..-2\"", "\" 1\"", "\"1 .. 5\"", "\"\"", "\"x\"", "\"2147483647\"", "\"2147483648\"", "\"1..2147483648\"",
                "\"99999999999999999999\"", "\"999999999\"", "\"1000000000\"", "\"01\"", "\"\\u0661\"", "\"1\\n\"",
                "0", "1", "-1", "2147483647", "2147483648", "99999999999999999999", "1.0", "1.5", "true", "null", "[]", "{}"});
        values.put("MINARITY", new String[]{"0", "1", "-1", "2147483647", "2147483648", "99999999999999999999", "1.0", "1e0", "2.50e1", "1.5", "1e400", "\"1\"", "true", "null"});
        values.put("MAXARITY", new String[]{"-1", "-2", "0", "1", "2147483647", "2147483648", "1.0", "\"1\"", "true", "null"});
        values.put("FLAGS", new String[]{"[]", "[\"MANDATORY\"]", "[\"SECRET\"]", "[\"MANDATORY\", \"MANDATORY\"]", "[\"mandatory\"]",
                "[\"READ_ONLY\"]", "[\"WRITE_ONLY\"]", "[\"SENSITIVE\"]", "[\"NOPE\"]", "[\"\"]", "[1]", "[null]", "[[]]",
                "\"MANDATORY\"", "true", "{}", "null"});
        values.put("MANDATORY", new String[]{"{}", "true", "false", "\"x\"", "1", "[]", "null", "{\"NOPE\": true}", "{\"exists\": true}",
                "{\"SCHEME\": \"https\"}", "{\"REQUIRE_PATH\": true}", "{\"UNIT\": \"ms\"}"});
        values.put("SCOPES", new String[]{"[\"USER\"]", "[]"});
        values.put("TYPE", new String[]{"\"string\"", "\" STRING \"", "\"NOPE\"", "\"\"", "\"SECRET\"", "1", "true", "[]", "{}", "null"});
        values.put("KEY", new String[]{"\"\"", "\" \"", "\"/\"", "\"/a\"", "\"a/\"", "\"a//b\"", "\"a.b\"", "\"a b\"",
                "\"\\u0000\"", "\"\\n\"", "1", "true", "null", "[]", "{}"});
        // other entry properties: annotations, typos, documented markers, and properties of a newer edition
        values.put("x-note", new String[]{"\"n\"", "1", "{\"KEY\": \"z\"}", "[[1]]", "null"});
        values.put("$comment", new String[]{"\"c\"", "{}"});
        values.put("NAME", new String[]{"\"q\""});
        values.put("SECERT", new String[]{"true"});
        values.put("SENSITIVE", new String[]{"true"});
        values.put("READ_ONLY", new String[]{"true"});
        values.put("IS_SECRET", new String[]{"true"});
        values.put("UNIT", new String[]{"\"ms\""});
        values.put("EXISTS", new String[]{"true"});
        values.put("key", new String[]{"\"k2\""});
        values.put("type", new String[]{"\"STRING\""});

        String[] blockKeys = {"EXISTS", "IS_DIRECTORY", "IS_FILE", "CAN_WRITE", "AFTER", "BEFORE", "REQUIRE_OFFSET"};
        String[] blockValues = {"true", "false", "\"true\"", "\"now\"", "\"NOW\"", "\"2020-01-01\"", "\"12:00\"",
                "\"2020-01-01T00:00:00Z\"", "\"2020-01-01T00:00:00\"", "\"garbage\"", "\"\"", "1", "null", "{}", "[]"};

        List<String> cases = new ArrayList<>();
        for (String type : TYPES)
            {
            String typeMember = (type == null) ? "" : ", \"TYPE\": \"" + type + "\"";
            for (Map.Entry<String, String[]> property : values.entrySet())
                {
                for (String value : property.getValue())
                    {
                    if (property.getKey().equals("KEY"))
                        { cases.add("[{\"KEY\": " + value + typeMember + "}]"); }
                    else if (property.getKey().equals("TYPE"))
                        { cases.add("[{\"KEY\": \"k\", \"TYPE\": " + value + "}]"); }
                    else
                        { cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"" + property.getKey() + "\": " + value + "}]"); }
                    }
                }
            for (String blockKey : blockKeys)
                {
                for (String value : blockValues)
                    {
                    cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"MANDATORY\": {\"" + blockKey + "\": " + value + "}}]");
                    }
                }
            // the whole temporal or path block at once, and a block key next to an unknown one
            cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"MANDATORY\": {\"AFTER\": \"2020-01-01\", \"BEFORE\": \"2010-01-01\"}}]");
            cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"MANDATORY\": {\"AFTER\": \"now\", \"BEFORE\": \"now\", \"REQUIRE_OFFSET\": true}}]");
            cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"MANDATORY\": {\"EXISTS\": true, \"IS_DIRECTORY\": true, \"IS_FILE\": true, \"CAN_WRITE\": true}}]");
            cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"MANDATORY\": {\"EXISTS\": true, \"NOPE\": true}}]");
            // properties that depend on each other
            cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"SECRET\": true, \"FLAGS\": [\"SECRET\"]}]");
            cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"SECRET\": false, \"FLAGS\": [\"SECRET\"]}]");
            cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"SECRET\": true, \"FLAGS\": [\"MANDATORY\", \"SECRET\"]}]");
            cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"SECRET\": true, \"DEFAULT\": \"x\"}]");
            cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"FLAGS\": [\"MANDATORY\"], \"DEFAULT\": \"x\"}]");
            cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"MINARITY\": 3, \"MAXARITY\": 1}]");
            cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"MINARITY\": 1, \"MAXARITY\": 3, \"ARITY\": \"5\"}]");
            cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"ARITY\": \"1..5\", \"MINARITY\": 7}]");
            cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"PATTERN\": \"A|B\", \"DEFAULT\": \"C\"}]");
            cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"PATTERN\": \"A|B\", \"DEFAULT\": [\"A\", \"C\"]}]");
            cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"PATTERN\": \"[1, 10]\", \"DEFAULT\": 11}]");
            cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"ON_INVALID\": \"FAIL\", \"DEFAULT\": \"x\"}]");
            cases.add("[{\"KEY\": \"k\"" + typeMember + ", \"WRITE_SCOPE\": \"POLICY\", \"SECRET\": true}]");
            }

        // several entries in one schema
        cases.add("[{\"KEY\": \"a\"}, {\"KEY\": \"a\"}]");
        cases.add("[{\"KEY\": \"a\", \"TYPE\": \"NUMBER\"}, {\"KEY\": \"a\", \"TYPE\": \"BOOLEAN\"}]");
        cases.add("[{\"KEY\": \"a\"}, {\"KEY\": \"a/b\"}]");
        cases.add("[{\"KEY\": \"a\", \"SECRET\": true}, {\"KEY\": \"a\"}]");
        cases.add("[{\"KEY\": \"a\"}, {\"KEY\": \"b\", \"FLAGS\": [\"SECRET\"]}]");
        cases.add("[{\"KEY\": \"a\"}, {}]");

        // shapes
        cases.add("[]");
        cases.add("{}");
        cases.add("[[{\"KEY\": \"a\"}]]");
        cases.add("[{\"NAME\": \"n\", \"ENTRIES\": [{\"KEY\": \"a\"}]}]");
        cases.add("{\"n\": [{\"KEY\": \"a\"}]}");
        cases.add("{\"n\": {\"NAME\": \"n\", \"ENTRIES\": [{\"KEY\": \"a\"}]}}");
        cases.add("{\"a\": {\"TYPE\": \"STRING\"}}");
        cases.add("{\"KEY\": \"a\"}");
        cases.add("\"x\"");
        cases.add("1");
        cases.add("null");

        // named schemas: each root member with each value
        String entries = "\"ENTRIES\": [{\"KEY\": \"a\"}]";
        Map<String, String[]> rootValues = new LinkedHashMap<>();
        rootValues.put("NAME", new String[]{"\"n\"", "\"\"", "\" \"", "\"a/b\"", "1", "true", "null", "[]", "{}"});
        rootValues.put("VERSION", new String[]{"\"1.2.0\"", "\"\"", "\"x\"", "1", "1.5", "true", "null", "[]", "{}"});
        rootValues.put("EDITION", new String[]{"1", "2", "0", "-1", "1.0", "1e0", "0.1e1", "1.5", "99999999999999999999", "\"1\"", "true", "null", "[]"});
        rootValues.put("$schema", new String[]{"\"https://example.org/x\"", "1"});
        rootValues.put("$comment", new String[]{"\"c\""});
        rootValues.put("x-owner", new String[]{"\"ops\"", "{\"KEY\": \"z\"}", "{\"ENTRIES\": []}", "[{\"KEY\": \"z\"}]"});
        rootValues.put("FOO", new String[]{"1"});
        rootValues.put("name", new String[]{"\"n\""});
        rootValues.put("KEY", new String[]{"\"z\""});
        for (Map.Entry<String, String[]> member : rootValues.entrySet())
            {
            for (String value : member.getValue())
                {
                cases.add("{\"" + member.getKey() + "\": " + value + ", " + entries + "}");
                cases.add("{" + entries + ", \"" + member.getKey() + "\": " + value + "}");
                }
            }
        for (String value : new String[]{"[]", "{}", "[{}]", "[1]", "[[]]", "\"x\"", "null", "[{\"KEY\": \"a\"}, {\"KEY\": \"b\", \"TYPE\": \"NUMBER\"}]"})
            {
            cases.add("{\"NAME\": \"n\", \"ENTRIES\": " + value + "}");
            }
        cases.add("{\"NAME\": \"n\"}");
        cases.add("{\"NAME\": \"n\", \"entries\": [{\"KEY\": \"a\"}]}");
        cases.add("{\"NAME\": \"n\", \"ENTRIES\": [{\"KEY\": \"a\"}], \"EDITION\": 1, \"VERSION\": \"1\", \"$schema\": \"s\", \"x-a\": 1}");
        return cases;
        }

    private static String[] concat(String[] first, String... more)
        {
        String[] all = Arrays.copyOf(first, first.length + more.length);
        System.arraycopy(more, 0, all, first.length, more.length);
        return all;
        }

    @Test
    void everyGeneratedFileTheMetaSchemaAcceptsIsAcceptedByTheParser()
        {
        List<Verdict> verdicts = generatedCases().stream().map(MetaSchemaAgreementTest::judge).collect(Collectors.toList());
        List<Verdict> disagreements = verdicts.stream().filter(v -> v.metaAccepts() && !v.parserAccepts()).collect(Collectors.toList());
        List<Verdict> crashes = verdicts.stream().filter(Verdict::parserCrashed).collect(Collectors.toList());

        // a meta-schema that accepts nothing, or a parser that accepts everything, would pass the check below
        long metaAccepted = verdicts.stream().filter(Verdict::metaAccepts).count();
        long parserRefused = verdicts.stream().filter(v -> !v.parserAccepts()).count();
        assertTrue(metaAccepted > 500, "the meta-schema accepts only " + metaAccepted + " of " + verdicts.size() + " cases");
        assertTrue(parserRefused > 500, "the parser refuses only " + parserRefused + " of " + verdicts.size() + " cases");

        assertTrue(disagreements.isEmpty(), disagreements.size() + " of " + verdicts.size()
                + " files are accepted by the meta-schema, but refused by mConfig:\n  " + join(disagreements));
        assertTrue(crashes.isEmpty(), crashes.size() + " files make the parser fail without a reason:\n  " + join(crashes));
        }

    @Test
    void handWrittenFilesAreJudgedAsExpected() throws IOException
        {
        // both-accept: canonical files; both-refuse: files no mConfig accepts; parser-only: files mConfig reads,
        // which the meta-schema flags as not canonical (other case, unknown properties)
        Path base = Paths.get("src/test/resources/metaschema");
        List<String> wrong = new ArrayList<>();
        int count = 0;
        for (String expectation : new String[]{"both-accept", "both-refuse", "parser-only"})
            {
            for (Path file : listJson(base.resolve(expectation)))
                {
                count++;
                Verdict v = judge(Files.readString(file));
                boolean asExpected;
                switch (expectation)
                    {
                    case "both-accept": asExpected = v.metaAccepts() && v.parserAccepts(); break;
                    case "both-refuse": asExpected = !v.metaAccepts() && !v.parserAccepts() && !v.parserCrashed(); break;
                    default:            asExpected = !v.metaAccepts() && v.parserAccepts(); break;
                    }
                if (!asExpected)
                    { wrong.add(expectation + "/" + file.getFileName() + ": " + v); }
                }
            }
        assertTrue(count >= 15, "only " + count + " hand-written files found under " + base.toAbsolutePath());
        assertTrue(wrong.isEmpty(), String.join("\n  ", wrong));
        }

    /**
     * shipped schemas (module bootstrap schemas, examples) are canonical: both accept them. Test resources may use
     * other case on purpose, to test the parser's leniency; for them only the agreement holds.
     */
    @Test
    void schemaFilesOfThisRepositoryAgree() throws IOException
        {
        Path root = Paths.get("..").toAbsolutePath().normalize();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(root))
            {
            files = walk.filter(p -> p.getFileName().toString().endsWith(".mconfig-schema.json"))
                        .filter(p -> !root.relativize(p).toString().matches("(^|.*/)(target|\\.claude|\\.git|node_modules)/.*"))
                        .sorted().collect(Collectors.toList());
            }
        assertTrue(files.size() >= 10, "only " + files.size() + " schema files found under " + root);
        List<String> wrong = new ArrayList<>();
        int shipped = 0;
        for (Path file : files)
            {
            String relative = root.relativize(file).toString().replace('\\', '/');
            boolean isShipped = relative.contains("/src/main/") || relative.startsWith("examples/");
            Verdict v = judge(Files.readString(file));
            if (isShipped)
                { shipped++; }
            if (isShipped ? !(v.metaAccepts() && v.parserAccepts()) : (v.metaAccepts() && !v.parserAccepts()))
                { wrong.add(relative + (isShipped ? " (shipped)" : "") + ": " + v); }
            }
        assertTrue(shipped >= 5, "only " + shipped + " shipped schema files found under " + root);
        assertTrue(wrong.isEmpty(), String.join("\n  ", wrong));
        }

    private static List<Path> listJson(Path dir) throws IOException
        {
        try (Stream<Path> list = Files.list(dir))
            { return list.filter(p -> p.toString().endsWith(".json")).sorted().collect(Collectors.toList()); }
        }

    private static String join(List<Verdict> verdicts)
        {
        return verdicts.stream().map(Verdict::toString).collect(Collectors.joining("\n  "));
        }
}
//___EOF___
