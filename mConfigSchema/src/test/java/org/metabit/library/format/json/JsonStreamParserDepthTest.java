package org.metabit.library.format.json;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * nesting depth: input nested deeper than {@link JsonStreamParser#MAX_NESTING_DEPTH} is refused with a
 * {@link JsonStreamParser.JsonParsingException} with its position, never a {@link StackOverflowError}. Each case runs
 * on a fresh thread with the default stack size, as a library caller's thread would.
 */
class JsonStreamParserDepthTest
{
    private static String deepArrays(int n)
        { return repeat("[", n)+repeat("]", n); }

    private static String deepObjects(int n)
        {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++)
            { sb.append("{\"k\":"); }
        sb.append("1");
        for (int i = 0; i < n; i++)
            { sb.append('}'); }
        return sb.toString();
        }

    private static String repeat(String s, int n)
        {
        StringBuilder sb = new StringBuilder(s.length()*n);
        for (int i = 0; i < n; i++)
            { sb.append(s); }
        return sb.toString();
        }

    /** parses on a new thread with the default stack size; returns what was thrown, or null */
    private static Throwable parseOnDefaultStack(String json)
            throws InterruptedException
        {
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        Thread t = new Thread(null, ()->
            {
            try
                { JsonStreamParser.parseJson(json, new DummyJsonStreamConsumer()); }
            catch (Throwable e)
                { thrown.set(e); }
            }, "json-depth", 0); // 0: the default stack size
        t.start();
        t.join();
        return thrown.get();
        }

    @Test
    void arraysAtTheLimitAreAccepted() throws InterruptedException
        { assertNull(parseOnDefaultStack(deepArrays(JsonStreamParser.MAX_NESTING_DEPTH))); }

    @Test
    void objectsAtTheLimitAreAccepted() throws InterruptedException
        { assertNull(parseOnDefaultStack(deepObjects(JsonStreamParser.MAX_NESTING_DEPTH))); }

    @Test
    void oneArrayLevelMoreIsRefusedWithPosition() throws InterruptedException
        {
        Throwable t = parseOnDefaultStack(deepArrays(JsonStreamParser.MAX_NESTING_DEPTH+1));
        JsonStreamParser.JsonParsingException e = assertInstanceOf(JsonStreamParser.JsonParsingException.class, t);
        assertEquals(1, e.getLine());
        assertEquals(JsonStreamParser.MAX_NESTING_DEPTH+1, e.getColumn(), e.getMessage());
        assertTrue(e.getMessage().startsWith("nested deeper than 128 levels"), e.getMessage());
        }

    @Test
    void oneObjectLevelMoreIsRefused() throws InterruptedException
        { assertInstanceOf(JsonStreamParser.JsonParsingException.class, parseOnDefaultStack(deepObjects(JsonStreamParser.MAX_NESTING_DEPTH+1))); }

    /** the sizes that overflowed the stack before 0.9.2 (5000 levels are 10 KB of input) */
    @Test
    void deepInputNeverOverflowsTheStack() throws InterruptedException
        {
        for (int n : new int[]{5000, 65000})
            {
            assertInstanceOf(JsonStreamParser.JsonParsingException.class, parseOnDefaultStack(deepArrays(n)), "arrays, "+n);
            assertInstanceOf(JsonStreamParser.JsonParsingException.class, parseOnDefaultStack(deepObjects(n)), "objects, "+n);
            }
        }

    /** mixed nesting counts every level, and a sibling after a closed branch starts from the outer level again */
    @Test
    void depthCountsOpenLevelsOnly() throws InterruptedException
        {
        String wide = "["+deepArrays(JsonStreamParser.MAX_NESTING_DEPTH-1)+","+deepArrays(JsonStreamParser.MAX_NESTING_DEPTH-1)+"]";
        assertNull(parseOnDefaultStack(wide));
        String mixed = repeat("[{\"a\":", 64)+"1"+repeat("}]", 64); // 128 levels
        assertNull(parseOnDefaultStack(mixed));
        String mixedDeeper = "["+mixed+"]";
        assertInstanceOf(JsonStreamParser.JsonParsingException.class, parseOnDefaultStack(mixedDeeper));
        }
}
//___EOF___
