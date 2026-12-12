package org.metabit.testing.platform.support.config.test.formats;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.metabit.platform.support.config.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * read/write agreement through a factory (MLIB-160): a value written with {@code put()} and {@code flush()} must come
 * back equal when a new factory reads the file. Values are the kind users actually have: paths, passwords with
 * comment characters, URLs with query strings, non-ASCII text, line breaks.
 * <p>
 * Leading and trailing spaces are left out on purpose: {@code TRIM_TEXTVALUE_SPACES} (default on) trims them on read.
 */
public class FormatRoundTripAgreementTest
{
    private static final String COMPANY     = "metabit";
    private static final String APPLICATION = "RoundTripIT";
    private static final String CONFIG      = "roundtrip";

    static Map<String, String> realisticValues()
        {
        Map<String, String> v = new LinkedHashMap<>();
        v.put("plain", "hello");
        v.put("db/password", "s3cr;et#pa=ss");
        v.put("db/password2", "pa ss ;word");            // a space before the semicolon
        v.put("db/password3", "pa ss #word");             // a space before the hash
        v.put("ui/title", "#1 tool");                     // starts with a comment character
        v.put("ui/subtitle", ";-)");
        v.put("net/url", "https://example.com/a?b=c&d=e#frag");
        v.put("paths/windows", "C:\\Program Files\\App\\conf");
        v.put("paths/unc", "\\\\server\\share");
        v.put("text/unicode", "Grüße – €, 日本語, 😀");
        v.put("text/quoted", "\"quoted\" and 'single'");
        v.put("text/brackets", "[not a section]");
        v.put("text/equals", "a=b=c");
        v.put("text/colon", "key: value");
        v.put("text/tab", "a\tb");
        v.put("text/multiline", "line one\nline two");
        v.put("text/empty", "");
        v.put("text/backslash-end", "ends with \\");
        v.put("text/dollar", "${not.interpolated}");
        v.put("text/yaml-literals", "yes");               // YAML 1.1 would read an unquoted yes as true
        v.put("text/number-like", "007");                 // leading zero must survive as text
        v.put("text/null-like", "null");
        return v;
        }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "properties,        properties",
            // INI: before 0.9.0 a line break made the written file unreadable as a whole, and " ;", " #" or a leading
            // ';'/'#' were read back as comments; values are quoted where needed since (git-config style)
            "INI,               ini",
            "JSONwithJackson,   json",
            "YAMLwithJackson,   yaml",
            "YAMLwithSnakeYAML, yaml",
            "TOML,              toml",
            "TOMLwithJackson,   toml"})
    void valuesWrittenComeBackEqual(String format, String extension, @TempDir Path dir) throws Exception
        {
        Map<String, String> values = realisticValues();
        try (ConfigFactory factory = factory(dir, format))
            {
            Configuration cfg = factory.getConfig(CONFIG);
            for (Map.Entry<String, String> e : values.entrySet())
                { cfg.put(e.getKey(), e.getValue(), ConfigScope.USER); }
            cfg.flush();
            }
        Path file = dir.resolve(CONFIG + "." + extension);
        assertTrue(Files.exists(file), format + " wrote no " + file.getFileName() + "; directory: " + list(dir));

        List<String> mismatches = new ArrayList<>();
        try (ConfigFactory factory = factory(dir, format))
            {
            Configuration cfg = factory.getConfig(CONFIG);
            for (Map.Entry<String, String> e : values.entrySet())
                {
                String read;
                try
                    { read = cfg.getString(e.getKey()); }
                catch (ConfigException ex)
                    { read = "<" + ex.getReason() + ">"; }
                if (!e.getValue().equals(read))
                    { mismatches.add(e.getKey() + ": wrote [" + e.getValue() + "], read [" + read + "]"); }
                }
            }
        assertTrue(mismatches.isEmpty(), format + " round trip:\n  " + String.join("\n  ", mismatches)
                + "\n--- file ---\n" + Files.readString(file));
        }

    private static String list(Path dir) throws java.io.IOException
        {
        try (java.util.stream.Stream<Path> s = Files.list(dir))
            { return s.map(p -> p.getFileName().toString()).reduce("", (a, b) -> a + " " + b); }
        }

    private static ConfigFactory factory(Path dir, String format)
        {
        return ConfigFactoryBuilder.create(COMPANY, APPLICATION)
                .setFeature(ConfigFeature.TEST_MODE, true)
                .setFeature(ConfigFeature.TESTMODE_DIRECTORIES, List.of("USER:" + dir.toAbsolutePath()))
                .setFeature(ConfigFeature.FILE_FORMAT_WRITING_PRIORITIES, List.of(format))
                .setFeature(ConfigFeature.FILE_FORMAT_READING_PRIORITIES, List.of(format))
                // only the format under test: otherwise every format for the extension reads and writes the file, too
                .setFeature(ConfigFeature.FILE_FORMAT_READING_ALLOW_ALL_FORMATS, false)
                .setFeature(ConfigFeature.FILE_FORMAT_WRITING_ALLOW_ALL_FORMATS, false)
                .build();
        }
}
//___EOF___
