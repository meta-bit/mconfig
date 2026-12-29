package org.metabit.platform.support.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * one fact: what mConfig found out, or was told, about its environment for one {@link ConfigFactKeyInterface key}.
 * Immutable.
 * <p>
 * The <b>display value</b> is the value as published or detected (e.g. {@code WEB01} from Windows). The <b>key
 * forms</b> are what storages use in keyed locations: normalized (lower case, RFC 1123 host-name rules), most specific
 * first; for a host {@code [web01.example.com, web01]}. A value that cannot be normalized keeps its display value and
 * has no key forms, so it keys no location.
 * <p>
 * Facts are fixed for the factory's lifetime; a host name that changes while the program runs is not picked up.
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.2
 */
public final class ConfigFact
{
    /** how long the identity a fact gives lasts; decides whether shared storages accept writes keyed by it. */
    public enum Stability
        {
        /** survives restart and redeployment: asserted by an operator, or known to the publisher. */
        STABLE,
        /** ends with the instance (a pod name of a Deployment, an autoscaled VM). */
        EPHEMERAL,
        /** nobody could tell (bare detection on the operating system); treated like EPHEMERAL for shared storages. */
        UNKNOWN
        }

    /** who published a fact; a higher level wins, in this order. */
    public enum Level
        {
        /** asserted: code ({@code setFact()}), the component file, environment variables the application allowed. */
        EXPLICIT,
        /** published by a storage module from what its environment says (Kubernetes, cloud metadata). */
        CLOUD,
        /** detected by mConfig core on the operating system. */
        DETECTED
        }

    private final ConfigFactKeyInterface key;
    private final String                 displayValue;
    private final List<String>           keyForms;
    private final Stability              stability;
    private final Level                  level;
    private final String                 publisherID;
    private final List<String>           conflictingValues;

    /**
     * creates a fact. mConfig creates facts itself; the constructor is public for tests and tools.
     *
     * @param key               the key
     * @param displayValue      the value as published
     * @param keyForms          normalized forms, most specific first; empty if the value keys nothing
     * @param stability         the stability
     * @param level             the level it was published at
     * @param publisherID       who published it: a module ID, {@code core}, {@code code} or {@code component-file}
     * @param conflictingValues other values published at the same level; non-empty marks the fact as conflicted
     * @throws NullPointerException if key, displayValue, stability, level or publisherID is null
     */
    public ConfigFact(ConfigFactKeyInterface key, String displayValue, List<String> keyForms, Stability stability,
                      Level level, String publisherID, List<String> conflictingValues)
        {
        this.key = Objects.requireNonNull(key, "key");
        this.displayValue = Objects.requireNonNull(displayValue, "displayValue");
        this.stability = Objects.requireNonNull(stability, "stability");
        this.level = Objects.requireNonNull(level, "level");
        this.publisherID = Objects.requireNonNull(publisherID, "publisherID");
        this.conflictingValues = (conflictingValues == null) ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(conflictingValues));
        // a conflicted fact keys nothing: no first-publisher-wins
        this.keyForms = (keyForms == null || !this.conflictingValues.isEmpty()) ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(keyForms));
        }

    /** @return the key */
    public ConfigFactKeyInterface getKey() { return key; }

    /** @return the value as published or detected, not normalized */
    public String getDisplayValue() { return displayValue; }

    /** @return the normalized forms, most specific first; empty if the fact keys no location; unmodifiable */
    public List<String> getKeyForms() { return keyForms; }

    /** @return the stability */
    public Stability getStability() { return stability; }

    /** @return the level the winning value was published at */
    public Level getLevel() { return level; }

    /** @return who published the value: a module ID, {@code core}, {@code code} or {@code component-file} */
    public String getPublisherID() { return publisherID; }

    /**
     * @return true if publishers at the same level gave different values. The fact then has no key forms, so keyed
     * locations on it are skipped; an EXPLICIT value resolves it.
     */
    public boolean isConflicted() { return !conflictingValues.isEmpty(); }

    /** @return the other values published at the winning level, for diagnostics; empty unless conflicted */
    public List<String> getConflictingValues() { return conflictingValues; }

    @Override
    public boolean equals(Object o)
        {
        if (this == o)
            { return true; }
        if (!(o instanceof ConfigFact))
            { return false; }
        ConfigFact other = (ConfigFact) o;
        return key.getKey().equals(other.key.getKey()) && displayValue.equals(other.displayValue) && keyForms.equals(other.keyForms)
                && stability == other.stability && level == other.level && publisherID.equals(other.publisherID)
                && conflictingValues.equals(other.conflictingValues);
        }

    @Override
    public int hashCode() { return Objects.hash(key.getKey(), displayValue, keyForms, stability, level, publisherID, conflictingValues); }

    @Override
    public String toString()
        {
        return key.getKey()+"="+displayValue+" ("+level+" by "+publisherID+", "+stability
                +(isConflicted() ? ", CONFLICTED with "+conflictingValues : ", key forms "+keyForms)+")";
        }
}
//___EOF___
