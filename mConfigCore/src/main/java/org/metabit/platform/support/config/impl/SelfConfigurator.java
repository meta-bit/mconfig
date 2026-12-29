package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.spi.BooleanLiterals;
import org.metabit.platform.support.config.ConfigFact;
import org.metabit.platform.support.config.ConfigFactKeyInterface;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigFeatureInterface;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Properties;

/**
 * self-configuration of a ConfigFactory from {@code mconfig.properties} files on the classpath.
 * <p>
 * The component file {@code .config/<company>/<application>/mconfig.properties} is read
 * (without a company: {@code .config/<application>/mconfig.properties}). It applies only to factories
 * created for that company and application, so each component that uses mConfig configures only itself.
 * Files only fill in features that are not set yet: code (and runtime settings delegated by code) always win.
 * A file may only set features its channel allows (see {@link ConfigFeature.SettingLevel}).
 * <p>
 * The former global file {@code .config/metabit/mConfig/mconfig.properties} is not read since 0.9.0; each copy
 * found on the classpath gets a WARNING, its content stays unread.
 * <p>
 * Runs during {@code ConfigFactoryBuilder.build()}, before the test-mode gates are evaluated.
 * Internal implementation class.
 */
public final class SelfConfigurator
{
    static final String CONFIG_RESOURCE_PATH_PREFIX = ".config/";
    static final String SELF_CONFIG_FILE_NAME       = "mconfig.properties";
    /** entries {@code facts/<key>=<value>} assert facts (since 0.9.2, MLIB-158) */
    static final String FACTS_PREFIX                = "facts/";
    /** no longer read since 0.9.0; only looked up to warn about it. Remove the lookup and the WARNING in 0.9.10 (MLIB-147). */
    static final String FORMER_GLOBAL_SELF_CONFIG_FILE = ".config/metabit/mConfig/mconfig.properties";

    private SelfConfigurator() { }

    /**
     * applies the self-configuration files to the settings.
     *
     * @param settings    the factory settings, already holding the values set by code and runtime settings
     * @param classLoader the class loader to search
     * @param logger      the logger
     */
    public static void apply(ConfigFactorySettings settings, ClassLoader classLoader, ConfigLoggingInterface logger)
        {
        if (!settings.getBoolean(ConfigFeature.ENABLE_SELF_CONFIGURATION))
            {
            logger.debug("Self-configuration is disabled via ConfigFeature.ENABLE_SELF_CONFIGURATION.");
            return;
            }
        String componentFile = componentFilePath(settings.getString(ConfigFeature.COMPANY_NAME), settings.getString(ConfigFeature.APPLICATION_NAME));
        applyFiles(settings, classLoader, logger, componentFile);
        if (!FORMER_GLOBAL_SELF_CONFIG_FILE.equals(componentFile)) // a factory for metabit/mConfig itself reads it as its component file
            {
            warnAboutFormerGlobalFile(classLoader, logger);
            }
        }

    private static void warnAboutFormerGlobalFile(ClassLoader classLoader, ConfigLoggingInterface logger)
        {
        try
            {
            Enumeration<URL> resources = classLoader.getResources(FORMER_GLOBAL_SELF_CONFIG_FILE);
            while (resources.hasMoreElements())
                {
                logger.warn("Self-configuration: "+LogSafe.text(resources.nextElement())+" is ignored since 0.9.0 (it applied to every component in the process). "
                        +"Move the settings to .config/<company>/<application>/"+SELF_CONFIG_FILE_NAME+".");
                }
            }
        catch (IOException e)
            {
            logger.debug("Could not look for the former global self-configuration file: "+LogSafe.text(e.getMessage()));
            }
        }

    static String componentFilePath(String companyName, String applicationName)
        {
        if (companyName == null || companyName.trim().isEmpty())
            {
            return CONFIG_RESOURCE_PATH_PREFIX+applicationName+"/"+SELF_CONFIG_FILE_NAME;
            }
        return CONFIG_RESOURCE_PATH_PREFIX+companyName+"/"+applicationName+"/"+SELF_CONFIG_FILE_NAME;
        }

    private static void applyFiles(ConfigFactorySettings settings, ClassLoader classLoader, ConfigLoggingInterface logger, String resourcePath)
        {
        Enumeration<URL> resources;
        try
            {
            resources = classLoader.getResources(resourcePath);
            }
        catch (IOException e)
            {
            logger.warn("Error during self-configuration discovery of "+LogSafe.text(resourcePath)+": "+LogSafe.text(e.getMessage()));
            return;
            }
        while (resources.hasMoreElements())
            {
            URL url = resources.nextElement();
            logger.debug("Found self-configuration file: "+LogSafe.text(url));
            try (InputStream is = url.openStream())
                {
                Properties props = new Properties();
                props.load(is);
                applyProperties(settings, props, logger, url);
                }
            catch (IOException e)
                {
                logger.error("Failed to read self-configuration from "+LogSafe.text(url), e);
                }
            }
        }

    private static void applyProperties(ConfigFactorySettings settings, Properties props, ConfigLoggingInterface logger, URL url)
        {
        for (String key : props.stringPropertyNames())
            {
            String value = props.getProperty(key);
            if (key.regionMatches(true, 0, FACTS_PREFIX, 0, FACTS_PREFIX.length()))
                {
                applyFact(settings.facts(), key.substring(FACTS_PREFIX.length()), value, logger, url);
                continue;
                }
            ConfigFeatureInterface feature = settings.lookupFeature(key);
            if (feature == ConfigFeature.HOSTNAME)
                {
                logger.warn("Self-configuration: ignoring "+LogSafe.text(key)+" from "+LogSafe.text(url)+"; the component file ships inside the JAR and "
                        +"would give every installation the same host. Set the host in code (setFact) or let mConfig detect it.");
                continue;
                }
            if (feature != null && !feature.getSettingLevel().allowsComponentFile())
                {
                logger.warn("Self-configuration: ignoring "+LogSafe.text(key)+" from "+LogSafe.text(url)+"; "+describeAllowed(feature.getSettingLevel())+" may set this feature.");
                continue;
                }
            // a feature with a setting override takes the minimum or maximum over all levels, so the file may still
            // move it the allowed way after code or runtime settings set it; the check below keeps it from the other way
            boolean constrained = (feature != null) && (feature.getSettingOverride() != null)
                    && (feature.getSettingOverride() != ConfigFeature.SettingOverride.REPLACE);
            // by the feature's own name: the file may use another spelling or a deprecated alias
            if (!constrained && settings.isExplicitlySet((feature != null) ? feature.name() : key))
                {
                logger.debug("Self-configuration: "+LogSafe.text(key)+" from "+LogSafe.text(url)+" not applied; already set (code and runtime settings win).");
                continue;
                }
            if (constrained && violatesOverride(settings, feature, value))
                {
                logger.warn("Self-configuration: ignoring "+LogSafe.text(key)+" = "+LogSafe.text(value)+" from "+LogSafe.text(url)
                        +"; "+describeOverride(settings, feature)+".");
                continue;
                }
            try
                {
                if (feature != null)
                    {
                    if (settings.isDeprecatedFeatureName(key))
                        {
                        logger.warn("Self-configuration: "+LogSafe.text(key)+" in "+LogSafe.text(url)+" is a deprecated name; use "
                                +feature.name()+" instead.");
                        }
                    applyValue(settings, feature, value);
                    logger.debug("Applied self-configuration: "+LogSafe.text(key)+" = "+LogSafe.text(value));
                    if (feature == ConfigFeature.TEST_MODE && Boolean.TRUE.equals(BooleanLiterals.parse(value)))
                        {
                        // make an accidentally shipped file visible at once
                        logger.warn("Self-configuration: test mode requested by "+LogSafe.text(url)+" (still subject to PERMIT_TEST_MODE and forbidTestMode()).");
                        }
                    }
                else
                    {
                    settings.setFeature(key, value);
                    // no core feature and no module descriptor declares it: most likely a typing error, or a module
                    // that is missing or has no descriptor. Kept as a raw setting, which nothing reads.
                    logger.warn("Self-configuration: unknown feature "+LogSafe.text(key)+" in "+LogSafe.text(url)
                            +"; no core feature or installed module defines it, so it has no effect.");
                    }
                }
            catch (Exception e)
                {
                logger.error("Failed to apply self-configuration for "+LogSafe.text(key)+" from "+LogSafe.text(url), e);
                }
            }
        }

    /**
     * a fact asserted in the component file, {@code facts/<key>=<value>} (MLIB-158): EXPLICIT and STABLE, unless code
     * asserted it already (code wins, as for features). Several component files asserting different values make the
     * fact conflicted, never first-on-the-class-path-wins. Facts that tell machines apart (host, instance, node) are
     * refused: the file ships inside the JAR.
     */
    private static void applyFact(ConfigFactsImpl facts, String name, String value, ConfigLoggingInterface logger, URL url)
        {
        ConfigFactKeyInterface key = facts.knownKey(name);
        if (key == null)
            {
            logger.warn("Self-configuration: unknown fact "+LogSafe.text(name)+" in "+LogSafe.text(url)+"; neither core nor an installed module defines it, so it has no effect.");
            return;
            }
        if (!key.isSettableInComponentFile())
            {
            logger.warn("Self-configuration: ignoring fact "+key.getKey()+" from "+LogSafe.text(url)+"; the component file ships inside the JAR and would give "
                    +"every installation the same "+key.getKey()+". Assert it in code (setFact) instead.");
            return;
            }
        if ((value == null) || value.trim().isEmpty())
            {
            logger.warn("Self-configuration: ignoring fact "+key.getKey()+" from "+LogSafe.text(url)+"; the value is empty.");
            return;
            }
        if (facts.isAssertedByOtherThan(key, ConfigFactsImpl.PUBLISHER_COMPONENT_FILE))
            {
            logger.debug("Self-configuration: fact "+key.getKey()+" from "+LogSafe.text(url)+" not applied; code asserted it (code wins).");
            return;
            }
        try
            {
            facts.publish(key, value, ConfigFact.Level.EXPLICIT, ConfigFact.Stability.STABLE, ConfigFactsImpl.PUBLISHER_COMPONENT_FILE);
            logger.debug("Applied self-configuration: fact "+key.getKey()+" = "+LogSafe.text(value));
            }
        catch (RuntimeException e)
            {
            logger.warn("Self-configuration: fact "+key.getKey()+" from "+LogSafe.text(url)+" not applied: "+LogSafe.text(e.getMessage()));
            }
        }

    private static String describeAllowed(ConfigFeature.SettingLevel level)
        {
        return (level == ConfigFeature.SettingLevel.CODE_ONLY) ? "only code"
                : "only code, runtime settings or the component's own .config/<company>/<application>/"+SELF_CONFIG_FILE_NAME;
        }

    /** strict, as for configuration values: a typing error must not silently switch a feature off. */
    static boolean parseFeatureBoolean(String value)
        {
        Boolean result = BooleanLiterals.parse(value);
        if (result == null)
            { throw new IllegalArgumentException("not a Boolean value; accepted are true/false, yes/no, on/off, 1/0"); }
        return result;
        }

    /**
     * whether a value from outside code moves a feature the way its {@link ConfigFeature.SettingOverride} forbids.
     * Compared with the current value: the one code set, or the default. Numbers compare by value, Booleans as
     * {@code false < true}. A value that cannot be parsed is not judged here; applying it reports it.
     *
     * @param settings the settings, holding at most the values set by code
     * @param feature  the feature
     * @param value    the value from outside code
     * @return true if the value must be ignored
     */
    static boolean violatesOverride(ConfigFactorySettings settings, ConfigFeatureInterface feature, String value)
        {
        ConfigFeature.SettingOverride rule = feature.getSettingOverride();
        if (rule == null || rule == ConfigFeature.SettingOverride.REPLACE || value == null)
            { return false; }
        int comparison; // requested compared with current
        switch (feature.getValueType())
            {
            case NUMBER:
                {
                long requested;
                try
                    { requested = Long.parseLong(value.trim()); }
                catch (NumberFormatException e)
                    { return false; }
                Integer current = settings.getInteger(feature);
                if (current == null)
                    { return false; }
                comparison = Long.compare(requested, current);
                break;
                }
            case BOOLEAN:
                {
                Boolean requested = BooleanLiterals.parse(value);
                Boolean current = settings.getBoolean(feature);
                if (requested == null || current == null)
                    { return false; }
                comparison = Boolean.compare(requested, current);
                break;
                }
            default:
                return false;
            }
        return (rule == ConfigFeature.SettingOverride.USE_MINIMUM) ? (comparison > 0) : (comparison < 0);
        }

    /** @return how a value ignored by {@link #violatesOverride} would have moved the feature, for the WARNING */
    static String describeOverride(ConfigFactorySettings settings, ConfigFeatureInterface feature)
        {
        Object current = (feature.getValueType() == ConfigFeature.ValueType.BOOLEAN) ? settings.getBoolean(feature) : settings.getInteger(feature);
        boolean minimum = feature.getSettingOverride() == ConfigFeature.SettingOverride.USE_MINIMUM;
        return "it may only "+(minimum ? "lower" : "raise")+" "+feature.name()+" ("+current+"); only code may "+(minimum ? "raise" : "lower")+" it";
        }

    static void applyValue(ConfigFactorySettings settings, ConfigFeatureInterface feature, String value)
        {
        switch (feature.getValueType())
            {
            case BOOLEAN:
                settings.setBoolean(feature, parseFeatureBoolean(value));
                break;
            case STRING:
                settings.setString(feature, value);
                break;
            case NUMBER:
                settings.setInteger(feature, Integer.parseInt(value.trim()));
                break;
            case STRINGLIST:
                List<String> list = new ArrayList<>();
                for (String part : value.split(","))
                    {
                    String trimmed = part.trim();
                    if (!trimmed.isEmpty())
                        {
                        list.add(trimmed);
                        }
                    }
                settings.setStrings(feature, list);
                break;
            case SPECIAL_CLASS:
                // Special classes (Map, EnumMap, etc.) are currently not supported via simple properties
                break;
            }
        }
}
//___EOF___
