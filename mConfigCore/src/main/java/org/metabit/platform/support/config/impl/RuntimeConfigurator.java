package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigFeatureInterface;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Handles processing of MCONFIG_RUNTIME_* environment variables.
 * <p>
 * Core's own runtime settings are {@link #CORE_RUNTIME_SETTINGS}. Modules offer theirs in their descriptors
 * ({@code ConfigModuleDescriptor.Builder.runtimeSetting(name, feature)}, since 0.9.0, MLIB-169); core knows no module
 * by name.
 */
public class RuntimeConfigurator
{
    private static final String PREFIX = "MCONFIG_RUNTIME_";

    private static final String SYSPROP_PREFIX = "mconfig.runtime.";

    /** core's own runtime-setting names, without {@code MCONFIG_RUNTIME_}; reserved, no module may use them. */
    static final Set<String> CORE_RUNTIME_SETTINGS = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            "DEBUG_LEVEL", "DEBUG_OUTPUT", "DISABLE_MODULES", "TEST_MODE")));

    /**
     * applies runtime settings from environment variables and JVM system properties.
     * <p>
     * System properties are accepted in two forms: {@code -Dmconfig.runtime.files.max.size=...}
     * (mapped to {@code MCONFIG_RUNTIME_FILES_MAX_SIZE}), or verbatim as {@code -DMCONFIG_RUNTIME_...}.
     * On a name clash, the system property takes precedence over the environment variable.
     * Both are only evaluated if {@link ConfigFeature#ALLOW_MCONFIG_RUNTIME_SETTINGS} is set.
     * Features that only code may set ({@link ConfigFeature.SettingLevel#CODE_ONLY}) are refused. A limit that only
     * code may loosen ({@link ConfigFeature.SettingOverride}) is taken only if it moves the setting the allowed way.
     * <p>
     * This runs before the logger exists (runtime settings may change logging), so problems are
     * returned for the caller to log.
     *
     * @param settings        the settings to apply to
     * @param moduleSettings  the runtime settings the modules offer: name (upper case, without prefix) to feature
     * @param unknown         receives the names no core setting or module offers, and values that don't fit
     * @param overridden      receives a description of each value ignored because of its setting override;
     *                        it holds text from the environment, so escape it for logging
     * @return the names of the refused runtime settings; empty if none
     */
    public static List<String> applyRuntimeSettingsFromEnvVars(ConfigFactorySettings settings, Map<String, ConfigFeatureInterface> moduleSettings,
                                                               List<String> unknown, List<String> overridden)
        {
        return applyRuntimeSettingsFromEnvVars(settings, mergeWithSystemProperties(System.getenv(), System.getProperties()), moduleSettings, unknown, overridden);
        }

    /**
     * merges the runtime-prefixed system properties into a copy of the environment map.
     * Unrelated system properties are not copied.
     */
    static Map<String, String> mergeWithSystemProperties(Map<String, String> env, Properties sysProps)
        {
        Map<String, String> merged = new HashMap<>(env);
        for (String k : sysProps.stringPropertyNames()) // snapshot, safe against concurrent modification
            {
            String value = sysProps.getProperty(k);
            if (value == null)
                continue;
            if (k.toLowerCase(Locale.ROOT).startsWith(SYSPROP_PREFIX))
                {
                String converted = PREFIX+k.substring(SYSPROP_PREFIX.length()).replace('.', '_').toUpperCase(Locale.ROOT);
                merged.put(converted, value);
                }
            else if (k.startsWith(PREFIX))
                {
                merged.put(k, value);
                }
            }
        return merged;
        }

    /** core's runtime settings only, as before 0.9.0 (tests). */
    static List<String> applyRuntimeSettingsFromEnvVars(ConfigFactorySettings settings, Map<String, String> env)
        {
        return applyRuntimeSettingsFromEnvVars(settings, env, Collections.<String, ConfigFeatureInterface>emptyMap(), new ArrayList<>(), new ArrayList<>());
        }

    /**
     * applies the runtime settings found in a map of environment variables.
     *
     * @param settings       the settings to apply to
     * @param env            environment variables (and converted system properties)
     * @param moduleSettings the runtime settings the modules offer
     * @param unknown        receives unknown names and values that don't fit the feature's type
     * @param overridden     receives a description of each value ignored because of its setting override
     *                       ({@link ConfigFeature.SettingOverride})
     * @return the names of the refused runtime settings
     */
    static List<String> applyRuntimeSettingsFromEnvVars(ConfigFactorySettings settings, Map<String, String> env,
                                                        Map<String, ConfigFeatureInterface> moduleSettings, List<String> unknown, List<String> overridden)
        {
        List<String> refused = new ArrayList<>();
        if (!settings.getBoolean(ConfigFeature.ALLOW_MCONFIG_RUNTIME_SETTINGS))
            {
            return refused;
            }

        for (Map.Entry<String, String> entry : new TreeMap<>(env).entrySet()) // sorted: repeatable order
            {
            String key = entry.getKey();
            if (key.startsWith(PREFIX))
                {
                if (!applySetting(settings, key.substring(PREFIX.length()), entry.getValue(), moduleSettings, unknown, overridden))
                    {
                    refused.add(key);
                    }
                }
            }
        return refused;
        }

    /**
     * this is where MCONFIG_RUNTIME_* env vars are applied to the settings.
     *
     * @return false if the setting was refused, because only code may set the feature
     */
    private static boolean applySetting(ConfigFactorySettings settings, String key, String value,
                                        Map<String, ConfigFeatureInterface> moduleSettings, List<String> unknown, List<String> overridden)
        {
        String name = key.toUpperCase(Locale.ROOT);
        switch (name)
            {
            case "DEBUG_LEVEL":
                settings.setInteger(ConfigFeature.LOGLEVEL_NUMBER, parseLogLevel(value));
                return true;
            case "DEBUG_OUTPUT":
                settings.setString(ConfigFeature.LOGGING_REDIRECT_TARGET, value);
                return true;
            case "DISABLE_MODULES":
                settings.setStrings(ConfigFeature.DISABLED_MODULE_IDS, parseList(value));
                return true;
            case "TEST_MODE":
                if (!ConfigFeature.TEST_MODE.getSettingLevel().allowsDelegated()) return false;
                settings.setBoolean(ConfigFeature.TEST_MODE, "true".equalsIgnoreCase(value));
                return true;
            default:
                break;
            }
        // a module's runtime setting, declared in its descriptor; or a deprecated alias of one (ModuleCatalogue)
        ConfigFeatureInterface feature = moduleSettings.get(name);
        if (feature == null)
            {
            unknown.add(PREFIX+key);
            return true;
            }
        if (!name.equals(feature.name()))
            { settings.noteDeprecatedName(name, feature); } // warned once the logger exists, if it is an alias
        if (!feature.getSettingLevel().allowsDelegated())
            {
            return false;
            }
        if (SelfConfigurator.violatesOverride(settings, feature, value))
            {
            overridden.add(PREFIX+key+"="+value+" ignored: "+SelfConfigurator.describeOverride(settings, feature));
            return true;
            }
        try
            {
            SelfConfigurator.applyValue(settings, feature, value);
            }
        catch (IllegalArgumentException e) // incl. NumberFormatException
            {
            unknown.add(PREFIX+key+" (value does not fit "+feature.name()+")");
            }
        return true;
        }

    private static Integer parseLogLevel(String value)
        {
        try
            {
            return Integer.parseInt(value);
            }
        catch (NumberFormatException e)
            {
            switch (value.toLowerCase(Locale.ROOT))
                {
                case "off": return 0;
                case "error": return 1;
                case "warn": return 2;
                case "info": return 3;
                case "debug": return 4;
                case "trace": return 5;
                default: return 2; // Default to warn
                }
            }
        }

    private static List<String> parseList(String value)
        {
        return Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(s->!s.isEmpty())
                .collect(Collectors.toList());
        }
}
//___EOF___
