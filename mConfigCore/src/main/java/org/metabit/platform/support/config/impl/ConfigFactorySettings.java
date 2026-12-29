/*
 * Copyright (c) 2018-2026 metabit GmbH.
 * Licensed under the mConfig Design Integrity License (v0.7.26 - 1.0.0-pre),
 * based on the Polyform Shield License 1.0.0.
 * See mConfigCore/LICENSE.md for details.
 */

package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.LogSafe;

import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.*;
import java.util.regex.Pattern;

/**
 * configuration for all the settings a ConfigFactory can have.
 * The possible keys are listed in the ConfigFactory.Feature enum.
 * This is providing type-safe access for these features, to fail early if something is amiss.
 * the getters will return null if feature is not set, except for the boolean (default false).
 */
public class ConfigFactorySettings implements FactorySettings
{
    public static final  Pattern validPathPatternAllowsEmpty = Pattern.compile("^[\\w\\s\\-.]*(?:/(?:\\w|\\s|-|\\.)+)*$"); // word-letters and spaces, with slashes allowed.
    public static final  Pattern validPathPattern            = Pattern.compile("^(?:\\w|\\s|-|\\.)+(?:/(?:\\w|\\s|-|\\.)+)*$"); // word-letters and spaces, with slashes allowed.
    public static final  Pattern validIdPattern              = Pattern.compile("^[\\w\\s.-]+$"); // simple ID, no slashes or dots traversal.
    private static final String  TYPE_MISMATCH_MSG           = "type mismatch: trying to set {0} with {1} value; but its type is {2}";

    private final Map<ConfigFeatureInterface, Object> settings    = new HashMap<>();
    private final Map<String, Object>                 rawSettings = new HashMap<>();
    private final Map<Path, ConfigScope>              directories = new HashMap<>();
    private final java.util.Set<String>               explicitlySet = new java.util.HashSet<>(); // feature names, upper case
    private final Map<String, String>                 deprecatedNamesUsed = new LinkedHashMap<>(); // old name -> feature name
    private       FeatureCatalogue                    catalogue;  // null until build() knows the modules

    /**
     * from now on, look feature names up in this factory's catalogue instead of the static registry (MLIB-169).
     *
     * @param catalogue the features of core and the accepted modules
     */
    void useCatalogue(FeatureCatalogue catalogue)
        {
        this.catalogue = catalogue;
        }

    /** @return the factory's feature catalogue; null before {@code build()} has loaded the modules */
    public FeatureCatalogue getFeatureCatalogue()
        {
        return catalogue;
        }

    /**
     * look a feature up by name: in the factory's catalogue once {@code build()} has loaded the modules, before that
     * in the static registry.
     *
     * @param name a feature name or deprecated alias, case-insensitive
     * @return the feature, or null if unknown
     */
    @SuppressWarnings("deprecation")
    public ConfigFeatureInterface lookupFeature(String name)
        {
        return (catalogue != null) ? catalogue.get(name) : ConfigFeatureRegistry.get(name);
        }

    /**
     * @param name a name, case-insensitive
     * @return true for a deprecated alias, looked up like {@link #lookupFeature(String)}
     */
    @SuppressWarnings("deprecation")
    public boolean isDeprecatedFeatureName(String name)
        {
        return (catalogue != null) ? catalogue.isDeprecatedAlias(name) : ConfigFeatureRegistry.isDeprecatedAlias(name);
        }

    // HOSTNAME, CURRENT_USER_ID and CURRENT_PLATFORM_OS are facts masquerading as features (MLIB-157 D6; deprecated
    // since 0.9.2): unless set explicitly, reads are answered by the facts, where the host name is determined on first
    // read (the lookup may fail or take long). The facts belong to the factory; the builder gives each factory its own
    // (useFacts).
    private volatile ConfigFactsImpl facts = ConfigFactsImpl.standard();

    public ConfigFactorySettings() { initDefaults(this); }

    /**
     * implementation of {@link FactorySettings#of(Map)}: settings outside a factory, read-only.
     *
     * @param values feature values; features not listed keep their defaults
     * @return a read-only view; the settings behind it are not reachable from outside
     * @throws IllegalArgumentException if a value does not fit its feature's value type
     */
    @SuppressWarnings("unchecked")
    public static FactorySettings immutableOf(Map<? extends ConfigFeatureInterface, ?> values)
        {
        ConfigFactorySettings s = new ConfigFactorySettings();
        if (values != null)
            {
            for (Map.Entry<? extends ConfigFeatureInterface, ?> e : values.entrySet())
                {
                ConfigFeatureInterface feature = e.getKey();
                Object value = e.getValue();
                if (feature == null)
                    { throw new IllegalArgumentException("null feature"); }
                try
                    {
                    switch (feature.getValueType())
                        {
                        case BOOLEAN:       s.setBoolean(feature, (Boolean) value); break;
                        case STRING:        s.setString(feature, (String) value); break;
                        case NUMBER:        s.setInteger(feature, (value == null) ? null : ((Number) value).intValue()); break;
                        case STRINGLIST:    s.setStrings(feature, (List<String>) value); break;
                        case SPECIAL_CLASS: s.setObject(feature, value); break;
                        default:            throw new IllegalArgumentException("unknown value type of "+feature.name());
                        }
                    }
                catch (ClassCastException | ConfigException ex)
                    {
                    throw new IllegalArgumentException(feature.name()+": value does not fit value type "+feature.getValueType(), ex);
                    }
                }
            }
        return new ReadOnlySettings(s);
        }

    /** @return a read-only view of these settings; it shows later changes, but can't make any, not even by a cast */
    public FactorySettings readOnly()
        {
        return new ReadOnlySettings(this);
        }

    /** read-only view, so the settings of {@link #immutableOf(Map)} can't be changed by a cast. */
    private static final class ReadOnlySettings implements FactorySettings
    {
        private final ConfigFactorySettings s;

        ReadOnlySettings(ConfigFactorySettings s) { this.s = s; }

        @Override public Boolean getBoolean(ConfigFeatureInterface feature) { return s.getBoolean(feature); }
        @Override public String getString(ConfigFeatureInterface feature) { return s.getString(feature); }
        @Override public Integer getInteger(ConfigFeatureInterface feature) { return s.getInteger(feature); }
        @Override public List<String> getStrings(ConfigFeatureInterface feature) { return s.getStrings(feature); }
        @Override public <T> T getObject(ConfigFeatureInterface feature, Class<T> expectedClass) { return s.getObject(feature, expectedClass); }
        @Override public boolean isSet(ConfigFeatureInterface feature) { return s.isSet(feature); }
        @Override public boolean isExplicitlySet(ConfigFeatureInterface feature) { return s.isExplicitlySet(feature); }
        @Override public ConfigFeatureInterface lookupFeature(String name) { return s.lookupFeature(name); }
    }

    public static void initDefaults(ConfigFactorySettings cfs)
        {
        // core features first, directly: they register themselves only when ConfigFeature is initialised, which may
        // not have happened yet when the first settings of a JVM are created (then the registry is empty)
        for (ConfigFeature feature : ConfigFeature.values())
            {
            Object o = feature.getDefaultValue();
            if (o != null)
                {
                cfs.putDefault(feature, o);
                }
            }
        for (ConfigFeatureInterface feature : ConfigFeatureRegistry.getAll().values())
            {
            Object o = feature.getDefaultValue();
            if (o != null)
                {
                cfs.putDefault(feature, o);
                }
            }
        }

    private void putDefault(ConfigFeatureInterface feature, Object value)
        {
        settings.put(feature, value);
        }

    private void putInternal(ConfigFeatureInterface feature, Object value)
        {
        settings.put(feature, value);
        explicitlySet.add(feature.name().toUpperCase(java.util.Locale.ROOT));
        }

    /**
     * Check whether a feature was set explicitly (by code, runtime settings or self-configuration),
     * as opposed to holding its default value.
     *
     * @param featureName the feature name, case-insensitive
     * @return true if explicitly set
     */
    public boolean isExplicitlySet(final String featureName)
        {
        return explicitlySet.contains(featureName.toUpperCase(java.util.Locale.ROOT));
        }

    @Override
    public boolean isExplicitlySet(final ConfigFeatureInterface feature)
        {
        return (feature != null) && isExplicitlySet(feature.name());
        }

    @SuppressWarnings("deprecation") // the fact-like features are answered here until they are removed
    private Object get(ConfigFeatureInterface feature)
        {
        Object value = settings.get(feature);
        if (value == null && feature == ConfigFeature.HOSTNAME)
            return factValue(ConfigFactKey.HOST);
        if (value == null && feature == ConfigFeature.CURRENT_USER_ID)
            return factValue(ConfigFactKey.USER);
        if (value == null && feature == ConfigFeature.CURRENT_PLATFORM_OS)
            {
            // the fact, as the feature's (deprecated) type; null if the operating system is not known
            String os = factValue(ConfigFactKey.OS);
            return (os == null) ? null : org.metabit.platform.support.osdetection.OperatingSystem.of(
                    org.metabit.platform.support.config.facts.OperatingSystem.fromName(os));
            }
        return value;
        }

    private String factValue(ConfigFactKey key)
        {
        return facts.get(key).map(ConfigFact::getDisplayValue).orElse(null);
        }

    /** @return the facts that answer {@code HOSTNAME} and {@code CURRENT_USER_ID} when they are not set explicitly */
    ConfigFactsImpl facts()
        {
        return facts;
        }

    /** @param factoryFacts the facts of the factory being built */
    void useFacts(ConfigFactsImpl factoryFacts)
        {
        this.facts = factoryFacts;
        }

    /**
     * Compatibility with Map interface (previously inherited)
     */
    public Object get(Object key)
        {
        if (key instanceof ConfigFeatureInterface)
            {
            return get((ConfigFeatureInterface) key);
            }
        return null;
        }

    /**
     * replace the host name determination; for tests.
     *
     * @param detection supplies the host name; null for none
     */
    void setHostDetection(final java.util.function.Supplier<String> detection)
        {
        facts.setDetection(ConfigFactKey.HOST, detection, ConfigFact.Stability.UNKNOWN);
        }

    public boolean isSet(final ConfigFeature feature)
        {
        return isSet((ConfigFeatureInterface) feature);
        }

    /**
     * Check if a feature is set by interface.
     */
    public boolean isSet(final ConfigFeatureInterface feature)
        {
        if (feature.getValueType() == ConfigFeature.ValueType.BOOLEAN)
            return true; // booleans always have a value (default is "false")
        return this.get(feature) != null;
        }

    /**
     * Check if a feature is set by name.
     *
     * @param featureName the name of the feature
     * @return true if set
     */
    public boolean isSet(final String featureName)
        {
        ConfigFeatureInterface feature = lookupFeature(featureName);
        if (feature != null)
            {
            return isSet(feature);
            }
        return rawSettings.containsKey(featureName);
        }

    private <T> T getFeatureTyped(ConfigFeatureInterface feature, java.util.function.Function<Object, T> converter, ConfigFeature.ValueType expectedType)
        {
        if (feature.getValueType() != expectedType)
            throw new IllegalArgumentException(MessageFormat.format(TYPE_MISMATCH_MSG, feature.name(), expectedType.name(), feature.getValueType().name()));
        Object v = get(feature);
        if (v == null) v = feature.getDefaultValue();
        if (v == null) return null;
        return converter.apply(v);
        }

    public Boolean getBoolean(final ConfigFeature feature) { return getBoolean((ConfigFeatureInterface) feature); }
    public Boolean getBoolean(final ConfigFeatureInterface feature)
        {
        Boolean b = getFeatureTyped(feature, v -> (Boolean) v, ConfigFeature.ValueType.BOOLEAN);
        if (b != null) return b;
        Object def = feature.getDefaultValue();
        if (def instanceof Boolean) return (Boolean) def;
        return Boolean.FALSE;
        }

    public String getString(final ConfigFeature feature) { return getString((ConfigFeatureInterface) feature); }
    public String getString(final ConfigFeatureInterface feature)
        { return getFeatureTyped(feature, String::valueOf, ConfigFeature.ValueType.STRING); }

    public Integer getInteger(final ConfigFeature feature) { return getInteger((ConfigFeatureInterface) feature); }
    public Integer getInteger(final ConfigFeatureInterface feature)
        {
        // a NUMBER default may be declared as a Long (e.g. a size in bytes); read every Number as an int
        Integer i = getFeatureTyped(feature, v -> ((Number) v).intValue(), ConfigFeature.ValueType.NUMBER);
        if (i != null) return i;
        Object def = feature.getDefaultValue();
        if (def instanceof Integer) return (Integer) def;
        return 0;
        }

    public List<String> getStrings(final ConfigFeature feature) { return getStrings((ConfigFeatureInterface) feature); }
    public List<String> getStrings(final ConfigFeatureInterface feature)
        {
        if (feature.getValueType() != ConfigFeature.ValueType.STRINGLIST)
            throw new IllegalArgumentException(MessageFormat.format(TYPE_MISMATCH_MSG, feature.name(), "List of Strings", feature.getValueType().name()));
        Object value = get(feature);
        if (value == null) value = feature.getDefaultValue(); // like the other getters; e.g. a module feature known only later
        if (value == null) return Collections.emptyList();
        if (!(value instanceof List)) return Collections.singletonList(String.valueOf(value));
        List<String> out = new ArrayList<>();
        for (Object e : (List<?>) value) out.add(String.valueOf(e));
        return Collections.unmodifiableList(out);
        }

    public <T> T getObject(final ConfigFeature feature, final Class<T> expectedClass)
        {
        return getObject((ConfigFeatureInterface) feature, expectedClass);
        }

    /**
     * Get an object feature value by interface.
     */
    public <T> T getObject(final ConfigFeatureInterface feature, final Class<T> expectedClass)
        {
        if (feature == null || expectedClass == null)
            throw new IllegalArgumentException("feature and expectedClass must not be null");

        if (feature.getValueType() != ConfigFeature.ValueType.SPECIAL_CLASS)
            throw new IllegalArgumentException(feature.name()+" is asked to get a special object value, but entry doesn't have that type");

        Object value = get(feature);
        if (value == null)
            return null;

        if (expectedClass.isInstance(value))
            return expectedClass.cast(value);

        if (feature.getClassType() != null && expectedClass.isAssignableFrom(feature.getClassType()))
            return expectedClass.cast(value);

        throw new IllegalArgumentException(
                feature.name()+" is asked to get a special object value of type "+expectedClass.getCanonicalName()+
                        ", but stored value is of type "+value.getClass().getCanonicalName());
        }

    public Map<String, String> getStringMap(final ConfigFeature feature)
        {
        return getStringMap((ConfigFeatureInterface) feature);
        }

    /**
     * Get a string map feature value by interface.
     */
    public Map<String, String> getStringMap(final ConfigFeatureInterface feature)
        {
        if (feature.getValueType() != ConfigFeature.ValueType.SPECIAL_CLASS)
            throw new IllegalArgumentException(feature.name()+" is asked for Map<String,String>, but entry doesn't have SPECIAL_CLASS type");

        Object value = get(feature);
        if (value == null)
            return Collections.emptyMap();

        if (!(value instanceof Map))
            throw new IllegalArgumentException(feature.name()+" is expected to hold Map<String,String> but stored type is "+value.getClass().getCanonicalName());

        Map<?, ?> raw = (Map<?, ?>) value;
        Map<String, String> result = new HashMap<>(raw.size());
        for (Map.Entry<?, ?> e : raw.entrySet())
            {
            if (!(e.getKey() instanceof String) || !(e.getValue() instanceof String))
                throw new IllegalArgumentException(feature.name()+" must be a Map<String,String>, but found entry type "+
                        (e.getKey() == null ? "null" : e.getKey().getClass().getSimpleName())+"->"+
                        (e.getValue() == null ? "null" : e.getValue().getClass().getSimpleName()));
            result.put((String) e.getKey(), (String) e.getValue());
            }
        return Collections.unmodifiableMap(result);
        }

    private void setFeatureTyped(ConfigFeatureInterface feature, Object value, ConfigFeature.ValueType expectedType)
        {
        if (feature.getValueType() != expectedType)
            throw new IllegalArgumentException(MessageFormat.format(TYPE_MISMATCH_MSG, feature.name(), expectedType.name(), feature.getValueType().name()));
        putInternal(feature, value);
        }

    public void setBoolean(final ConfigFeature feature, final Boolean value) { setBoolean((ConfigFeatureInterface) feature, value); }
    public void setBoolean(final ConfigFeatureInterface feature, final Boolean value)
        { setFeatureTyped(feature, value, ConfigFeature.ValueType.BOOLEAN); }

    public void setString(final ConfigFeature feature, final String value) { setString((ConfigFeatureInterface) feature, value); }
    public void setString(final ConfigFeatureInterface feature, final String value)
        {
        if (feature.getValueType() != ConfigFeature.ValueType.STRING)
            throw new IllegalArgumentException(MessageFormat.format(TYPE_MISMATCH_MSG, feature.name(), "String", feature.getValueType().name()));
        if (value == null)
            throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID, feature.name()+" must not be null");

        if (feature instanceof ConfigFeature)
            {
            switch ((ConfigFeature) feature)
                {
                case COMPANY_NAME:
                case APPLICATION_NAME:
                    if (!value.isEmpty() && (!validIdPattern.matcher(value).matches() || value.contains("..")))
                        throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID, feature.name()+" is not a valid name: "+LogSafe.text(value));
                    break;
                case SUB_PATH:
                    if (!value.isEmpty() && (!validPathPattern.matcher(value).matches() || value.contains("..")))
                        throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID, feature.name()+" is not a valid path: "+LogSafe.text(value));
                    break;
                default:
                    break;
                }
            }
        putInternal(feature, value);
        }

    public void setStrings(final ConfigFeature feature, final List<String> values) { setStrings((ConfigFeatureInterface) feature, values); }
    public void setStrings(final ConfigFeatureInterface feature, final List<String> values)
        { setFeatureTyped(feature, values, ConfigFeature.ValueType.STRINGLIST); }

    public void setInteger(final ConfigFeature feature, final Integer value) { setInteger((ConfigFeatureInterface) feature, value); }
    public void setInteger(final ConfigFeatureInterface feature, final Integer value)
        { setFeatureTyped(feature, value, ConfigFeature.ValueType.NUMBER); }

    public void setObject(final ConfigFeature feature, final Object value)
        {
        setObject((ConfigFeatureInterface) feature, value);
        }

    /**
     * Set an object feature value by interface.
     */
    public void setObject(final ConfigFeatureInterface feature, final Object value)
        {
        if (feature.getValueType() != ConfigFeature.ValueType.SPECIAL_CLASS)
            throw new IllegalArgumentException(MessageFormat.format(TYPE_MISMATCH_MSG, feature.name(), "special object", feature.getValueType().name()));

        if (value == null)
            {
            putInternal(feature, null);
            return;
            }

        // Validation logic
        if (feature instanceof ConfigFeature)
            {
            ConfigFeature cf = (ConfigFeature) feature;
            if (!cf.isSpecialClassType(value.getClass()))
                throw new IllegalArgumentException(MessageFormat.format(TYPE_MISMATCH_MSG, cf.name(), "special object", cf.getValueType().name()));

            if (cf == ConfigFeature.TEST_ENVIRONMENT)
                {
                if (!(value instanceof Map))
                    throw new IllegalArgumentException("TEST_ENVIRONMENT must be a Map<String,String>");
                }
            }
        else if (feature.getClassType() != null && !feature.getClassType().isInstance(value))
            {
            throw new IllegalArgumentException(MessageFormat.format(TYPE_MISMATCH_MSG, feature.name(), "special object", feature.getValueType().name()));
            }

        putInternal(feature, value);
        }

    /**
     * Set a feature by name (string-based).
     */
    @SuppressWarnings("unchecked")
    public void setFeature(String name, Object value)
        {
        ConfigFeatureInterface feature = lookupFeature(name);
        if (feature != null)
            {
            noteDeprecatedName(name, feature);
            switch (feature.getValueType())
                {
                case BOOLEAN:
                    setBoolean(feature, (Boolean) value);
                    break;
                case STRING:
                    setString(feature, (String) value);
                    break;
                case NUMBER:
                    setInteger(feature, (Integer) value);
                    break;
                case STRINGLIST:
                    setStrings(feature, (List<String>) value);
                    break;
                case SPECIAL_CLASS:
                    setObject(feature, value);
                    break;
                }
            }
        else
            {
            rawSettings.put(name, value);
            explicitlySet.add(name.toUpperCase(java.util.Locale.ROOT));
            }
        }

    public Map<Path, ConfigScope> getDirectories() { return directories; }

    /**
     * a feature set by a deprecated name: remembered for a warning, which the builder issues once a logger exists.
     */
    void noteDeprecatedName(String usedName, ConfigFeatureInterface feature)
        {
        if (isDeprecatedFeatureName(usedName))
            { deprecatedNamesUsed.put(usedName, feature.name()); }
        }

    /**
     * @return deprecated feature names used so far, mapped to the current name; the record is cleared
     */
    Map<String, String> drainDeprecatedNamesUsed()
        {
        Map<String, String> copy = new LinkedHashMap<>(deprecatedNamesUsed);
        deprecatedNamesUsed.clear();
        return copy;
        }

    /**
     * after module features were registered ({@link ModuleCatalogue}): values set by name before, while their
     * feature was still unknown (code calling {@code setFeature(String, Object)}, runtime settings), become typed
     * settings. Text values are converted like those from {@code mconfig.properties}.
     *
     * @return names whose value could not be converted; they stay raw
     */
    List<String> adoptRawSettings()
        {
        List<String> failed = new ArrayList<>();
        java.util.Iterator<Map.Entry<String, Object>> it = rawSettings.entrySet().iterator();
        while (it.hasNext())
            {
            Map.Entry<String, Object> entry = it.next();
            ConfigFeatureInterface feature = lookupFeature(entry.getKey());
            if (feature == null)
                { continue; }
            noteDeprecatedName(entry.getKey(), feature);
            try
                {
                Object value = entry.getValue();
                if ((value instanceof String) && (feature.getValueType() != ConfigFeature.ValueType.STRING))
                    { SelfConfigurator.applyValue(this, feature, (String) value); }
                else
                    { setFeature(feature.name(), value); }
                it.remove();
                }
            catch (RuntimeException e)
                { failed.add(entry.getKey()); }
            }
        return failed;
        }

    public void addDirectory(Path path, ConfigScope scope) { directories.put(path, scope); }

    /**
     * Internal access to settings for debugging.
     */
    void forEach(java.util.function.BiConsumer<ConfigFeatureInterface, Object> action)
        {
        settings.forEach(action);
        }
}
//___EOF___
