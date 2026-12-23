package org.metabit.platform.support.config;

import java.util.List;

/**
 * What a {@code put()} did: where the value was written, and whether reads now return it.
 * <p>
 * A write can succeed and still not take effect for subsequent reading: if a layer ranking higher than the one written to holds the same
 * key, reads go on returning that higher layer's value. {@link #isEffective()} tells, and {@link #getShadowingLocation()}
 * names the location that wins. The same case is recorded as a {@link ConfigEvent.Kind#SHADOWED} event, which
 * {@link #getEvents()} returns as well.
 * <p>
 * The result is computed when the value is written and does not change afterwards. It names locations only, never a
 * value, so it may be logged also for secret entries. A failed write throws {@link ConfigException} instead.
 *
 * @since 0.9.1
 */
public interface ConfigWriteResult
{
    /**
     * @return the location the value was written to (a file, for example)
     */
    ConfigLocation getLocation();

    /**
     * @return the scope the value was written to; for the variants of {@code put()} that choose a scope, the one
     * chosen
     */
    ConfigScope getScope();

    /**
     * @return true if a new configuration (a new file, for example) was created for this write
     */
    boolean isCreated();

    /**
     * @return true if reads now return the value written; false if a layer ranking higher holds the key
     */
    boolean isEffective();

    /**
     * @return the location whose value reads return instead of the one written, or null if {@link #isEffective()}
     */
    ConfigLocation getShadowingLocation();

    /**
     * @return the events this write recorded, such as {@link ConfigEvent.Kind#SHADOWED}; empty if none. Unmodifiable.
     */
    List<ConfigEvent> getEvents();
}
//___EOF___
