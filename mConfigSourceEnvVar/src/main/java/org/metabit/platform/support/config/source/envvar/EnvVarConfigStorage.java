package org.metabit.platform.support.config.source.envvar;

import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.spi.ConfigEntryFactory;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface;
import org.metabit.platform.support.config.schema.ConfigSchema;

import org.metabit.platform.support.config.spi.LogSafe;

import java.io.File;
import java.net.URI;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Environment Variable Config Storage.
 * Reads configuration from environment variables.
 * Default naming scheme: &lt;APPLICATION_NAME&gt;_&lt;CONFIG_NAME&gt;_&lt;KEY&gt;, in UPPER CASE.
 * Within the key, the separator '/' is written as '_', and a literal '_' as '__'.
 * Enumerated keys are in lower case, since the variable name does not keep the case.
 * <p>
 * The storage registers one location in the SESSION scope. Within SESSION, the order follows
 * STORAGE_TYPE_PRIORITIES: values put by code win over environment variables, which win over SESSION files.
 * <p>
 * In test mode, the variables set with {@code ConfigFactoryBuilder.setTestEnvironment()} are read on top of the
 * real environment; {@link EnvVarFeatures#REAL_ENVIRONMENT_IN_TEST_MODE} set to false leaves the real environment
 * out, so only those are read.
 */
public class EnvVarConfigStorage implements ConfigStorageInstance
{
    /** the storage ID. */
    public static final String STORAGE_ID = "envvar";

    private       ConfigFactoryContext  context;
    private       ConfigStorageLocation location;
    private final Map<String, String>   envOverride;

    public EnvVarConfigStorage()
        {
        this.envOverride = null;
        }

    /**
     * Internal constructor for testing.
     *
     * @param envOverride map to use instead of System.getenv()
     */
    EnvVarConfigStorage(Map<String, String> envOverride)
        {
        this.envOverride = envOverride;
        }

    // always active, in test mode too: it serves the test environment, and the real one unless switched off.
    // Provided by SingleInstanceStorageProvider (EnvVarModule).

    @Override
    public String getProviderID() { return STORAGE_ID; }

    @Override
    public String getInstanceID() { return STORAGE_ID; }

    @Override
    public boolean init(ConfigFactoryContext ctx)
        {
        this.context = ctx;
        this.location = ConfigStorageLocations.of(ConfigScope.SESSION, this, null, null);
        publishFacts(ctx);
        return true;
        }

    /** environment variables an operator asserts facts with (MLIB-157 D9), and the facts they assert */
    static final Map<String, ConfigFactKey> FACT_VARIABLES;
    static
        {
        Map<String, ConfigFactKey> m = new java.util.LinkedHashMap<>();
        m.put("MCONFIG_HOSTNAME", ConfigFactKey.HOST);
        m.put("MCONFIG_ROLE", ConfigFactKey.ROLE);
        m.put("MCONFIG_CLUSTER", ConfigFactKey.CLUSTER);
        m.put("MCONFIG_ENVIRONMENT", ConfigFactKey.ENVIRONMENT);
        FACT_VARIABLES = Collections.unmodifiableMap(m);
        }

    /**
     * facts asserted by the operator through environment variables: EXPLICIT and STABLE, like setFact() in code, but
     * only if the application allowed it ({@code ALLOW_MCONFIG_RUNTIME_SETTINGS}, the gate for everything an
     * environment may tell mConfig itself). A value set in code as well, and different, makes the fact conflicted.
     * In test mode the variables come from the test environment like all others.
     */
    private void publishFacts(ConfigFactoryContext ctx)
        {
        FactorySettings settings = ctx.getSettings();
        if (!Boolean.TRUE.equals(settings.getBoolean(ConfigFeature.ALLOW_MCONFIG_RUNTIME_SETTINGS)))
            { return; }
        Environment environment = currentEnvironment(Boolean.TRUE.equals(settings.getBoolean(ConfigFeature.TEST_MODE)));
        for (Map.Entry<String, ConfigFactKey> e : FACT_VARIABLES.entrySet())
            {
            String value = environment.get(e.getKey());
            if ((value == null) || value.trim().isEmpty())
                { continue; }
            try
                {
                ctx.getFactsPublisher(EnvVarModule.MODULE_ID).publish(e.getValue(), value, ConfigFact.Level.EXPLICIT, ConfigFact.Stability.STABLE);
                }
            catch (RuntimeException ex) // a context without facts (tools), or a fact final already
                {
                if (ctx.getLogger() != null)
                    { ctx.getLogger().debug("fact from "+e.getKey()+" not published: "+LogSafe.text(ex.getMessage())); }
                }
            }
        }

    /** {@inheritDoc} One location for all configurations; the factory orders it within SESSION by STORAGE_TYPE_PRIORITIES. */
    @Override
    public List<ConfigStorageLocation> getDefaultLocations()
        {
        return Collections.singletonList(location);
        }

    @Override
    public void close()
        {
        // Nothing to clean up
        }

    @Override
    public boolean isGenerallyWriteable()
        {
        return false;
        }

    @Override
    public URI getURIforConfigLocation(ConfigStorageLocation configLocation, String key, String optionalFragment)
        {
        return URI.create("envvar:///"+key);
        }

    @Override
    public void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation possibleSource, LayeredConfigurationInterface layeredCfg)
        {
        if (possibleSource.getScope() != ConfigScope.SESSION)
            {
            return;
            }

        boolean testMode = Boolean.TRUE.equals(context.getSettings().getBoolean(ConfigFeature.TEST_MODE));
        EnvVarConfigLayer layer = new EnvVarConfigLayer(context, possibleSource, sanitizedConfigName, currentEnvironment(testMode), envOverride);
        if (!layer.isEmpty())
            {
            if (testMode && (context.getLogger() != null))
                {
                // a test result that depends on the machine's environment should be traceable; names only, never values
                context.getLogger().info("test mode: configuration \""+LogSafe.text(sanitizedConfigName)
                        +"\" reads environment variables "+LogSafe.text(String.join(", ", layer.variableNames()))
                        +" (ENVVAR_REAL_ENVIRONMENT_IN_TEST_MODE=false leaves the real environment out)");
                }
            layeredCfg.add(layer, possibleSource);
            }
        }

    /**
     * the environment as this storage sees it. Outside test mode: the real one. In test mode: the test environment
     * (setTestEnvironment) on top of the real one, or alone if REAL_ENVIRONMENT_IN_TEST_MODE is false.
     * "Real" is the constructor's map in unit tests.
     */
    private Environment currentEnvironment(boolean testMode)
        {
        if (!testMode)
            { return new Environment(envOverride, true, Collections.emptyMap()); }
        FactorySettings settings = context.getSettings();
        boolean useReal = !Boolean.FALSE.equals(settings.getBoolean(EnvVarFeatures.REAL_ENVIRONMENT_IN_TEST_MODE));
        @SuppressWarnings("unchecked")
        Map<String, String> testEnvironment = settings.getObject(ConfigFeature.TEST_ENVIRONMENT, Map.class);
        return new Environment(envOverride, useReal, (testEnvironment != null) ? testEnvironment : Collections.emptyMap());
        }

    /** a read-only view of environment variables: the overlay wins per name; the base is the real environment. */
    static final class Environment
    {
        private final Map<String, String> base;    // null: System.getenv()
        private final boolean             useBase;
        private final Map<String, String> overlay;

        Environment(Map<String, String> base, boolean useBase, Map<String, String> overlay)
            {
            this.base = base;
            this.useBase = useBase;
            this.overlay = overlay;
            }

        String get(String name)
            {
            String value = overlay.get(name);
            if ((value != null) || !useBase)
                { return value; }
            return (base != null) ? base.get(name) : System.getenv(name);
            }

        Set<String> names()
            {
            if (!useBase)
                { return overlay.keySet(); }
            Set<String> baseNames = (base != null) ? base.keySet() : System.getenv().keySet();
            if (overlay.isEmpty())
                { return baseNames; }
            Set<String> all = new java.util.HashSet<>(baseNames);
            all.addAll(overlay.keySet());
            return all;
            }
    }

    @Override
    public ConfigLayerInterface createConfigurationLayer(String configName, ConfigStorageLocation location, ConfigSchema configScheme, LayeredConfigurationInterface layeredConfiguration)
        {
        return null; // Environment variables are typically read-only and discovered, not created
        }

    // updateBlobConfigurations: the default (nothing); not supported for environment variables

    @Override
    public Set<ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location)
        {
        return Collections.emptySet();
        }

    @Override
    public boolean hasChangedSincePreviousCheck(Object storageInstanceHandle)
        {
        return false; // Environment variables don't change during process lifetime usually
        }

    @Override
    public void triggerChangeCheck(Object storageInstanceHandle)
        {
        // Not supported
        }

    private static class EnvVarConfigLayer implements ConfigLayerInterface
    {
        /** Windows treats environment variable names as case-insensitive; everything else does not. */
        private static final boolean CASE_INSENSITIVE_NAMES = (File.separatorChar == '\\');

        private final ConfigStorageLocation source;
        private final String                prefix;
        private final Environment                  environment;
        private final Map<String, String>          envOverride; // unit tests only; cleared by erase()

        public EnvVarConfigLayer(ConfigFactoryContext context, ConfigStorageLocation location, String configName, Environment environment, Map<String, String> envOverride)
            {
            this.environment = environment;
            this.envOverride = envOverride;
            this.source = location.child(null, null);
            String appName = context.getSettings().getString(ConfigFeature.APPLICATION_NAME);
            // the prefix is not escaped; naming rules for application and configuration names: MLIB-143
            this.prefix = (appName+"_"+configName+"_").toUpperCase(Locale.ROOT);
            }

        /**
         * Map a hierarchical key to the part of the variable name after the prefix:
         * a literal '_' is doubled to '__', the separator '/' becomes '_', then UPPER CASE.
         */
        static String encodeKey(String hierarchicalKey)
            {
            return hierarchicalKey
                    .replace("_", "__")
                    .replace('/', '_')
                    .toUpperCase(Locale.ROOT);
            }

        /**
         * Reverse of {@link #encodeKey(String)}, read left to right: '__' is a literal '_',
         * a single '_' is the separator '/'. Lower case, since the variable name does not keep the case.
         * Three or more '_' in a row are ambiguous ("a_/b" and "a/_b" share a name); they decode as "a_/b".
         */
        static String decodeKey(String encodedKey)
            {
            StringBuilder sb = new StringBuilder(encodedKey.length());
            int length = encodedKey.length();
            for (int i = 0; i < length; i++)
                {
                char c = encodedKey.charAt(i);
                if (c != '_')
                    { sb.append(c); }
                else if ((i+1 < length) && (encodedKey.charAt(i+1) == '_'))
                    {
                    sb.append('_');
                    i++;
                    }
                else
                    { sb.append('/'); }
                }
            return sb.toString().toLowerCase(Locale.ROOT);
            }

        private boolean hasPrefix(String envVarName)
            {
            return envVarName.regionMatches(CASE_INSENSITIVE_NAMES, 0, prefix, 0, prefix.length());
            }

        /**
         * a variable belongs to this layer if {@link #getEntry(String)} finds it under that name: the lookup
         * uses the UPPER CASE name, so where names are case-sensitive, a variable with lower-case letters is
         * not one of ours (listing it would offer a key that then cannot be read).
         */
        private boolean isLayerVariable(String envVarName)
            {
            return hasPrefix(envVarName)
                    && (CASE_INSENSITIVE_NAMES || envVarName.equals(envVarName.toUpperCase(Locale.ROOT)));
            }

        /** names of the variables this layer reads, sorted. */
        List<String> variableNames()
            {
            return envNames().stream().filter(this::isLayerVariable).sorted().collect(Collectors.toList());
            }

        private Set<String> envNames()
            {
            return environment.names();
            }

        private String getEnv(String name)
            {
            return environment.get(name);
            }

        /**
         * @param hierarchicalKey key(s), with '/' as a separator for key parts.
         *                        '/' is mapped to '_', and existing '_' to '__'.
         * @return the config entry, or null if not found.
         */
        @Override
        public ConfigEntry getEntry(String hierarchicalKey)
            {
            String envVarName = prefix+encodeKey(hierarchicalKey);
            String value = getEnv(envVarName);
            if (value != null)
                {
                return ConfigEntryFactory.createEntryInLayer(hierarchicalKey, value, ConfigEntryType.STRING, null, this);
                }
            return null;
            }

        @Override
        public boolean isWriteable()
            {
            return false;
            }

        /**
         * check if this layer is empty.
         * The prefix is matched the way the lookup finds variables: in UPPER CASE,
         * ignoring case only where the operating system does (Windows).
         *
         * @return true if no environment variable keys match the prefix; false otherwise
         */
        @Override
        public boolean isEmpty()
            {
            return envNames().stream().noneMatch(this::isLayerVariable);
            }

        @Override
        public ConfigScope getScope()
            {
            return source.getScope();
            }

        @Override
        public void writeEntry(ConfigEntry entryToWrite)
                throws ConfigCheckedException
            {
            throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.NOT_WRITEABLE);
            }

        @Override
        public int flush()
                throws ConfigCheckedException
            {
            return 0;
            }

        @Override
        public void erase()
            {
            if (envOverride != null)
                {
                envOverride.clear();
                }
            }

        @Override
        public ConfigStorageLocation getLocation()
            {
            return source;
            }

        @Override
        public int compareTo(ConfigLayerInterface o)
            {
            return this.getScope().compareTo(o.getScope());
            }

        @Override
        public Iterator<String> tryToGetKeyIterator()
            {
            return envNames().stream()
                    .filter(this::isLayerVariable)
                    .map(k->decodeKey(k.substring(prefix.length())))
                    .collect(Collectors.toList()).iterator();
            }
    }
}
//___EOF___
