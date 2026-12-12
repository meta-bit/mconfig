package org.metabit.platform.support.config.spi;

import java.nio.charset.StandardCharsets;

/**
 * URI fragments for configuration entries (MLIB-133).
 * <p>
 * {@link #jsonPointer(String)} turns an mConfig key into a JSON Pointer (RFC 6901), the entry fragment of the
 * tree-shaped formats (JSON, YAML, TOML). {@link #encode(String)} percent-encodes a fragment as RFC 3986 requires,
 * keeping {@code /}, {@code ~} and the other characters allowed in fragments readable; unlike
 * {@link java.net.URLEncoder}, which applies form encoding ({@code /} becomes {@code %2F}, space {@code +}).
 *
 * @since 0.9.0
 */
public final class UriFragments
{
    private UriFragments() { }

    /**
     * JSON Pointer for an mConfig key: segments are separated by {@code /} in both, so each segment only needs
     * {@code ~} escaped as {@code ~0}.
     *
     * @param fullKey the mConfig key, e.g. {@code server/port}
     * @return the pointer, e.g. {@code /server/port}; the empty string (whole document) for an empty key; null for
     * a null key
     */
    public static String jsonPointer(final String fullKey)
        {
        if (fullKey == null)
            { return null; }
        if (fullKey.isEmpty())
            { return ""; }
        StringBuilder sb = new StringBuilder(fullKey.length()+1);
        for (String segment : fullKey.split("/", -1))
            {
            sb.append('/').append(segment.replace("~", "~0"));
            }
        return sb.toString();
        }

    /**
     * percent-encode a fragment per RFC 3986 (section 3.5): unreserved characters, sub-delimiters, {@code :},
     * {@code @}, {@code /} and {@code ?} stay as they are; every other character is encoded as UTF-8 bytes.
     *
     * @param fragment the raw fragment
     * @return the encoded fragment; null for null
     */
    public static String encode(final String fragment)
        {
        if (fragment == null)
            { return null; }
        StringBuilder sb = new StringBuilder(fragment.length()+8);
        for (byte b : fragment.getBytes(StandardCharsets.UTF_8))
            {
            int c = b & 0xFF;
            if (isFragmentChar(c))
                { sb.append((char) c); }
            else
                {
                sb.append('%');
                sb.append(Character.toUpperCase(Character.forDigit(c >> 4, 16)));
                sb.append(Character.toUpperCase(Character.forDigit(c & 0xF, 16)));
                }
            }
        return sb.toString();
        }

    private static boolean isFragmentChar(final int c)
        {
        if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9'))
            { return true; }
        return "-._~!$&'()*+,;=:@/?".indexOf(c) >= 0;
        }
}
//___EOF___
