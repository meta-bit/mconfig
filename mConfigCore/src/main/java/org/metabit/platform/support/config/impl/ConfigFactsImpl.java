/*
 * Copyright (c) 2018-2026 metabit GmbH.
 * Licensed under the mConfig Design Integrity License (v0.7.26 - 1.0.0-pre),
 * based on the Polyform Shield License 1.0.0.
 * See mConfigCore/LICENSE.md for details.
 */

package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigFact;
import org.metabit.platform.support.config.ConfigFactKey;
import org.metabit.platform.support.config.ConfigFactKeyInterface;
import org.metabit.platform.support.config.ConfigFacts;
import org.metabit.platform.support.config.facts.HostDetection;
import org.metabit.platform.support.config.facts.OperatingSystem;
import org.metabit.platform.support.config.facts.PlatformDetection;
import org.metabit.platform.support.config.facts.UserDetection;
import org.metabit.platform.support.config.impl.logging.NullLogging;
import org.metabit.platform.support.config.interfaces.ConfigFactsPublisher;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.spi.LogSafe;

import java.util.*;
import java.util.function.Supplier;

/**
 * the facts of one factory (MLIB-157/158): publications collected while the factory is built, final from the end of
 * {@code build()} on.
 * <p>
 * Precedence: EXPLICIT &gt; CLOUD &gt; DETECTED. Publishers at the same level with different values (compared in key
 * form, i.e. trimmed and lower case) make the fact CONFLICTED: no key forms, a WARNING with all values. DETECTED values
 * come from suppliers that run at the first read of their fact, never when the factory is built, and never when a
 * higher level published (no DNS wait, no needless look-up).
 * <p>
 * Thread safety: all access is synchronized; reads after the freeze are rare (keyed locations bind once, tools).
 */
public final class ConfigFactsImpl implements ConfigFacts
{
    static final String PUBLISHER_CORE           = "core";
    static final String PUBLISHER_CODE           = "code";
    static final String PUBLISHER_COMPONENT_FILE = "component-file";

    private static final class Publication
    {
        final String               value;
        final ConfigFact.Level     level;
        final ConfigFact.Stability stability;
        final String               publisherID;

        Publication(String value, ConfigFact.Level level, ConfigFact.Stability stability, String publisherID)
            {
            this.value = value;
            this.level = level;
            this.stability = stability;
            this.publisherID = publisherID;
            }
    }

    private static final class Detection
    {
        final Supplier<String>     supplier;
        final ConfigFact.Stability stability;

        Detection(Supplier<String> supplier, ConfigFact.Stability stability)
            {
            this.supplier = supplier;
            this.stability = stability;
            }
    }

    private final Map<String, ConfigFactKeyInterface>   knownKeys          = new LinkedHashMap<>(); // by key name, core first
    private final Map<String, Set<String>>              declaredPublishers = new HashMap<>();       // key name -> module IDs
    private final Map<String, List<Publication>>        publications       = new HashMap<>();
    private final Map<String, Detection>                detections         = new HashMap<>();
    private final Map<String, String>                   detectedValues     = new HashMap<>();       // memo; absent = not run yet
    private final Set<String>                           detectionDone      = new HashSet<>();
    private final Map<String, Optional<ConfigFact>>     finalFacts         = new HashMap<>();       // memo after the freeze
    private       boolean                               frozen;
    private       ConfigLoggingInterface                logger             = NullLogging.getSingletonInstance();

    /**
     * facts with core's detection, from the facts package only (MLIB-159): host ({@link HostDetection}, UNKNOWN), user
     * ({@link UserDetection}, STABLE) and operating system ({@link PlatformDetection}, STABLE).
     *
     * @return new facts, nothing resolved yet
     */
    static ConfigFactsImpl standard()
        {
        ConfigFactsImpl facts = new ConfigFactsImpl();
        facts.setDetection(ConfigFactKey.HOST, HostDetection::hostName, ConfigFact.Stability.UNKNOWN);
        facts.setDetection(ConfigFactKey.USER, UserDetection::userName, ConfigFact.Stability.STABLE);
        facts.setDetection(ConfigFactKey.OS, ConfigFactsImpl::operatingSystemName, ConfigFact.Stability.STABLE);
        return facts;
        }

    /** @return the name of the detected operating system (an enum name such as {@code LINUX}); null if unknown */
    private static String operatingSystemName()
        {
        OperatingSystem os = PlatformDetection.operatingSystem();
        return (os == OperatingSystem.INVALID) ? null : os.name();
        }

    ConfigFactsImpl()
        {
        for (ConfigFactKey key : ConfigFactKey.values())
            { knownKeys.put(key.getKey(), key); }
        }

    /**
     * replace core's detection of one fact; before the first read of it. For tests and {@code setHostDetection}.
     */
    synchronized void setDetection(ConfigFactKeyInterface key, Supplier<String> supplier, ConfigFact.Stability stability)
        {
        knownKeys.putIfAbsent(key.getKey(), key);
        detections.put(key.getKey(), new Detection(supplier, stability));
        detectedValues.remove(key.getKey());
        detectionDone.remove(key.getKey());
        finalFacts.remove(key.getKey());
        }

    /**
     * new facts for a factory: the same detection, nothing published, nothing resolved. A builder may build several
     * factories; each gets its own facts.
     *
     * @return the new facts
     */
    synchronized ConfigFactsImpl withSameDetection()
        {
        ConfigFactsImpl copy = new ConfigFactsImpl();
        for (Map.Entry<String, Detection> e : detections.entrySet())
            {
            copy.knownKeys.putIfAbsent(e.getKey(), knownKeys.get(e.getKey()));
            copy.detections.put(e.getKey(), e.getValue());
            }
        return copy;
        }

    /**
     * take over the publications of other facts (those code made on the builder).
     *
     * @param other the facts to copy from
     * @throws IllegalStateException if these facts are final
     */
    void adoptPublications(ConfigFactsImpl other)
        {
        Map<ConfigFactKeyInterface, List<Publication>> snapshot = other.publicationsSnapshot(); // one lock at a time
        synchronized (this)
            {
            if (frozen)
                { throw new IllegalStateException("facts are final"); }
            for (Map.Entry<ConfigFactKeyInterface, List<Publication>> e : snapshot.entrySet())
                {
                knownKeys.putIfAbsent(e.getKey().getKey(), e.getKey());
                publications.computeIfAbsent(e.getKey().getKey(), k -> new ArrayList<>()).addAll(e.getValue());
                }
            }
        }

    private synchronized Map<ConfigFactKeyInterface, List<Publication>> publicationsSnapshot()
        {
        Map<ConfigFactKeyInterface, List<Publication>> copy = new LinkedHashMap<>();
        for (Map.Entry<String, List<Publication>> e : publications.entrySet())
            { copy.put(knownKeys.get(e.getKey()), new ArrayList<>(e.getValue())); }
        return copy;
        }

    /** @param logger the factory's logger, for conflicts and values without key forms */
    synchronized void setLogger(ConfigLoggingInterface logger)
        {
        this.logger = (logger != null) ? logger : NullLogging.getSingletonInstance();
        }

    /**
     * a key becomes known (a module's own key), without the right to publish it.
     *
     * @param key the key
     */
    synchronized void know(ConfigFactKeyInterface key)
        {
        knownKeys.putIfAbsent(key.getKey(), key);
        }

    /**
     * @param name a key name, case-insensitive
     * @return the known key of that name, or null
     */
    synchronized ConfigFactKeyInterface knownKey(String name)
        {
        return (name == null) ? null : knownKeys.get(name.trim().toLowerCase(Locale.ROOT));
        }

    /**
     * a module declared a fact key in its descriptor: it may publish it, and a key of its own becomes known.
     *
     * @param moduleID the module
     * @param key      the key
     */
    synchronized void declare(String moduleID, ConfigFactKeyInterface key)
        {
        knownKeys.putIfAbsent(key.getKey(), key);
        declaredPublishers.computeIfAbsent(key.getKey(), k -> new HashSet<>()).add(moduleID);
        }

    /**
     * @param moduleID the module
     * @return its publisher; checks that the module declared the key it publishes
     */
    ConfigFactsPublisher publisherFor(final String moduleID)
        {
        return new ConfigFactsPublisher()
            {
            @Override
            public void publish(ConfigFactKeyInterface key, String value, ConfigFact.Level level, ConfigFact.Stability stability)
                {
                if (level == ConfigFact.Level.DETECTED)
                    { throw new IllegalArgumentException("module "+moduleID+": level DETECTED is mConfig core's own"); }
                publishChecked(moduleID, key, value, level, stability);
                }

            @Override
            public boolean isFinal(ConfigFactKeyInterface key) { return ConfigFactsImpl.this.isFinal(key); }
            };
        }

    private synchronized void publishChecked(String moduleID, ConfigFactKeyInterface key, String value, ConfigFact.Level level, ConfigFact.Stability stability)
        {
        if (key == null)
            { throw new IllegalArgumentException("module "+moduleID+": fact key is null"); }
        Set<String> declared = declaredPublishers.get(key.getKey());
        if ((declared == null) || !declared.contains(moduleID))
            { throw new IllegalStateException("module "+moduleID+" publishes fact "+key.getKey()+" without declaring it in its descriptor"); }
        publish(key, value, level, stability, moduleID);
        }

    /**
     * publish a fact; core, code and component file use this directly.
     *
     * @throws IllegalArgumentException if an argument is null or the value empty
     * @throws IllegalStateException    if the facts are final
     */
    synchronized void publish(ConfigFactKeyInterface key, String value, ConfigFact.Level level, ConfigFact.Stability stability, String publisherID)
        {
        if ((key == null) || (key.getKey() == null) || (level == null) || (stability == null) || (publisherID == null))
            { throw new IllegalArgumentException("fact publication with a null argument"); }
        if ((value == null) || value.trim().isEmpty())
            { throw new IllegalArgumentException("fact "+key.getKey()+": empty value"); }
        if (frozen)
            { throw new IllegalStateException("fact "+key.getKey()+" is final; facts are fixed once the factory is built"); }
        knownKeys.putIfAbsent(key.getKey(), key);
        publications.computeIfAbsent(key.getKey(), k -> new ArrayList<>()).add(new Publication(value, level, stability, publisherID));
        }

    /**
     * @param key   the key
     * @param level the level
     * @return true if someone published the fact at that level
     */
    synchronized boolean isPublishedAt(ConfigFactKeyInterface key, ConfigFact.Level level)
        {
        List<Publication> list = publications.get(key.getKey());
        if (list == null)
            { return false; }
        for (Publication p : list)
            {
            if (p.level == level)
                { return true; }
            }
        return false;
        }

    /**
     * @param key         the key
     * @param publisherID a publisher
     * @return true if anyone but that publisher asserted the fact (level EXPLICIT)
     */
    synchronized boolean isAssertedByOtherThan(ConfigFactKeyInterface key, String publisherID)
        {
        List<Publication> list = publications.get(key.getKey());
        if (list == null)
            { return false; }
        for (Publication p : list)
            {
            if ((p.level == ConfigFact.Level.EXPLICIT) && !p.publisherID.equals(publisherID))
                { return true; }
            }
        return false;
        }

    /**
     * make the facts final: from now on, publishing fails. Conflicts are reported here (WARNING); values detected
     * by core stay unresolved until their first read.
     */
    synchronized void freeze()
        {
        if (frozen)
            { return; }
        frozen = true;
        for (String name : publications.keySet())
            {
            Optional<ConfigFact> fact = resolve(name);
            finalFacts.put(name, fact);
            if (fact.isPresent() && fact.get().isConflicted())
                {
                logger.warn("fact "+name+" is conflicted: "+LogSafe.text(fact.get().getDisplayValue())+" ("+fact.get().getPublisherID()+") and "
                        +LogSafe.text(String.valueOf(fact.get().getConflictingValues()))+", all at level "+fact.get().getLevel()
                        +"; locations keyed by it are skipped. Assert the value in code (setFact) to resolve it.");
                }
            }
        }

    /**
     * @param key the key
     * @return true once the facts are final
     */
    synchronized boolean isFinal(ConfigFactKeyInterface key)
        {
        return frozen;
        }

    /** @return true once all facts are final (the end of {@code build()}) */
    synchronized boolean isFrozen()
        {
        return frozen;
        }

    @Override
    public synchronized Optional<ConfigFact> get(ConfigFactKeyInterface key)
        {
        return (key == null) ? Optional.empty() : get(key.getKey());
        }

    @Override
    public synchronized Optional<ConfigFact> get(String key)
        {
        if (key == null)
            { return Optional.empty(); }
        String name = key.trim().toLowerCase(Locale.ROOT);
        if (!knownKeys.containsKey(name))
            { return Optional.empty(); }
        if (frozen)
            {
            Optional<ConfigFact> memo = finalFacts.get(name);
            if (memo == null)
                {
                memo = resolve(name);
                finalFacts.put(name, memo);
                }
            return memo;
            }
        return resolve(name); // before the freeze: the current state; publications may still come
        }

    @Override
    public synchronized Set<ConfigFactKeyInterface> keys()
        {
        Set<ConfigFactKeyInterface> result = new LinkedHashSet<>();
        for (Map.Entry<String, ConfigFactKeyInterface> e : knownKeys.entrySet())
            {
            if (get(e.getKey()).isPresent())
                { result.add(e.getValue()); }
            }
        return Collections.unmodifiableSet(result);
        }

    /** @return one line with every fact, for the DEBUG line at factory start; resolves detected values */
    synchronized String describe()
        {
        StringBuilder sb = new StringBuilder();
        for (ConfigFactKeyInterface key : keys())
            {
            ConfigFact f = get(key).get();
            if (sb.length() > 0)
                { sb.append(", "); }
            sb.append(key.getKey()).append('=').append(LogSafe.text(f.getDisplayValue())).append(" (").append(f.getLevel())
              .append(", ").append(f.getStability()).append(f.isConflicted() ? ", CONFLICTED" : "").append(')');
            }
        return (sb.length() == 0) ? "none" : sb.toString();
        }

    private Optional<ConfigFact> resolve(String name)
        {
        ConfigFactKeyInterface key = knownKeys.get(name);
        List<Publication> list = publications.get(name);
        if ((list != null) && !list.isEmpty())
            {
            ConfigFact.Level top = null;
            for (Publication p : list)
                {
                if ((top == null) || (p.level.ordinal() < top.ordinal()))
                    { top = p.level; }
                }
            Publication winner = null;
            List<String> conflicting = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (Publication p : list)
                {
                if (p.level != top)
                    { continue; }
                String comparable = p.value.trim().toLowerCase(Locale.ROOT);
                if (winner == null)
                    {
                    winner = p;
                    seen.add(comparable);
                    }
                else if (seen.add(comparable))
                    { conflicting.add(p.value); }
                }
            return Optional.of(fact(key, winner.value, winner.stability, winner.level, winner.publisherID, conflicting));
            }
        Detection detection = detections.get(name);
        if (detection == null)
            { return Optional.empty(); }
        String value = detectedValue(name, detection);
        if ((value == null) || value.trim().isEmpty())
            { return Optional.empty(); }
        return Optional.of(fact(key, value, detection.stability, ConfigFact.Level.DETECTED, PUBLISHER_CORE, Collections.emptyList()));
        }

    private String detectedValue(String name, Detection detection)
        {
        if (!detectionDone.contains(name))
            {
            String value;
            try
                { value = detection.supplier.get(); }
            catch (RuntimeException e) // detection never fails the factory
                { value = null; }
            detectedValues.put(name, value);
            detectionDone.add(name);
            }
        return detectedValues.get(name);
        }

    private ConfigFact fact(ConfigFactKeyInterface key, String value, ConfigFact.Stability stability, ConfigFact.Level level, String publisherID, List<String> conflicting)
        {
        List<String> forms = FactKeyForms.of(key, value);
        if (forms.isEmpty() && (key.getKeyedScope() != null) && conflicting.isEmpty())
            { logger.debug("fact "+key.getKey()+" = "+LogSafe.text(value)+" is no valid key (RFC 1123 host name rules); it keys no location"); }
        return new ConfigFact(key, value.trim(), forms, stability, level, publisherID, conflicting);
        }
}
//___EOF___
