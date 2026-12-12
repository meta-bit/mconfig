package org.metabit.platform.support.config.impl.source.mounted;

import org.metabit.platform.support.config.interfaces.SecretType;
import org.metabit.platform.support.config.spi.BasicSecretValue;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * a secret read from a file. {@link #getValue()} gives the bytes exactly as in the file (binary key stores must not
 * be altered); the text view ({@link #getChars()}) drops at most one trailing {@code \n} or {@code \r\n}, which
 * {@code echo} and most editors add (MLIB-180).
 */
final class MountedSecretValue extends BasicSecretValue
{
    MountedSecretValue(byte[] value)
        {
        super(value, SecretType.PLAIN_TEXT);
        }

    @Override
    public char[] getChars()
        {
        return textOf(getValue());
        }

    /**
     * the text view of file content: UTF-8, without one trailing line end; malformed sequences become U+FFFD.
     *
     * @param bytes the content; may be null
     * @return a new char array the caller should wipe; null if {@code bytes} is null
     */
    static char[] textOf(byte[] bytes)
        {
        if (bytes == null)
            { return null; }
        int length = bytes.length;
        if ((length > 0) && (bytes[length-1] == '\n'))
            {
            length--;
            if ((length > 0) && (bytes[length-1] == '\r'))
                { length--; }
            }
        try
            {
            CharBuffer chars = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPLACE)
                    .onUnmappableCharacter(CodingErrorAction.REPLACE)
                    .decode(ByteBuffer.wrap(bytes, 0, length));
            char[] result = Arrays.copyOf(chars.array(), chars.limit());
            Arrays.fill(chars.array(), '\0'); // the decoder's buffer may be larger than the result
            return result;
            }
        catch (CharacterCodingException e) // not with REPLACE
            {
            return new char[0];
            }
        }
}
//___EOF___
