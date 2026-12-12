package org.metabit.platform.support.config.impl.format.ini;

/**
 * quoting of INI values, git-config style (since 0.9.0). A value in double quotes may hold what a plain INI value
 * can't: line breaks, leading or trailing spaces, and {@code ;} or {@code #} that would otherwise start a comment.
 * <ul>
 * <li>Inside quotes, {@code \n}, {@code \r}, {@code \t}, {@code \"} and {@code \\} are escapes; any other backslash is
 *     kept as written, so {@code "C:\Program Files"} reads as typed. Write a backslash before {@code n}, {@code r},
 *     {@code t} as {@code \\}.</li>
 * <li>After the closing quote only spaces and an inline comment may follow.</li>
 * <li>Unquoted values are read as before: backslashes and quotes inside them are plain text.</li>
 * </ul>
 * The writer quotes a value only where the plain form would not read back equal.
 */
final class IniValues
{
    private IniValues() { }

    /** @return true if the value, written plainly after {@code key=}, would not read back equal. */
    static boolean needsQuoting(String value)
        {
        if (value.isEmpty())
            { return false; }
        char first = value.charAt(0);
        if (first == '"' || first == ';' || first == '#'
                || Character.isWhitespace(first) || Character.isWhitespace(value.charAt(value.length() - 1)))
            { return true; }
        for (int i = 0; i < value.length(); i++)
            {
            char ch = value.charAt(i);
            if (ch < 0x20 || ch == 0x7f)
                { return true; }
            if ((ch == ';' || ch == '#') && Character.isWhitespace(value.charAt(i - 1)))
                { return true; }
            }
        return false;
        }

    /** @return the value as written after {@code key=}: plain where possible, else quoted and escaped. */
    static String format(String value)
        {
        if (!needsQuoting(value))
            { return value; }
        StringBuilder sb = new StringBuilder(value.length() + 8).append('"');
        for (int i = 0; i < value.length(); i++)
            {
            char ch = value.charAt(i);
            switch (ch)
                {
                case '\\': sb.append("\\\\"); break;
                case '"':  sb.append("\\\""); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:   sb.append(ch);
                }
            }
        return sb.append('"').toString();
        }

    /** the result of reading a quoted value. */
    static final class Quoted
    {
        final String value;
        /** what follows the closing quote, untrimmed; empty or an inline comment, else invalid. */
        final String rest;

        Quoted(String value, String rest)
            {
            this.value = value;
            this.rest = rest;
            }
    }

    /**
     * @param text the value part of a line, starting with the opening quote
     * @return the unescaped value and the rest of the line; null if the closing quote is missing
     */
    static Quoted parseQuoted(String text)
        {
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 1; i < text.length(); i++)
            {
            char ch = text.charAt(i);
            if (ch == '"')
                { return new Quoted(sb.toString(), text.substring(i + 1)); }
            if (ch == '\\' && i + 1 < text.length())
                {
                char next = text.charAt(i + 1);
                switch (next)
                    {
                    case 'n':  sb.append('\n'); i++; continue;
                    case 'r':  sb.append('\r'); i++; continue;
                    case 't':  sb.append('\t'); i++; continue;
                    case '"':  sb.append('"');  i++; continue;
                    case '\\': sb.append('\\'); i++; continue;
                    default:   break; // kept as written
                    }
                }
            sb.append(ch);
            }
        return null;
        }
}
//___EOF___
