package org.metabit.platform.support.config.interfaces;

import org.metabit.platform.support.config.ConfigCheckedException;

import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * one open instance of a {@link ConfigSecretAccess}: a connection, account, keyring or key store file. The factory
 * owns its life cycle.
 * <p>
 * <b>Absent vs. unavailable:</b> {@link #lookup(String, String)} returns null if the store is reachable and has no
 * such secret (lower layers may then supply the value), and throws if it can't answer (locked, unreachable, no
 * permission). The adapter reports the latter as {@code SOURCE_UNAVAILABLE}; whether lower layers may then supply
 * the value is a policy (fail closed, 0.9.x option), not the instance's decision.
 * <p>
 * Later additions come as default methods (handles for keys that never leave a device, references).
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.1; in 0.9.0 named {@code ConfigSecretsInstance} (MLIB-190)
 */
public interface ConfigSecretAccessInstance extends AutoCloseable
{
    /** @return printable and stable, e.g. {@code keychain@login}; never credentials. Part of every location's name. */
    String getInstanceID();

    /**
     * look one secret up.
     *
     * @param configName the configuration's name; the instance maps it together with the key to its own naming
     *                   (e.g. keychain service {@code <company>/<app>/<config>}, account {@code <key>})
     * @param key        the entry's key
     * @return the secret; null if absent. May be lazy (fetched on {@code getValue()}).
     * @throws ConfigCheckedException if the backend can't answer (unavailable)
     */
    SecretValue lookup(String configName, String key) throws ConfigCheckedException;

    /**
     * @param configName the configuration's name
     * @return the keys it has; empty Optional if the backend can't enumerate (lookup-only)
     * @throws ConfigCheckedException if listing failed; never reported as "no keys"
     */
    default Optional<Set<String>> listKeys(String configName) throws ConfigCheckedException { return Optional.empty(); }

    /** @return true if {@link #write(String, String, SecretValue)} is supported */
    default boolean isWriteable() { return false; }

    /**
     * @param configName the configuration's name
     * @param key        the entry's key
     * @param value      the secret
     * @throws ConfigCheckedException (NOT_WRITEABLE) if not supported, or if the write failed
     */
    default void write(String configName, String key, SecretValue value) throws ConfigCheckedException
        { throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.NOT_WRITEABLE); }

    /**
     * renew authentication before it expires (tokens, sessions).
     *
     * @throws ConfigCheckedException if renewal failed
     */
    default void renewAuth() throws ConfigCheckedException { }

    /**
     * @param configName the configuration's name
     * @param key        the entry's key
     * @param callback   called with the new value when the secret changes
     * @return closing it ends the watch; null if the backend can't watch
     * @throws ConfigCheckedException if the watch can't be set up
     */
    default AutoCloseable watch(String configName, String key, Consumer<SecretValue> callback) throws ConfigCheckedException { return null; }

    /** release the connection, wipe credentials and cached secrets. Must not throw. */
    @Override
    void close();
}
//___EOF___
