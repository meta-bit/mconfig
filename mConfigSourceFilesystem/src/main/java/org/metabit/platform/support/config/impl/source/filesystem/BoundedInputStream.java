package org.metabit.platform.support.config.impl.source.filesystem;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * An input stream that gives at most {@code max} bytes and fails when more come (MLIB-181).
 * <p>
 * The bound is enforced while reading, not by asking for the file's size first: a file can grow between the calls,
 * virtual filesystems report 0, and a link to an endless device has no size. Reading byte {@code max + 1} throws
 * {@link LimitExceededException} and marks the stream, so the storage can refuse the file even when a format catches
 * the exception and turns it into a parse error, or stops early with a partial result.
 * <p>
 * Not thread-safe; one reader. {@code mark}/{@code reset} are not supported.
 */
final class BoundedInputStream extends FilterInputStream
{
    private final long max;
    private long       count;
    private boolean    limitExceeded;

    /**
     * @param in  the stream to read from; closed with this one
     * @param max the most bytes to give; negative counts as 0
     */
    BoundedInputStream(InputStream in, long max)
        {
        super(in);
        this.max = Math.max(0L, max);
        }

    /** @return true once more than {@code max} bytes were offered; the content must then be refused as a whole */
    boolean isLimitExceeded()
        {
        return limitExceeded;
        }

    /** @return the limit in bytes */
    long getMax()
        {
        return max;
        }

    @Override
    public int read() throws IOException
        {
        if (count >= max)
            { return probeBeyondLimit(); }
        int b = in.read();
        if (b >= 0)
            { count++; }
        return b;
        }

    @Override
    public int read(byte[] b, int off, int len) throws IOException
        {
        if (len == 0)
            { return 0; }
        if (count >= max)
            { return probeBeyondLimit(); }
        int n = in.read(b, off, (int) Math.min(len, max-count));
        if (n > 0)
            { count += n; }
        return n;
        }

    @Override
    public long skip(long n) throws IOException
        {
        // through read(), so skipped bytes count as well
        long skipped = 0;
        byte[] buffer = new byte[(int) Math.min(8192L, Math.max(1L, n))];
        while (skipped < n)
            {
            int r = read(buffer, 0, (int) Math.min(buffer.length, n-skipped));
            if (r < 0)
                { break; }
            skipped += r;
            }
        return skipped;
        }

    @Override
    public int available() throws IOException
        {
        return (int) Math.min(in.available(), max-count);
        }

    @Override
    public boolean markSupported()
        {
        return false;
        }

    @Override
    public synchronized void mark(int readlimit)
        {
        // not supported
        }

    @Override
    public synchronized void reset() throws IOException
        {
        throw new IOException("mark/reset not supported");
        }

    /** at the limit: end of content is fine, one more byte is not. */
    private int probeBeyondLimit() throws IOException
        {
        if (limitExceeded)
            { throw new LimitExceededException(max); }
        if (in.read() < 0)
            { return -1; }
        limitExceeded = true;
        throw new LimitExceededException(max);
        }

    /** thrown when the content is longer than the limit. */
    static final class LimitExceededException extends IOException
    {
        private static final long serialVersionUID = 1L;

        LimitExceededException(long max)
            {
            super("content exceeds the limit of "+max+" bytes");
            }
    }
}
//___EOF___
