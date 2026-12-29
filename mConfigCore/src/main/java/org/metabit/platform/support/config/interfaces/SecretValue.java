package org.metabit.platform.support.config.interfaces;

import java.util.Map;

public interface SecretValue
    {
    /**
     * returns the secret's bytes exactly as its source holds them, for binary secrets (key files, certificates) and
     * for callers that need every byte. A secret read from a file keeps a trailing line end here; use
     * {@link #getChars()} for the text.
     *
     * @return the bytes; may be the internal array, so don't modify it, and don't keep it beyond use
     */
    byte[] getValue();
    /**
     * returns the secret as text: its bytes decoded as UTF-8, malformed sequences replaced by U+FFFD.
     * <p>
     * Sources that read secrets from files (mounted Kubernetes Secret volumes, declared secret directories such as
     * Docker/Compose/Podman secrets and systemd credentials) drop <b>one</b> trailing line end ({@code \n} or
     * {@code \r\n}) in this view, since editors and {@code echo} add one that is not part of the secret;
     * {@link #getValue()} keeps the bytes unchanged. {@code getString()} on such an entry gives the same text. Other
     * sources return the text unchanged.
     * <p>
     * The caller owns the returned array and should wipe it after use.
     *
     * @return a new char array; null if the value is null
     */
    default char[] getChars()
        {
        return org.metabit.platform.support.config.impl.util.ConfigIOUtil.utf8ToChars(getValue());
        }
    SecretType getType();
    Map<String,String> getMetadata();
    default boolean isSecret() { return true; }
    /**
     * Erases the secret from memory if possible.
     */
    default void erase() { }
    }
//___EOF___
