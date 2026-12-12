package org.metabit.platform.support.config.impl.source.filesystem;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.*;

/** MLIB-181: the bound is enforced while reading. */
class BoundedInputStreamTest
{
    private static BoundedInputStream of(int length, long max)
        {
        return new BoundedInputStream(new ByteArrayInputStream(new byte[length]), max);
        }

    @Test
    void exactlyTheLimitIsRead() throws IOException
        {
        try (BoundedInputStream in = of(100, 100))
            {
            assertEquals(100, in.readAllBytes().length);
            assertFalse(in.isLimitExceeded());
            }
        }

    @Test
    void oneByteMoreFailsAndMarksTheStream()
        {
        BoundedInputStream in = of(101, 100);
        assertThrows(BoundedInputStream.LimitExceededException.class, in::readAllBytes);
        assertTrue(in.isLimitExceeded());
        assertThrows(BoundedInputStream.LimitExceededException.class, in::read, "stays failed");
        }

    @Test
    void singleByteReadsAreCountedToo() throws IOException
        {
        BoundedInputStream in = of(4, 3);
        assertEquals(0, in.read());
        assertEquals(0, in.read());
        assertEquals(0, in.read());
        assertThrows(BoundedInputStream.LimitExceededException.class, in::read);
        assertTrue(in.isLimitExceeded());
        }

    @Test
    void skippedBytesCount() throws IOException
        {
        BoundedInputStream in = of(200, 100);
        assertEquals(100, in.skip(100));
        assertThrows(BoundedInputStream.LimitExceededException.class, in::read);
        }

    @Test
    void anEndlessSourceStopsAtTheLimit()
        {
        InputStream endless = new InputStream()
            {
            @Override public int read() { return 0; }
            };
        BoundedInputStream in = new BoundedInputStream(endless, 1000);
        assertThrows(BoundedInputStream.LimitExceededException.class, in::readAllBytes);
        assertTrue(in.isLimitExceeded());
        }

    @Test
    void zeroLimitAllowsEmptyContentOnly() throws IOException
        {
        assertEquals(0, of(0, 0).readAllBytes().length);
        assertThrows(BoundedInputStream.LimitExceededException.class, ()->of(1, 0).readAllBytes());
        assertThrows(BoundedInputStream.LimitExceededException.class, ()->of(1, -5).readAllBytes(), "negative counts as 0");
        }

    @Test
    void markResetIsNotOffered()
        {
        BoundedInputStream in = of(10, 100);
        assertFalse(in.markSupported());
        assertThrows(IOException.class, in::reset);
        }
}
//___EOF___
