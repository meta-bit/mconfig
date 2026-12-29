package org.metabit.platform.support.config;

import java.util.Collections;
import java.util.Optional;
import java.util.Set;

/**
 * the facts of a factory, read-only: what mConfig found out, or was told, about its environment. Get it with
 * {@link ConfigFactory#getFacts()}; {@code mconfig facts} lists the same.
 * <p>
 * Facts are fixed for the factory's lifetime. Values that need a look-up (the host name) are determined at the first
 * read, not when the factory is built.
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.2
 */
public interface ConfigFacts
{
    /**
     * @param key the key
     * @return the fact, or empty if nobody published or detected a value for it
     */
    Optional<ConfigFact> get(ConfigFactKeyInterface key);

    /**
     * @param key the key's name, e.g. {@code host}; case-insensitive
     * @return the fact, or empty if the key is unknown or has no value
     */
    Optional<ConfigFact> get(String key);

    /** @return the keys that have a value, module keys included; unmodifiable */
    Set<ConfigFactKeyInterface> keys();

    /** @return a view without any facts */
    static ConfigFacts empty()
        {
        return new ConfigFacts()
            {
            @Override public Optional<ConfigFact> get(ConfigFactKeyInterface key) { return Optional.empty(); }
            @Override public Optional<ConfigFact> get(String key) { return Optional.empty(); }
            @Override public Set<ConfigFactKeyInterface> keys() { return Collections.emptySet(); }
            };
        }
}
//___EOF___
