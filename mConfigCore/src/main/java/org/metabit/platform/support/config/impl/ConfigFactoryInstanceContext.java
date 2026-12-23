package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigLocation;
import org.metabit.platform.support.config.impl.logging.NullLogging;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigFormatInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigStorageProvider;
import org.metabit.platform.support.config.schema.provider.ConfigSchemaProvider;
import org.metabit.platform.support.config.schema.repository.ConfigSchemaRepository;
import org.metabit.platform.support.config.schema.repository.DefaultConfigSchemaRepository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * internal implementation class. Encapsulation of the context  data for a
 * ConfigFactory instance.
 *
 * @version $Id: $Id
 */
public class ConfigFactoryInstanceContext implements ConfigFactoryContext
{
    private final ConfigFactorySettings                       settings;
    private       ConfigLoggingInterface                      logger;
    private       Map<String, ConfigStorageProvider>          storageProviders = Collections.emptyMap();
    private       StorageInstances                            storageInstances; // null: not set by a builder
    private       Map<String, ConfigFormatInterface>          configFormats;
    private final ConfigSearchList                            searchList;
    private       ClassLoader                                 classLoader;
    private       SourceChangeNotifier                        sourceChangeNotifier;
    private       SourceChangeChecker                         sourceChangeChecker;
    private final ConfigSchemaRepository                      schemeRepository = new DefaultConfigSchemaRepository();
    private       ConfigFactory                               factory;
    private       List<ConfigSchemaProvider>                  schemaProviders;  // null: not set by a builder
    private final ModuleReportRecorder                        reportRecorder = new ModuleReportRecorder();
    private       StorageOrder                                storageOrder;     // null: not set by a builder
    private       ModuleBootstrapSchemas                      bootstrapSchemas = new ModuleBootstrapSchemas(null);

    /**
     * constructor.
     *
     * @param configFactorySettings the settings to use.
     */
    public ConfigFactoryInstanceContext(final ConfigFactorySettings configFactorySettings)
        {
        this.settings = configFactorySettings; // or copy
        this.searchList = new ConfigSearchList();
        // safety inits
        this.logger = NullLogging.getSingletonInstance();
        this.configFormats = new HashMap<>();
        this.classLoader = this.getClass().getClassLoader();
        }

    public ConfigFactory getFactory()
        {
        return factory;
        }

    public void setFactory(ConfigFactory factory)
        {
        this.factory = factory;
        }

    /**
     * <p>Getter for the field <code>settings</code>.</p>
     *
     * @return a {@link org.metabit.platform.support.config.impl.ConfigFactorySettings} object
     */
    public ConfigFactorySettings getSettings()
        {
        return settings;
        }

    /**
     * <p>Getter for the field <code>logger</code>.</p>
     *
     * @return a {@link org.metabit.platform.support.config.interfaces.ConfigLoggingInterface} object
     */
    public ConfigLoggingInterface getLogger()
        {
        return logger;
        }

    /**
     * <p>Setter for the field <code>logger</code>.</p>
     *
     * @param logger a {@link org.metabit.platform.support.config.interfaces.ConfigLoggingInterface} object
     */
    public void setLogger(ConfigLoggingInterface logger)
        {
        this.logger = logger;
        }

    /**
     * the storage providers accepted for this factory (tested), by storage ID.
     *
     * @return the providers; never null, unmodifiable
     */
    public Map<String, ConfigStorageProvider> getStorageProviders()
        {
        return storageProviders;
        }

    void setStorageProviders(Map<String, ConfigStorageProvider> storageProviders)
        {
        this.storageProviders = (storageProviders == null) ? Collections.emptyMap() : Collections.unmodifiableMap(storageProviders);
        }

    /**
     * the factory's storage instances, which it initialises and closes.
     *
     * @return the instances; null for a context not made by the builder (the factory then starts without storages)
     */
    StorageInstances getStorageInstances()
        {
        return storageInstances;
        }

    void setStorageInstances(StorageInstances storageInstances)
        {
        this.storageInstances = storageInstances;
        }

    /**
     * <p>Getter for the field <code>searchList</code>.</p>
     *
     * @return a {@link org.metabit.platform.support.config.impl.ConfigSearchList} object
     */
    public ConfigSearchList getSearchList() { return searchList; } // needs a reference which can be changed.

    /**
     * <p>Getter for the field <code>configFormats</code>.</p>
     *
     * @return a {@link java.util.Map} object
     */
    public Map<String, ConfigFormatInterface> getConfigFormats()
        {
        return configFormats;
        }

    /**
     * <p>Setter for the field <code>configFormats</code>.</p>
     *
     * @param configFormats a {@link java.util.Map} object
     */
    public void setConfigFormats(Map<String, ConfigFormatInterface> configFormats)
        {
        this.configFormats = configFormats;
        }

    /**
     * <p>Getter for the field <code>classLoader</code>.</p>
     *
     * @return a {@link java.lang.ClassLoader} object
     */
    public ClassLoader getClassLoader()
        {
        return classLoader;
        }

    /**
     * <p>Setter for the field <code>classLoader</code>.</p>
     *
     * @param classLoader a {@link java.lang.ClassLoader} object
     */
    public void setClassLoader(ClassLoader classLoader)
        {
        this.classLoader = classLoader;
        }

    /**
     * <p>Getter for the field <code>sourceChangeNotifier</code>.</p>
     *
     * @return a {@link org.metabit.platform.support.config.impl.SourceChangeNotifier} object
     */
    public SourceChangeNotifier getSourceChangeNotifier()
        {
        return sourceChangeNotifier;
        }

    /**
     * <p>Setter for the field <code>sourceChangeNotifier</code>.</p>
     *
     * @param sourceChangeNotifier a {@link org.metabit.platform.support.config.impl.SourceChangeNotifier} object
     */
    public void setSourceChangeNotifier(SourceChangeNotifier sourceChangeNotifier)
        {
        this.sourceChangeNotifier = sourceChangeNotifier;
        }

    /** @return the factory's change checker; null where the factory has none (contexts made by hand in tests) */
    public SourceChangeChecker getSourceChangeChecker()
        {
        return sourceChangeChecker;
        }

    /** @param sourceChangeChecker the factory's change checker */
    void setSourceChangeChecker(SourceChangeChecker sourceChangeChecker)
        {
        this.sourceChangeChecker = sourceChangeChecker;
        }

    /** {@inheritDoc} */
    @Override
    public org.metabit.platform.support.config.ConfigEventList getEvents()
        {
        ConfigFactory f = factory;
        return (f == null) ? null : f.getEvents();
        }

    /** {@inheritDoc} Does nothing before the factory has set up its change notifier. */
    @Override
    public void notifyLocationChanged(ConfigLocation changedLocation)
        {
        SourceChangeNotifier notifier = sourceChangeNotifier;
        if (notifier != null)
            { notifier.sendNotificationsAboutChangeInConfigLocation(changedLocation); }
        }

    /**
     * get the scheme repository.
     *
     * @return the scheme repository.
     */
    public ConfigSchemaRepository getSchemaRepository()
        {
        return schemeRepository;
        }

    /**
     * @return the schema providers the modules contribute; if no builder set them (contexts made by hand in tests),
     * those the class loader's modules contribute, without module selection
     */
    public List<ConfigSchemaProvider> getSchemaProviders()
        {
        if (schemaProviders == null)
            { return ModuleContributions.createAll(ConfigModuleDescriptor.ContributionKind.SCHEMA_PROVIDER, ConfigSchemaProvider.class, classLoader); }
        return schemaProviders;
        }

    /** @param schemaProviders the schema providers to use, as created by the builder */
    public void setSchemaProviders(List<ConfigSchemaProvider> schemaProviders)
        {
        this.schemaProviders = Collections.unmodifiableList(new ArrayList<>(schemaProviders));
        }

    /** @return the schemas of the modules' bootstrap configurations; empty unless set by a builder */
    ModuleBootstrapSchemas getBootstrapSchemas()
        {
        return bootstrapSchemas;
        }

    void setBootstrapSchemas(ModuleBootstrapSchemas bootstrapSchemas)
        {
        this.bootstrapSchemas = (bootstrapSchemas != null) ? bootstrapSchemas : new ModuleBootstrapSchemas(null);
        }

    /** @return what the builder and the factory decided, for {@code ConfigFactoryDiagnostics} */
    ModuleReportRecorder getReportRecorder() { return reportRecorder; }

    /** @return the rank of storages within a scope; null if no builder set it */
    public StorageOrder getStorageOrder() { return storageOrder; }

    /** @param storageOrder the rank of storages within a scope, as derived by the builder */
    void setStorageOrder(StorageOrder storageOrder) { this.storageOrder = storageOrder; }
}
//___EOF___
