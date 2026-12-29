package org.metabit.platform.support.config.tool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** {@code mconfig schema check}: what mConfig would make of a schema file, every problem named, no secret content shown. */
class SchemaCheckerTest
{
    @TempDir
    Path dir;

    private Path write(String name, String content) throws IOException
        {
        Path file = dir.resolve(name);
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        return file;
        }

    @Test
    void acceptedSchemaNamesItsConfiguration() throws IOException
        {
        Path file = write("network.mconfig-schema.json", "[ { \"KEY\": \"server/port\", \"TYPE\": \"NUMBER\", \"DEFAULT\": \"8080\" } ]");
        SchemaChecker.FileResult r = new SchemaChecker().check(file);
        assertEquals(SchemaChecker.Status.OK, r.status(), ()->"problems "+r.problems.size()+", warnings "+r.warnings);
        assertEquals(Collections.singletonList("network"), r.configNames);
        }

    @Test
    void everyContractProblemIsListedOnItsOwn() throws IOException
        {
        Path file = write("network.mconfig-schema.json", "[ { \"KEY\": \"a\", \"TYPE\": \"STRING\", \"DEFUALT\": \"x\" },"
                +" { \"TYPE\": \"STRING\" }, { \"KEY\": \"b\", \"TYPE\": \"STRING\", \"FLAGS\": [\"READ_ONLY\"] } ]");
        SchemaChecker.FileResult r = new SchemaChecker().check(file);
        assertEquals(SchemaChecker.Status.REFUSED, r.status());
        assertEquals(3, r.problems.size(), ()->messages(r.problems));
        assertTrue(messages(r.problems).contains("DEFUALT"), ()->messages(r.problems));
        assertTrue(messages(r.problems).contains("no KEY"), ()->messages(r.problems));
        assertTrue(messages(r.problems).contains("READ_ONLY"), ()->messages(r.problems));
        }

    @Test
    void syntaxErrorHasLineColumnAndParserTextWithoutSecrets() throws IOException
        {
        Path file = write("network.mconfig-schema.json", "[\n  { \"KEY\": \"a\", \"TYPE\": \"STRING\" x }\n]");
        SchemaChecker.FileResult r = new SchemaChecker().check(file);
        assertEquals(SchemaChecker.Status.REFUSED, r.status());
        assertEquals(1, r.problems.size());
        assertEquals(2, r.problems.get(0).line);
        assertTrue(r.problems.get(0).column > 0);
        assertEquals("not valid JSON: object keys must be strings", r.problems.get(0).message);
        }

    @Test
    void syntaxErrorInAFileWithSecretsShowsNoParserText() throws IOException
        {
        Path file = write("db.mconfig-schema.json",
                "[\n  { \"KEY\": \"password\", \"TYPE\": \"STRING\", \"SECRET\": true, \"DEFAULT\": \"hunter2\" x }\n]");
        SchemaChecker.FileResult r = new SchemaChecker().check(file);
        assertEquals(SchemaChecker.Status.REFUSED, r.status());
        SchemaChecker.Problem p = r.problems.get(0);
        assertEquals(2, p.line);
        assertTrue(p.message.contains("withheld"), p.message);
        assertFalse(p.message.contains("strings"), p.message);
        assertFalse(p.message.contains("hunter2"), p.message);
        }

    @Test
    void unusableDefaultIsAWarning() throws IOException
        {
        Path file = write("network.mconfig-schema.json", "[ { \"KEY\": \"server/port\", \"TYPE\": \"NUMBER\", \"DEFAULT\": \"eighty\" } ]");
        SchemaChecker.FileResult r = new SchemaChecker().check(file);
        assertEquals(SchemaChecker.Status.WARNINGS, r.status());
        assertTrue(String.join("\n", r.warnings).contains("server/port"), r.warnings::toString);
        assertFalse(String.join("\n", r.warnings).contains("eighty"), "a warning quoted the DEFAULT");
        }

    @Test
    void fileNameMConfigWouldNotLookForIsAWarning() throws IOException
        {
        Path file = write("network.json", "[ { \"KEY\": \"a\", \"TYPE\": \"STRING\" } ]");
        SchemaChecker.FileResult r = new SchemaChecker().check(file);
        assertEquals(SchemaChecker.Status.WARNINGS, r.status());
        assertTrue(r.warnings.get(0).contains(".mconfig-schema.json"));
        }

    @Test
    void fileOverTheSizeLimitIsRefusedLikeAtRunTime() throws IOException
        {
        Path file = write("network.mconfig-schema.json", "[ { \"KEY\": \"a\", \"TYPE\": \"STRING\" } ]");
        SchemaChecker.FileResult r = new SchemaChecker(10).check(file);
        assertEquals(SchemaChecker.Status.REFUSED, r.status());
        assertTrue(r.problems.get(0).message.contains("FILES_MAX_SIZE"), r.problems.get(0).message);
        }

    @Test
    void invalidUtf8IsRefusedLikeAtRunTime() throws IOException
        {
        Path file = dir.resolve("network.mconfig-schema.json");
        Files.write(file, new byte[]{'[', (byte) 0xC3, (byte) 0x28, ']'});
        SchemaChecker.FileResult r = new SchemaChecker().check(file);
        assertEquals(SchemaChecker.Status.REFUSED, r.status());
        assertTrue(r.problems.get(0).message.contains("UTF-8"), r.problems.get(0).message);
        }

    @Test
    void directoriesAreSearchedRecursivelyAndMissingArgumentsReported() throws IOException
        {
        Path a = write("x/a.mconfig-schema.json", "[]");
        Path b = write("x/deep/b.mconfig-schema.json", "[]");
        write("x/deep/other.json", "[]");
        List<Path> missing = new ArrayList<>();
        List<Path> files = SchemaChecker.expand(Arrays.asList(dir.resolve("x"), dir.resolve("nope")), missing);
        assertEquals(Arrays.asList(a, b), files);
        assertEquals(Collections.singletonList(dir.resolve("nope")), missing);
        }

    @Test
    void exitCodes() throws IOException
        {
        SchemaChecker checker = new SchemaChecker();
        SchemaChecker.FileResult ok = checker.check(write("a.mconfig-schema.json", "[ { \"KEY\": \"a\", \"TYPE\": \"STRING\" } ]"));
        SchemaChecker.FileResult warned = checker.check(write("b.json", "[ { \"KEY\": \"a\", \"TYPE\": \"STRING\" } ]"));
        SchemaChecker.FileResult refused = checker.check(write("c.mconfig-schema.json", "[]"));
        List<Path> none = Collections.emptyList();
        assertEquals(0, SchemaCheckCommand.exitCode(Arrays.asList(ok, warned), none, false));
        assertEquals(1, SchemaCheckCommand.exitCode(Arrays.asList(ok, warned), none, true));
        assertEquals(1, SchemaCheckCommand.exitCode(Arrays.asList(ok, refused), none, false));
        assertEquals(2, SchemaCheckCommand.exitCode(Collections.singletonList(ok), Collections.singletonList(dir.resolve("nope")), false));
        }

    @Test
    void humanOutputKeepsOneProblemPerLine() throws IOException
        {
        Path file = write("evil\nOK  forged.mconfig-schema.json", "[ { \"KEY\": \"a\", \"TYPE\": \"STRING\", \"DEFUALT\": \"x\" } ]");
        SchemaChecker.FileResult r = new SchemaChecker().check(file);
        String out = capture(()->SchemaCheckCommand.printHuman(Collections.singletonList(r), Collections.emptyList()));
        for (String line : out.split("\n"))
            { assertFalse(line.startsWith("OK  forged"), "a file name started a line of its own:\n"+out); }
        assertTrue(out.startsWith("REFUSED"), out);
        }

    private static String messages(List<SchemaChecker.Problem> problems)
        {
        StringBuilder sb = new StringBuilder();
        for (SchemaChecker.Problem p : problems)
            { sb.append(p.message).append('\n'); }
        return sb.toString();
        }

    private static String capture(Runnable r)
        {
        PrintStream old = System.out;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buf, true, StandardCharsets.UTF_8));
        try
            { r.run(); }
        finally
            { System.setOut(old); }
        return buf.toString(StandardCharsets.UTF_8);
        }
}
//___EOF___
