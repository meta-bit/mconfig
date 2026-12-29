/*
 * Copyright (c) 2018-2026 metabit GmbH.
 * Licensed under the mConfig Design Integrity License (v0.7.26 - 1.0.0-pre),
 * based on the Polyform Shield License 1.0.0.
 * See mConfigCore/LICENSE.md for details.
 */

package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigFact;
import org.metabit.platform.support.config.ConfigFactKeyInterface;
import org.metabit.platform.support.config.ConfigFacts;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigFormatInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.spi.LogSafe;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * a search location keyed by a fact (MLIB-157/158), e.g. {@code /mconfig/hosts/{host}}: registered by a storage, bound
 * by the factory once the facts are final, one location per key form ({@link #bind}). Only the bound locations take
 * part in reading and writing; this one is their parent and shows the template.
 * <p>
 * Immutable. Equality: same storage and same template; the binding function does not count.
 */
public final class KeyedConfigLocation implements ConfigStorageLocation
{
    private final ConfigScope              scope;
    private final ConfigStorageInstance    storage;
    private final ConfigFormatInterface    format;
    private final ConfigFactKeyInterface   factKey;
    private final String                   template;
    private final Function<String, Object> handleForKeyForm;
    private final boolean                  readOnly;
    private final boolean                  shared;

    /**
     * @param scope            the scope; not null
     * @param storage          the storage instance; not null
     * @param format           the format, or null
     * @param factKey          the fact the location is keyed by; not null
     * @param template         how the location reads unbound, e.g. {@code /mconfig/hosts/{host}}; not null
     * @param handleForKeyForm gives the storage's handle for one key form; not null
     * @param readOnly         true if nothing may ever be written to its bound locations
     * @param shared           true if others see it too
     * @throws ConfigException {@code ARGUMENT_INVALID} if an argument that must not be null is null
     */
    public KeyedConfigLocation(ConfigScope scope, ConfigStorageInstance storage, ConfigFormatInterface format, ConfigFactKeyInterface factKey,
                               String template, Function<String, Object> handleForKeyForm, boolean readOnly, boolean shared)
        {
        if ((scope == null) || (storage == null) || (factKey == null) || (template == null) || (handleForKeyForm == null))
            { throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID); }
        this.scope = scope;
        this.storage = storage;
        this.format = format;
        this.factKey = factKey;
        this.template = template;
        this.handleForKeyForm = handleForKeyForm;
        this.readOnly = readOnly;
        this.shared = shared;
        }

    /** @return the fact this location is keyed by */
    public ConfigFactKeyInterface getFactKey() { return factKey; }

    /** @return the template, e.g. {@code /mconfig/hosts/{host}} */
    public String getTemplate() { return template; }

    /** @return this location marked shared: an equal copy, or this if it is shared already */
    public KeyedConfigLocation withShared()
        {
        return shared ? this : new KeyedConfigLocation(scope, storage, format, factKey, template, handleForKeyForm, readOnly, true);
        }

    /**
     * the bound locations: one per key form of the fact, the least specific first, so the most specific ranks highest
     * (a later search location ranks higher within its scope; D4). Write rule (D5): a shared location is writable
     * only if the fact is STABLE.
     *
     * @param facts  the factory's facts, final
     * @param logger for the reason a binding is skipped
     * @return the bound locations; empty if the fact has no value, no key forms, or is conflicted
     */
    List<ConfigStorageLocation> bind(ConfigFacts facts, ConfigLoggingInterface logger)
        {
        Optional<ConfigFact> fact = facts.get(factKey);
        if (!fact.isPresent())
            {
            logger.debug("keyed location "+LogSafe.text(toLocationString())+" skipped: fact "+factKey.getKey()+" has no value");
            return Collections.emptyList();
            }
        if (fact.get().getKeyForms().isEmpty())
            {
            logger.debug("keyed location "+LogSafe.text(toLocationString())+" skipped: fact "+factKey.getKey()
                    +(fact.get().isConflicted() ? " is conflicted" : " = "+LogSafe.text(fact.get().getDisplayValue())+" is no valid key"));
            return Collections.emptyList();
            }
        String reason = null;
        if (readOnly)
            { reason = "marked read-only by its storage"; }
        else if (shared && (fact.get().getStability() != ConfigFact.Stability.STABLE))
            {
            reason = "shared location keyed by fact "+factKey.getKey()+", which is "+fact.get().getStability()
                     +" (not STABLE); assert it in code (setFact) to write here";
            }
        List<String> forms = new ArrayList<>(fact.get().getKeyForms());
        Collections.reverse(forms); // least specific first: ranks lowest
        List<ConfigStorageLocation> bound = new ArrayList<>(forms.size());
        for (String form : forms)
            {
            Object handle;
            try
                { handle = handleForKeyForm.apply(form); }
            catch (RuntimeException e)
                {
                logger.warn("keyed location "+LogSafe.text(toLocationString())+": storage gave no handle for "+LogSafe.text(form)+" ("+e.getClass().getName()+")");
                continue;
                }
            if (handle != null)
                { bound.add(ConfigLocationImpl.boundFrom(this, handle, reason)); }
            }
        return bound;
        }

    @Override
    public ConfigScope getScope() { return scope; }

    @Override
    public ConfigStorageInstance getStorage() { return storage; }

    /** @return the template; storages never get this location, only its bound ones */
    @Override
    public Object getHandle() { return template; }

    @Override
    public ConfigFormatInterface getStorageFormat() { return format; }

    @Override
    public ConfigStorageLocation getParent() { return null; }

    @Override
    public ConfigStorageLocation child(ConfigFormatInterface childFormat, Object handle)
        { return new ConfigLocationImpl(this, childFormat, handle); }

    @Override
    public ConfigStorageLocation derive(Path file)
        { return new ConfigLocationImpl(this, format, file); }

    /** never written to itself; its bound locations have their own rule */
    @Override
    public boolean isWriteable() { return false; }

    @Override
    public boolean isShared() { return shared; }

    /** @return the template as the storage's location, e.g. {@code config:[HOST]:zookeeper:/mconfig/hosts/{host}} */
    @Override
    public String toLocationString()
        {
        return "config:["+scope+"]:"+storage.getInstanceID()+":"+(template.startsWith("/") ? "" : "/")+template;
        }

    /** an unbound location has no URI; its bound locations have */
    @Override
    public URI getURI(String key, String optionalFragment) { return null; }

    @Override
    public String toString() { return toLocationString(); }

    @Override
    public boolean equals(Object o)
        {
        if (this == o) return true;
        if (!(o instanceof KeyedConfigLocation)) return false;
        KeyedConfigLocation that = (KeyedConfigLocation) o;
        return Objects.equals(storage, that.storage) && template.equals(that.template);
        }

    @Override
    public int hashCode() { return Objects.hash(storage, template); }
}
//___EOF___
