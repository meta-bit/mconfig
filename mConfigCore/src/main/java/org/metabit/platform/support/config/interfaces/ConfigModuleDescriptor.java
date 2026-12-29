package org.metabit.platform.support.config.interfaces;

import org.metabit.platform.support.config.ConfigFactKey;
import org.metabit.platform.support.config.ConfigFactKeyInterface;
import org.metabit.platform.support.config.ConfigFeatureInterface;
import org.metabit.platform.support.config.schema.ConfigSchemaFactory;
import org.metabit.platform.support.config.schema.provider.ConfigSchemaProvider;

import java.util.*;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * What an mConfig module says about itself: immutable data, returned by {@link ConfigModuleInterface#describe()}.
 * <p>
 * Contents:
 * <ul>
 *     <li>the <b>module ID</b>, e.g. {@code vault}; {@code DISABLED_MODULE_IDS} matches it;</li>
 *     <li><b>capabilities</b>: jobs only one module may do at a time, each with an ID and a feature-name prefix.
 *     Modules implementing the same job declare the same capability and exclude each other;</li>
 *     <li>the <b>features</b> (mConfig settings) the module defines. Each name starts with the prefix of one of the
 *     module's capabilities;</li>
 *     <li>the <b>contributions</b>: the storages, formats, loggers, factory hooks, schema providers, schema
 *     factories and secret accesses the module adds, each with its ID and a {@link Supplier} creating it. mConfig
 *     finds them only here; there are no per-kind service files (since 0.9.0);</li>
 *     <li><b>runtime settings</b>: short names under which a feature may be set as a runtime setting,
 *     {@code MCONFIG_RUNTIME_<name>} (environment variable) or {@code -Dmconfig.runtime.<name>} (system property),
 *     when the application allows runtime settings;</li>
 *     <li><b>deprecated aliases</b>: old feature names that still work, with a warning;</li>
 *     <li><b>bootstrap configurations</b>: configurations of the application the module reads its own settings
 *     from, each with the feature holding its name and the module's schema for it ({@link BootstrapConfig});</li>
 *     <li><b>facts</b> the module publishes ({@link ConfigFactsPublisher}), core keys and its own (since 0.9.2).</li>
 * </ul>
 * Create instances with {@link #builder(String)}. Fields may be added in later versions; the builder keeps
 * that compatible.
 * <p>
 * <b>Suppliers:</b> mConfig calls them while a factory is built, once per factory, and guards each call on its own:
 * a contribution that can't be created (missing dependency, wrong Java version) is refused, the others are used.
 * Write them as lambdas, {@code () -> new MyStorage()}, not as constructor references ({@code MyStorage::new}):
 * a constructor reference may load the class already when {@code describe()} runs, so a class that can't be loaded
 * would refuse the whole module instead of one contribution.
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.0
 */
public final class ConfigModuleDescriptor
{
    /** module, capability and contribution IDs; the same rule as storage and format IDs. */
    static final Pattern ID_PATTERN           = Pattern.compile("[A-Za-z0-9_-]+");
    /** feature-name prefixes: upper case, ending in an underscore. */
    static final Pattern PREFIX_PATTERN       = Pattern.compile("[A-Z0-9_]*[A-Z0-9]_");
    /** feature names, aliases included. */
    static final Pattern FEATURE_NAME_PATTERN = Pattern.compile("[A-Z][A-Z0-9_]*");
    /** a module's own fact keys: RFC 1123 labels, at least two (prefix and name). */
    static final Pattern MODULE_FACT_KEY_PATTERN = Pattern.compile("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+");

    private final String                              moduleID;
    private final List<Capability>                    capabilities;
    private final List<ConfigFeatureInterface>        features;
    private final List<Contribution<?>>               contributions;
    private final Map<String, ConfigFeatureInterface> runtimeSettings;
    private final Map<String, ConfigFeatureInterface> deprecatedAliases;
    private final List<BootstrapConfig>               bootstrapConfigs;
    private final List<ConfigFactKeyInterface>        factKeys;

    private ConfigModuleDescriptor(Builder b)
        {
        moduleID = b.moduleID;
        capabilities = Collections.unmodifiableList(new ArrayList<>(b.capabilities));
        features = Collections.unmodifiableList(new ArrayList<>(b.features));
        contributions = Collections.unmodifiableList(new ArrayList<>(b.contributions));
        runtimeSettings = Collections.unmodifiableMap(new LinkedHashMap<>(b.runtimeSettings));
        deprecatedAliases = Collections.unmodifiableMap(new LinkedHashMap<>(b.deprecatedAliases));
        bootstrapConfigs = Collections.unmodifiableList(new ArrayList<>(b.bootstrapConfigs));
        factKeys = Collections.unmodifiableList(new ArrayList<>(b.factKeys));
        }

    /**
     * start a descriptor.
     *
     * @param moduleID the module ID, matching {@code [A-Za-z0-9_-]+}
     * @return a builder
     * @throws IllegalArgumentException if the ID is null or invalid
     */
    public static Builder builder(String moduleID)
        {
        return new Builder(moduleID);
        }

    /** @return the module ID */
    public String getModuleID() { return moduleID; }

    /** @return the capabilities, in declaration order; unmodifiable */
    public List<Capability> getCapabilities() { return capabilities; }

    /** @return the features this module defines; unmodifiable */
    public List<ConfigFeatureInterface> getFeatures() { return features; }

    /** @return all contributions, in declaration order; unmodifiable */
    public List<Contribution<?>> getContributions() { return contributions; }

    /**
     * @param kind the kind of contribution
     * @return the contributions of that kind, in declaration order
     */
    public List<Contribution<?>> getContributions(ContributionKind kind)
        {
        List<Contribution<?>> list = new ArrayList<>();
        for (Contribution<?> c : contributions)
            {
            if (c.getKind() == kind)
                { list.add(c); }
            }
        return list;
        }

    /** @return IDs of the storages this module contributes */
    public List<String> getStorageIDs() { return idsOf(ContributionKind.STORAGE); }

    /** @return IDs of the formats this module contributes */
    public List<String> getFormatIDs() { return idsOf(ContributionKind.FORMAT); }

    /** @return deprecated feature names, mapped to the feature that replaces them; unmodifiable */
    public Map<String, ConfigFeatureInterface> getDeprecatedAliases() { return deprecatedAliases; }

    /**
     * @return runtime-setting names (without {@code MCONFIG_RUNTIME_}), mapped to the feature they set; unmodifiable
     * @since 0.9.0
     */
    public Map<String, ConfigFeatureInterface> getRuntimeSettings() { return runtimeSettings; }

    /**
     * @return the bootstrap configurations the module declares, in declaration order; empty if none
     * @since 0.9.0
     */
    public List<BootstrapConfig> getBootstrapConfigs() { return bootstrapConfigs; }

    /**
     * @return the fact keys the module publishes, core keys and its own, in declaration order; unmodifiable
     * @since 0.9.2
     */
    public List<ConfigFactKeyInterface> getFactKeys() { return factKeys; }

    private List<String> idsOf(ContributionKind kind)
        {
        List<String> ids = new ArrayList<>();
        for (Contribution<?> c : contributions)
            {
            if (c.getKind() == kind)
                { ids.add(c.getId()); }
            }
        return Collections.unmodifiableList(ids);
        }

    @Override
    public String toString()
        {
        StringBuilder sb = new StringBuilder("module ").append(moduleID);
        if (!capabilities.isEmpty())
            { sb.append(", capabilities ").append(capabilities); }
        if (!features.isEmpty())
            { sb.append(", features ").append(features); }
        if (!contributions.isEmpty())
            { sb.append(", contributions ").append(contributions); }
        if (!deprecatedAliases.isEmpty())
            { sb.append(", deprecated aliases ").append(deprecatedAliases.keySet()); }
        if (!bootstrapConfigs.isEmpty())
            { sb.append(", bootstrap configurations ").append(bootstrapConfigs); }
        if (!factKeys.isEmpty())
            {
            List<String> names = new ArrayList<>();
            for (ConfigFactKeyInterface k : factKeys)
                { names.add(k.getKey()); }
            sb.append(", facts ").append(names);
            }
        return sb.toString();
        }

    /** the kinds of contribution a module can make; each has its own interface. */
    public enum ContributionKind
    {
        /** a {@link ConfigStorageProvider}, with a {@link StorageCategory}. */
        STORAGE(ConfigStorageProvider.class),
        /** a {@link ConfigFormatInterface}. */
        FORMAT(ConfigFormatInterface.class),
        /** a {@link ConfigLoggingInterface}, a logger mConfig can use for its own messages. */
        LOGGER(ConfigLoggingInterface.class),
        /** a {@link ConfigFactoryHook}: a factory hook taking part in the factory's life cycle. */
        FACTORY_HOOK(ConfigFactoryHook.class),
        /** a {@link ConfigSchemaProvider}, discovering schemas. */
        SCHEMA_PROVIDER(ConfigSchemaProvider.class),
        /** a {@link ConfigSchemaFactory}, creating and parsing schemas. */
        SCHEMA_FACTORY(ConfigSchemaFactory.class),
        /** a {@link ConfigSecretAccess}, with a {@link StorageCategory}; used through the secrets adapter. */
        SECRET_ACCESS(ConfigSecretAccess.class),
        /** a {@link ConfigSecretsAdapter}, turning secret accesses into storage providers ({@code mConfigSecrets}). */
        SECRETS_ADAPTER(ConfigSecretsAdapter.class);

        private final Class<?> type;

        ContributionKind(Class<?> type) { this.type = type; }

        /** @return the interface a contribution of this kind implements */
        public Class<?> getType() { return type; }
    }

    /**
     * one thing a module adds: its kind, its ID, and the supplier creating it. Storages also carry their category.
     *
     * @param <T> the contribution's interface
     */
    public static final class Contribution<T>
    {
        private final ContributionKind    kind;
        private final String              id;
        private final StorageCategory     category;
        private final Supplier<? extends T> supplier;

        Contribution(ContributionKind kind, String id, StorageCategory category, Supplier<? extends T> supplier)
            {
            this.kind = kind;
            this.id = id;
            this.category = category;
            this.supplier = supplier;
            }

        /** @return the kind of contribution */
        public ContributionKind getKind() { return kind; }

        /** @return the contribution ID: the storage or format ID, the logger's or hook's name */
        public String getId() { return id; }

        /** @return the storage category; null for kinds other than {@link ContributionKind#STORAGE} */
        public StorageCategory getCategory() { return category; }

        /** @return the supplier creating the contribution */
        public Supplier<? extends T> getSupplier() { return supplier; }

        @Override
        public String toString()
            {
            return kind.name().toLowerCase(Locale.ROOT)+" "+id+((category != null) ? " ("+category+")" : "");
            }
    }

    /**
     * a job only one module may do at a time, e.g. {@code kubernetes}. Its prefix starts every feature name the
     * module defines for it, e.g. {@code KUBERNETES_}.
     */
    public static final class Capability
    {
        private final String id;
        private final String prefix;

        /**
         * @param id     capability ID, matching {@code [A-Za-z0-9_-]+}
         * @param prefix feature-name prefix: upper case letters, digits and underscores, ending in {@code _}
         * @throws IllegalArgumentException if either is null or invalid
         */
        public Capability(String id, String prefix)
            {
            if ((id == null) || !ID_PATTERN.matcher(id).matches())
                { throw new IllegalArgumentException("invalid capability ID: "+safe(id)); }
            if ((prefix == null) || !PREFIX_PATTERN.matcher(prefix).matches())
                { throw new IllegalArgumentException("invalid feature prefix for capability "+id+": "+safe(prefix)+"; expected upper case, ending in '_'"); }
            this.id = id;
            this.prefix = prefix;
            }

        /** @return the capability ID */
        public String getId() { return id; }

        /** @return the feature-name prefix */
        public String getPrefix() { return prefix; }

        @Override
        public boolean equals(Object o)
            {
            if (this == o) return true;
            if (!(o instanceof Capability)) return false;
            Capability that = (Capability) o;
            return id.equals(that.id) && prefix.equals(that.prefix);
            }

        @Override
        public int hashCode() { return Objects.hash(id, prefix); }

        @Override
        public String toString() { return id+" ("+prefix+")"; }
    }

    /**
     * A bootstrap configuration of a module: a configuration <b>of the application</b> (company/app) the module
     * reads its own settings from, e.g. {@code vault}. Declared with {@link Builder#bootstrapConfig}.
     * <p>
     * mConfig reads the name from the feature (so it follows a renamed configuration), loads the schema resource
     * through the module's own class and registers it for that name. The schema then applies to every use of the
     * configuration, not only to the module's read at start-up: typed reads and their defaults,
     * {@code validateAll()}, writes, and the tools. An application that supplies its own schema for the same name
     * replaces the module's schema as a whole; mConfig logs that as a warning.
     *
     * @since 0.9.0
     */
    public static final class BootstrapConfig
    {
        private final ConfigFeatureInterface nameFeature;
        private final String                 schemaResource;

        BootstrapConfig(ConfigFeatureInterface nameFeature, String schemaResource)
            {
            this.nameFeature = nameFeature;
            this.schemaResource = schemaResource;
            }

        /** @return the feature holding the configuration's name, e.g. {@code VAULT_BOOTSTRAP_CONFIG_NAME} */
        public ConfigFeatureInterface getNameFeature() { return nameFeature; }

        /** @return the absolute resource path of the schema, e.g. {@code /META-INF/mconfig/source-vault.mconfig-schema.json} */
        public String getSchemaResource() { return schemaResource; }

        @Override
        public String toString() { return nameFeature.name()+" -> "+schemaResource; }
    }

    /**
     * builder for {@link ConfigModuleDescriptor}. Not thread-safe; {@link #build()} copies the data, so the
     * descriptor does not change when the builder is used further.
     */
    public static final class Builder
    {
        private final String                              moduleID;
        private final List<Capability>                    capabilities      = new ArrayList<>();
        private final List<ConfigFeatureInterface>        features          = new ArrayList<>();
        private final List<Contribution<?>>               contributions     = new ArrayList<>();
        private final Map<String, ConfigFeatureInterface> runtimeSettings   = new LinkedHashMap<>();
        private final Map<String, ConfigFeatureInterface> deprecatedAliases = new LinkedHashMap<>();
        private final List<BootstrapConfig>               bootstrapConfigs  = new ArrayList<>();
        private final List<ConfigFactKeyInterface>        factKeys          = new ArrayList<>();

        private Builder(String moduleID)
            {
            if ((moduleID == null) || !ID_PATTERN.matcher(moduleID).matches())
                { throw new IllegalArgumentException("invalid module ID: "+safe(moduleID)); }
            this.moduleID = moduleID;
            }

        /**
         * declare a capability.
         *
         * @param id     capability ID
         * @param prefix feature-name prefix, e.g. {@code KUBERNETES_}
         * @return this builder
         */
        public Builder capability(String id, String prefix)
            {
            Capability c = new Capability(id, prefix);
            if (!capabilities.contains(c))
                { capabilities.add(c); }
            return this;
            }

        /**
         * declare a feature this module defines.
         *
         * @param feature the feature; its name must match {@code [A-Z][A-Z0-9_]*}
         * @return this builder
         */
        public Builder feature(ConfigFeatureInterface feature)
            {
            if ((feature == null) || (feature.name() == null) || !FEATURE_NAME_PATTERN.matcher(feature.name()).matches())
                { throw new IllegalArgumentException("invalid feature in module "+moduleID+": "+safe((feature == null) ? null : feature.name())); }
            if (feature.getValueType() == null)
                { throw new IllegalArgumentException("feature "+feature.name()+" in module "+moduleID+" has no value type"); }
            if (!features.contains(feature))
                { features.add(feature); }
            return this;
            }

        /**
         * declare several features.
         *
         * @param featureList the features
         * @return this builder
         */
        public Builder features(Collection<? extends ConfigFeatureInterface> featureList)
            {
            if (featureList == null)
                { throw new IllegalArgumentException("feature list is null in module "+moduleID); }
            for (ConfigFeatureInterface f : featureList)
                { feature(f); }
            return this;
            }

        /**
         * declare a fact the module publishes ({@link ConfigFactsPublisher}). A core key
         * ({@link ConfigFactKey}) declares the right to publish it; any other key also defines it, and
         * {@code mconfig facts} lists it. A module's own key needs a prefix: at least two dot-separated labels of
         * {@code a-z 0-9 -}, e.g. {@code aws.asg-name}, so it cannot collide with a later core key.
         *
         * @param key the key
         * @return this builder
         * @throws IllegalArgumentException if the key is null, its name is invalid, or it reuses a core key's name
         * @since 0.9.2
         */
        public Builder fact(ConfigFactKeyInterface key)
            {
            if ((key == null) || (key.getKey() == null))
                { throw new IllegalArgumentException("invalid fact key in module "+moduleID+": [null]"); }
            if (!(key instanceof ConfigFactKey))
                {
                if (ConfigFactKey.byKey(key.getKey()) != null)
                    { throw new IllegalArgumentException("fact key "+safe(key.getKey())+" in module "+moduleID+" reuses the name of a core key; use ConfigFactKey"); }
                if (!MODULE_FACT_KEY_PATTERN.matcher(key.getKey()).matches() || (key.getKey().length() > 253))
                    { throw new IllegalArgumentException("invalid fact key in module "+moduleID+": "+safe(key.getKey())+" (needs a prefix, e.g. aws.asg-name)"); }
                }
            for (ConfigFactKeyInterface k : factKeys)
                {
                if (k.getKey().equals(key.getKey()))
                    { return this; }
                }
            factKeys.add(key);
            return this;
            }

        /**
         * contribute a storage: its provider, which creates the instances ({@link ConfigStorageInstance}).
         *
         * @param storageID the storage ID; the created provider's {@code getStorageID()} must return it
         * @param category  what kind of source the storage is; sets its rank within a scope
         * @param supplier  creates the provider, e.g. {@code () -> new MyStorageProvider()}; once per factory
         * @return this builder
         */
        public Builder storage(String storageID, StorageCategory category, Supplier<? extends ConfigStorageProvider> supplier)
            {
            if (category == null)
                { throw new IllegalArgumentException("storage "+safe(storageID)+" in module "+moduleID+" has no category"); }
            return add(ContributionKind.STORAGE, storageID, category, supplier);
            }

        /**
         * contribute a format.
         *
         * @param formatID the format ID; the created format's {@code getFormatID()} must return it
         * @param supplier creates the format
         * @return this builder
         */
        public Builder format(String formatID, Supplier<? extends ConfigFormatInterface> supplier)
            { return add(ContributionKind.FORMAT, formatID, null, supplier); }

        /**
         * contribute a logger for mConfig's own messages.
         *
         * @param loggerID the logger's ID, as returned by its {@code getServiceModuleName()}
         * @param supplier creates the logger
         * @return this builder
         */
        public Builder logger(String loggerID, Supplier<? extends ConfigLoggingInterface> supplier)
            { return add(ContributionKind.LOGGER, loggerID, null, supplier); }

        /**
         * contribute a factory hook.
         *
         * @param hookID   the hook's ID, as returned by its {@code getHookID()}
         * @param supplier creates the hook
         * @return this builder
         */
        public Builder factoryHook(String hookID, Supplier<? extends ConfigFactoryHook> supplier)
            { return add(ContributionKind.FACTORY_HOOK, hookID, null, supplier); }

        /**
         * contribute a schema provider.
         *
         * @param providerID an ID for the provider, unique within the module
         * @param supplier   creates the provider
         * @return this builder
         */
        public Builder schemaProvider(String providerID, Supplier<? extends ConfigSchemaProvider> supplier)
            { return add(ContributionKind.SCHEMA_PROVIDER, providerID, null, supplier); }

        /**
         * contribute a schema factory.
         *
         * @param factoryID an ID for the factory, unique within the module
         * @param supplier  creates the factory
         * @return this builder
         */
        public Builder schemaFactory(String factoryID, Supplier<? extends ConfigSchemaFactory> supplier)
            { return add(ContributionKind.SCHEMA_FACTORY, factoryID, null, supplier); }

        /**
         * contribute a secret access: single secrets looked up on request, from a secret store (OS credential store,
         * KMS, ...) or a store mConfig reads itself (key store file). Its instances are used like storages, through the
         * secrets adapter of {@code mConfigSecrets}; the module depends on that module. Whole configurations are a
         * storage instead ({@link #storage}).
         *
         * @param accessID the secret access's ID, as returned by its {@code getAccessID()}; also the storage ID of its
         *                 instances
         * @param category what kind of source it is, for the rank within a scope (usually
         *                 {@link StorageCategory#SECRET_STORE_LOCAL} or {@link StorageCategory#SECRET_STORE_SHARED})
         * @param supplier creates the secret access
         * @return this builder
         * @since 0.9.1, replacing {@code secretsProvider(...)}
         */
        public Builder secretAccess(String accessID, StorageCategory category, Supplier<? extends ConfigSecretAccess> supplier)
            {
            if (category == null)
                { throw new IllegalArgumentException("secret access "+safe(accessID)+" in module "+moduleID+" has no category"); }
            return add(ContributionKind.SECRET_ACCESS, accessID, category, supplier);
            }

        /**
         * contribute the secrets adapter; {@code mConfigSecrets} does.
         *
         * @param adapterID an ID, unique within the module
         * @param supplier  creates the adapter
         * @return this builder
         */
        public Builder secretsAdapter(String adapterID, Supplier<? extends ConfigSecretsAdapter> supplier)
            { return add(ContributionKind.SECRETS_ADAPTER, adapterID, null, supplier); }

        private <T> Builder add(ContributionKind kind, String id, StorageCategory category, Supplier<? extends T> supplier)
            {
            String what = kind.name().toLowerCase(Locale.ROOT);
            if ((id == null) || !ID_PATTERN.matcher(id).matches())
                { throw new IllegalArgumentException("invalid "+what+" ID in module "+moduleID+": "+safe(id)); }
            if (supplier == null)
                { throw new IllegalArgumentException(what+" "+id+" in module "+moduleID+" has no supplier"); }
            for (Contribution<?> c : contributions)
                {
                if ((c.getKind() == kind) && c.getId().equals(id))
                    { throw new IllegalArgumentException(what+" "+id+" is contributed twice in module "+moduleID); }
                }
            contributions.add(new Contribution<T>(kind, id, category, supplier));
            return this;
            }

        /**
         * declare an old feature name that still works, with a deprecation warning.
         *
         * @param oldName the old name, matching {@code [A-Z][A-Z0-9_]*}
         * @param feature the feature that replaces it; must also be declared with {@link #feature(ConfigFeatureInterface)}
         * @return this builder
         */
        public Builder deprecatedAlias(String oldName, ConfigFeatureInterface feature)
            {
            if ((oldName == null) || !FEATURE_NAME_PATTERN.matcher(oldName).matches())
                { throw new IllegalArgumentException("invalid alias in module "+moduleID+": "+safe(oldName)); }
            if (feature == null)
                { throw new IllegalArgumentException("alias "+oldName+" in module "+moduleID+" has no target"); }
            deprecatedAliases.put(oldName, feature);
            return this;
            }

        /**
         * offer a feature as a runtime setting: {@code MCONFIG_RUNTIME_<name>} as an environment variable, or
         * {@code -Dmconfig.runtime.<name in lower case, '_' as '.'>} as a system property. Applied only if the
         * application allows runtime settings ({@code ALLOW_MCONFIG_RUNTIME_SETTINGS}, set in code), and only for
         * features whose setting level allows delegation.
         *
         * @param name    the name without {@code MCONFIG_RUNTIME_}, matching {@code [A-Z][A-Z0-9_]*}; it must start
         *                with the prefix of one of the module's capabilities, like a feature name
         * @param feature the feature it sets; must also be declared with {@link #feature(ConfigFeatureInterface)}
         * @return this builder
         * @since 0.9.0
         */
        public Builder runtimeSetting(String name, ConfigFeatureInterface feature)
            {
            if ((name == null) || !FEATURE_NAME_PATTERN.matcher(name).matches())
                { throw new IllegalArgumentException("invalid runtime-setting name in module "+moduleID+": "+safe(name)); }
            if (feature == null)
                { throw new IllegalArgumentException("runtime setting "+name+" in module "+moduleID+" has no feature"); }
            runtimeSettings.put(name, feature);
            return this;
            }

        /**
         * declare a bootstrap configuration: a configuration of the application the module reads its own settings
         * from, and the module's schema for it (see {@link BootstrapConfig}).
         * <p>
         * Place the schema at {@code /META-INF/mconfig/<module ID>.mconfig-schema.json} in the module's JAR.
         * {@code META-INF} is not a package, so
         * JPMS does not encapsulate it, and the class-path scan of {@code .config/} does not see it. Keys in the
         * schema are relative to the configuration, as in every schema file. If the resource is missing or refused,
         * mConfig logs a warning and records a {@code SCHEMA_ERROR} event naming the module and the resource; the
         * configuration is then read without the module's schema.
         *
         * @param nameFeature    the feature holding the configuration's name (type STRING, with the default name);
         *                       must also be declared with {@link #feature(ConfigFeatureInterface)}
         * @param schemaResource absolute resource path of the schema, starting with {@code /}
         * @return this builder
         * @since 0.9.0
         */
        public Builder bootstrapConfig(ConfigFeatureInterface nameFeature, String schemaResource)
            {
            if (nameFeature == null)
                { throw new IllegalArgumentException("bootstrap configuration in module "+moduleID+" has no name feature"); }
            if ((schemaResource == null) || !schemaResource.startsWith("/") || schemaResource.contains(".."))
                { throw new IllegalArgumentException("bootstrap configuration "+nameFeature.name()+" in module "+moduleID+": invalid schema resource "+safe(schemaResource)); }
            for (BootstrapConfig b : bootstrapConfigs)
                {
                if (b.nameFeature.equals(nameFeature))
                    { throw new IllegalArgumentException("bootstrap configuration "+nameFeature.name()+" is declared twice in module "+moduleID); }
                }
            bootstrapConfigs.add(new BootstrapConfig(nameFeature, schemaResource));
            return this;
            }

        /**
         * @return the descriptor
         * @throws IllegalArgumentException if an alias points to a feature the module does not declare,
         *                                  or an alias equals one of the module's feature names, or a bootstrap
         *                                  configuration's name feature is undeclared or not of type STRING
         */
        public ConfigModuleDescriptor build()
            {
            for (Map.Entry<String, ConfigFeatureInterface> e : deprecatedAliases.entrySet())
                {
                if (!features.contains(e.getValue()))
                    { throw new IllegalArgumentException("alias "+e.getKey()+" in module "+moduleID+" points to an undeclared feature "+e.getValue().name()); }
                for (ConfigFeatureInterface f : features)
                    {
                    if (f.name().equals(e.getKey()))
                        { throw new IllegalArgumentException("alias "+e.getKey()+" in module "+moduleID+" is also a feature name"); }
                    }
                }
            for (Map.Entry<String, ConfigFeatureInterface> e : runtimeSettings.entrySet())
                {
                if (!features.contains(e.getValue()))
                    { throw new IllegalArgumentException("runtime setting "+e.getKey()+" in module "+moduleID+" points to an undeclared feature "+e.getValue().name()); }
                }
            for (BootstrapConfig b : bootstrapConfigs)
                {
                if (!features.contains(b.nameFeature))
                    { throw new IllegalArgumentException("bootstrap configuration in module "+moduleID+" uses an undeclared feature "+b.nameFeature.name()); }
                if (b.nameFeature.getValueType() != org.metabit.platform.support.config.ConfigFeature.ValueType.STRING)
                    { throw new IllegalArgumentException("bootstrap configuration in module "+moduleID+": feature "+b.nameFeature.name()+" is not of type STRING"); }
                }
            return new ConfigModuleDescriptor(this);
            }
    }

    /** IDs and names come from module code; still, keep messages to one printable line. */
    private static String safe(String s)
        {
        if (s == null)
            { return "[null]"; }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; (i < s.length()) && (i < 80); i++)
            {
            char c = s.charAt(i);
            sb.append(((c < 0x20) || (c > 0x7e)) ? '?' : c);
            }
        return '"'+sb.toString()+'"';
        }
}
//___EOF___
