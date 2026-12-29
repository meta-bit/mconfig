package org.metabit.platform.support.config.impl.format.toml;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigParseException;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigLoggers;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * nesting depth: TOML nested deeper than {@link TomlParser#MAX_NESTING_DEPTH} path segments is refused as a regular
 * parse problem ({@code TOML_PARSE_FAILED}, with its line), never a {@link StackOverflowError}. Counted: table header
 * segments, dotted key segments, arrays and inline tables, because the walks over the tree (key listing, writing)
 * recurse as well. Each case runs on a fresh thread with the default stack size.
 */
class TOMLDepthTest
{
    private static final int MAX = TomlParser.MAX_NESTING_DEPTH;

    private static String repeat(String s, int n)
        {
        StringBuilder sb = new StringBuilder(s.length()*n);
        for (int i = 0; i < n; i++)
            { sb.append(s); }
        return sb.toString();
        }

    private static String dotted(int segments)
        { return "k"+repeat(".k", segments-1); }

    /** `a = [[…]]`: n arrays, the innermost element position at depth n */
    private static String nestedArrays(int n)
        { return "a = "+repeat("[", n)+repeat("]", n)+"\n"; }

    /** `a = {b = {b = … 1}}`: n inline tables, the value at depth n+1 */
    private static String nestedInlineTables(int n)
        { return "a = "+repeat("{b = ", n)+"1"+repeat("}", n)+"\n"; }

    /**
     * reads the text on a thread with the default stack size, and lists the keys of the layer (a recursive walk)
     *
     * @return the layer's key count, or what was thrown
     */
    private static Object read(String toml) throws InterruptedException
        {
        AtomicReference<Object> result = new AtomicReference<>();
        Thread t = new Thread(null, ()->
            {
            try
                {
                TOMLFileFormat format = new TOMLFileFormat();
                format.testComponent(FactorySettings.of(Map.of()), ConfigLoggers.none());
                ConfigLayerInterface layer = format.readStream(new ByteArrayInputStream(toml.getBytes(StandardCharsets.UTF_8)),
                        new TOMLFileFormatTest.TestConfigLocation());
                int count = 0;
                for (Iterator<String> it = layer.tryToGetKeyIterator(); it.hasNext(); it.next())
                    { count++; }
                result.set(count);
                }
            catch (Throwable e)
                { result.set(e); }
            }, "toml-depth", 0); // 0: the default stack size
        t.start();
        t.join();
        return result.get();
        }

    private static void assertAccepted(String toml) throws InterruptedException
        {
        Object result = read(toml);
        assertInstanceOf(Integer.class, result, String.valueOf(result));
        }

    private static ConfigParseException assertRefused(String toml) throws InterruptedException
        {
        Object result = read(toml);
        ConfigParseException e = assertInstanceOf(ConfigParseException.class, result, String.valueOf(result));
        assertEquals("TOML_PARSE_FAILED", e.getDetailCode());
        assertNull(e.getKeyPath(), "no key path thousands of segments long");
        return e;
        }

    @Test
    void arraysUpToTheLimitAreAcceptedOneMoreIsRefused() throws InterruptedException
        {
        assertAccepted(nestedArrays(MAX));
        assertRefused(nestedArrays(MAX+1));
        }

    @Test
    void inlineTablesUpToTheLimitAreAcceptedOneMoreIsRefused() throws InterruptedException
        {
        assertAccepted(nestedInlineTables(MAX-1));
        assertRefused(nestedInlineTables(MAX));
        }

    @Test
    void dottedKeysCount() throws InterruptedException
        {
        assertAccepted(dotted(MAX)+" = 1\n");
        assertRefused(dotted(MAX+1)+" = 1\n");
        }

    @Test
    void tableHeadersCount() throws InterruptedException
        {
        assertAccepted("["+dotted(MAX)+"]\n");
        assertRefused("["+dotted(MAX+1)+"]\n");
        assertAccepted("[["+dotted(MAX-1)+"]]\n");
        assertRefused("[["+dotted(MAX)+"]]\n"); // an array of tables adds its index
        }

    /** header, dotted key and value nesting add up */
    @Test
    void depthsAddUp() throws InterruptedException
        {
        String header = "["+dotted(100)+"]\n";
        assertAccepted(header+dotted(28)+" = 1\n");
        assertRefused(header+dotted(29)+" = 1\n");
        // key at 101; n arrays put the innermost array at 100+n
        assertAccepted(header+"a = "+repeat("[", 28)+repeat("]", 28)+"\n");
        assertRefused(header+"a = "+repeat("[", 29)+repeat("]", 29)+"\n");
        assertRefused(header+dotted(10)+" = {"+dotted(10)+" = "+repeat("[", 10)+repeat("]", 10)+"}\n");
        }

    /** the error has the line of the deep entry; a second table after a deep one starts from its own depth */
    @Test
    void positionAndReset() throws InterruptedException
        {
        ConfigParseException e = assertRefused("x = 1\n\n"+nestedArrays(MAX+1));
        assertEquals(3, e.getLine(), e.getMessage());
        assertAccepted("["+dotted(MAX)+"]\n[short]\n"+dotted(MAX-1)+" = 1\n");
        }

    /** the sizes that overflowed the stack before 0.9.2 */
    @Test
    void deepInputNeverOverflowsTheStack() throws InterruptedException
        {
        for (int n : new int[]{5000, 65000})
            {
            assertRefused(nestedArrays(n));
            assertRefused(nestedInlineTables(n));
            assertRefused(dotted(n)+" = 1\n");
            assertRefused("["+dotted(n)+"]\n");
            }
        }

    /** what is accepted can be written again: the writer walks the tree recursively too */
    @Test
    void acceptedDepthIsWritable() throws Exception
        {
        TomlModel.TomlTable root = new TomlParser(dotted(MAX)+" = 1\n"+nestedArrays(MAX)).parse();
        String written = new TomlWriter().write(root);
        assertTrue(written.contains("1"), written);
        }
}
//___EOF___
