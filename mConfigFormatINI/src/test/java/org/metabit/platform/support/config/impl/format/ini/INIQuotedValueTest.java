package org.metabit.platform.support.config.impl.format.ini;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigParseException;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigLoggers;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * quoted INI values, git-config style (since 0.9.0): the writer quotes what a plain value can't hold, the reader
 * unquotes. Before, a line break in a value made the written file unreadable as a whole.
 */
class INIQuotedValueTest
{
    @Test
    void quotedValuesAreUnescapedAndKeepCommentCharacters() throws Exception
        {
        INIConfigLayer layer = read("[t]\n"
                + "multi = \"line one\\nline two\"\n"
                + "semi = \"pa ss ;word\"   ; a real comment\n"
                + "hash=\"#1 tool\"\n"
                + "spaces = \"  padded  \"\n"
                + "quote = \"say \\\"hi\\\"\"\n"
                + "backslash = \"a\\\\b\"\n"
                + "tab = \"a\\tb\"\n"
                + "empty = \"\"\n");
        assertEquals("line one\nline two", value(layer, "t/multi"));
        assertEquals("pa ss ;word", value(layer, "t/semi"));
        assertEquals("#1 tool", value(layer, "t/hash"));
        assertEquals("  padded  ", value(layer, "t/spaces"), "quoted values are not trimmed");
        assertEquals("say \"hi\"", value(layer, "t/quote"));
        assertEquals("a\\b", value(layer, "t/backslash"));
        assertEquals("a\tb", value(layer, "t/tab"));
        assertEquals("", value(layer, "t/empty"));
        }

    @Test
    void otherBackslashesInQuotesAreKeptAsWritten() throws Exception
        {
        // a Windows path typed in quotes by hand
        assertEquals("C:\\Program Files\\App", value(read("p = \"C:\\Program Files\\App\"\n"), "p"));
        }

    @Test
    void unquotedValuesReadAsBefore() throws Exception
        {
        INIConfigLayer layer = read("a = plain \"inner\" quotes\nb = C:\\temp\\new\nc = x ; comment\n");
        assertEquals("plain \"inner\" quotes", value(layer, "a"));
        assertEquals("C:\\temp\\new", value(layer, "b"), "no escapes outside quotes");
        assertEquals("x", value(layer, "c"));
        }

    @Test
    void unclosedQuoteIsRejected()
        {
        ConfigParseException e = parse("a=1\npassword = \"s3cr3t\n");
        assertEquals(2, e.getLine());
        assertEquals("quoted value without closing '\"'", e.getErrorType());
        assertFalse(e.getMessage().contains("s3cr3t"), e.getMessage());
        }

    @Test
    void textAfterTheClosingQuoteIsRejected()
        {
        ConfigParseException e = parse("password = \"s3cr\" 3t\n");
        assertEquals("text after the closing '\"' of a quoted value", e.getErrorType());
        assertFalse(e.getMessage().contains("s3cr"), e.getMessage());
        }

    @Test
    void writerQuotesOnlyWhereNeededAndReadsBackEqual() throws Exception
        {
        String[] plain = {"hello", "s3cr;et#x", "https://e.com/?a=b#f", "C:\\Program Files", "a=b", "", "plain \"inner\""};
        for (String v : plain)
            { assertEquals(v, IniValues.format(v), "kept plain: " + v); }
        String[] quoted = {"a\nb", "pa ss ;word", "pa ss #word", "#1", ";-)", " lead", "trail ", "\"starts\"", "a\tb", "x\r\ny"};
        StringBuilder ini = new StringBuilder();
        for (int i = 0; i < quoted.length; i++)
            {
            assertTrue(IniValues.format(quoted[i]).startsWith("\""), "quoted: " + quoted[i]);
            ini.append("k").append(i).append('=').append(IniValues.format(quoted[i])).append('\n');
            }
        for (int i = 0; i < plain.length; i++)
            { ini.append("p").append(i).append('=').append(IniValues.format(plain[i])).append('\n'); }
        INIConfigLayer layer = read(ini.toString());
        for (int i = 0; i < quoted.length; i++)
            { assertEquals(quoted[i], value(layer, "k" + i)); }
        for (int i = 0; i < plain.length; i++)
            { assertEquals(plain[i], value(layer, "p" + i)); }
        }

    private static String value(INIConfigLayer layer, String key) throws Exception
        {
        return layer.getEntry(key).getValueAsString();
        }

    private static INIConfigLayer read(String ini) throws Exception
        {
        return (INIConfigLayer) format().readStream(new ByteArrayInputStream(ini.getBytes(StandardCharsets.UTF_8)),
                new INIMalformedLineTest.TestConfigLocation());
        }

    private static ConfigParseException parse(String ini)
        {
        return assertThrows(ConfigParseException.class, () -> read(ini));
        }

    private static INIFileFormat format()
        {
        INIFileFormat format = new INIFileFormat();
        format.testComponent(FactorySettings.of(Map.of()), ConfigLoggers.none());
        return format;
        }
}
//___EOF___
