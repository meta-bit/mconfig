package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.spi.BooleanLiterals;
import org.metabit.platform.support.config.spi.EventRecorder;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.impl.logging.InternalLogger;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.spi.PolicyLocationGuard;
import org.metabit.platform.support.config.impl.logging.NullLogging;
import org.metabit.platform.support.config.impl.logging.StartupBufferLogger;
import org.metabit.platform.support.config.interfaces.*;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor.ContributionKind;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.schema.provider.ConfigSchemaProvider;

import java.util.*;

import static org.metabit.platform.support.config.ConfigFeature.*;

/**
 * Default implementation of ConfigFactoryBuilderInterface.
 * internal component of mconfig core implementation
 */
@SuppressWarnings({"ClassWithTooManyMethods", "OverlyComplexClass"})
public class DefaultConfigFactoryBuilder implements ConfigFactoryBuilder
{
    private static       boolean                            testModePermitted    = true;
    private              boolean                            testModeActive       = false;
    private              EnumMap<ConfigScope, List<String>> testModeDirectories;
    private final        ConfigFactorySettings              configFactorySettings;
    private final        List<String>                       schemaJsons          = new ArrayList<>();
    private final        List<SourceSpec>                   manualSources       = new ArrayList<>(); // in the order added
    private              Map<String, ConfigSchema>          manualSchemas;
    private              ClassLoader                        classLoader;
    /**
     * modules added directly, for core's own tests: they run on the module path, where ServiceLoader ignores
     * class-path service files for classes inside core. Empty in normal use.
     */
    final                List<ConfigModuleInterface>        additionalModulesForTest = new ArrayList<>();
    /** facts asserted by code ({@link #setFact}); each factory built gets a copy in facts of its own */
    private final        ConfigFactsImpl                    codeFacts            = new ConfigFactsImpl();

    public DefaultConfigFactoryBuilder(final Map<String, String> configFactoryParameters)
            throws ConfigCheckedException
        {
        configFactorySettings = initDefaultSettings();
        parseAndApplyConfigParameters(configFactorySettings, configFactoryParameters);
        constructorInit(configFactorySettings);
        }

    public DefaultConfigFactoryBuilder(final String companyName, final String applicationName)
            throws ConfigException
        {
        configFactorySettings = initDefaultSettings();
        configFactorySettings.setString(COMPANY_NAME, companyName);
        configFactorySettings.setString(APPLICATION_NAME, applicationName);
        constructorInit(configFactorySettings);
        }

    public DefaultConfigFactoryBuilder(final String companyName, final String applicationName, final String subPath)
            throws ConfigException
        {
        configFactorySettings = initDefaultSettings();
        configFactorySettings.setString(COMPANY_NAME, companyName);
        configFactorySettings.setString(APPLICATION_NAME, applicationName);
        configFactorySettings.setString(SUB_PATH, subPath);
        constructorInit(configFactorySettings);
        }

    private void parseAndApplyConfigParameters(ConfigFactorySettings targetSettings, Map<String, String> parameters)
            throws ConfigException
        {
        HashMap<String, ConfigFeature> featureLookup = new HashMap<String, ConfigFeature>();
        for (ConfigFeature f : ConfigFeature.values())
            {
            featureLookup.put(f.name().toUpperCase(), f);
            featureLookup.put(f.name().toUpperCase().replace("_", ""), f);
            }
        for (Map.Entry<String, String> entry : parameters.entrySet())
            {
            String key = entry.getKey();
            String value = entry.getValue();
            if (featureLookup.containsKey(key.toUpperCase()))
                {
                ConfigFeature currentFeature = featureLookup.get(key.toUpperCase());
                if (currentFeature.isBooleanType())
                    {
                    Boolean flag = BooleanLiterals.parse(value);
                    if (flag == null)
                        throw new ConfigException("feature \""+currentFeature.name()+"\" takes a Boolean value: true/false, yes/no, on/off, 1/0");
                    targetSettings.setBoolean(currentFeature, flag);
                    }
                else if (currentFeature.isStringType())
                    targetSettings.setString(currentFeature, value);
                else if (currentFeature.isNumberType())
                    targetSettings.setInteger(currentFeature, Integer.valueOf(value));
                else
                    throw new UnsupportedOperationException("type of feature "+currentFeature.name()+" not handled in mapping function");
                }
            else
                throw new ConfigException("no feature named \""+key+'\"');
            }
        }

    /**
     * choose mConfig's own logger: the redirect target if set, else the logger named by LOGGING_TO_USE_IN_CONFIGLIB,
     * else the one with the highest priority whose init() succeeds. Every logger returned has been initialised; if the
     * redirect target or the named logger fails its init(), the choice falls back to the next rule.
     *
     * @param loggers        the logger contributions of the accepted modules, in load order
     * @param specificLogger the value of LOGGING_TO_USE_IN_CONFIGLIB; empty or null for none
     * @param problems       receives the reasons a requested logger was not used, for logging by the chosen one
     */
    static ConfigLoggingInterface findLoggerForConfigUse(final List<ContributionLoader.Created<ConfigLoggingInterface>> loggers, final String specificLogger,
            ConfigFactorySettings configFactorySettings, List<String> problems)
        {
        ConfigLoggingInterface logger = null;

        String redirectTarget = configFactorySettings.getString(LOGGING_REDIRECT_TARGET);
        if (redirectTarget != null)
            {
            InternalLogger internal = new InternalLogger(redirectTarget);
            if (internal.init(configFactorySettings))
                {
                if (internal.getInitProblem() != null)
                    { problems.add("LOGGING_REDIRECT_TARGET "+LogSafe.text(redirectTarget)+": "+internal.getInitProblem()); }
                return internal;
                }
            problems.add("LOGGING_REDIRECT_TARGET "+LogSafe.text(redirectTarget)+" refused: "+internal.getInitProblem()+"; another logger is used");
            }

        ConfigLoggingInterface failedNamed = null; // not tried again by priority
        if ((specificLogger != null) && !specificLogger.trim().isEmpty())
            {
            boolean found = false;
            for (ContributionLoader.Created<ConfigLoggingInterface> created : loggers)
                {
                ConfigLoggingInterface current = created.instance;
                if (!specificLogger.trim().equalsIgnoreCase(current.getServiceModuleName()))
                    { continue; }
                found = true;
                if (current.init(configFactorySettings))
                    { return current; }
                failedNamed = current;
                problems.add("logger "+LogSafe.text(specificLogger)+" named by LOGGING_TO_USE_IN_CONFIGLIB failed to initialise; the logger with the highest priority is used");
                break;
                }
            if (!found)
                { problems.add("logger "+LogSafe.text(specificLogger)+" named by LOGGING_TO_USE_IN_CONFIGLIB is not installed or its module is not used; the logger with the highest priority is used"); }
            }

        int highestPriorityEncountered = 0;
        for (ContributionLoader.Created<ConfigLoggingInterface> created : loggers)
            {
            ConfigLoggingInterface current = created.instance;
            if (current == failedNamed)
                { continue; }
            int priority = current.getServiceModulePriority();
            if (priority > highestPriorityEncountered)
                {
                if (current.init(configFactorySettings) == true)
                    {
                    highestPriorityEncountered = priority;
                    logger = current;
                    }
                }
            }
        return (logger != null) ? logger : NullLogging.getSingletonInstance();
        }

    /** the instances of created contributions. */
    private static <T> List<T> instances(List<ContributionLoader.Created<T>> created)
        {
        List<T> list = new ArrayList<>(created.size());
        for (ContributionLoader.Created<T> c : created)
            { list.add(c.instance); }
        return list;
        }

    private ConfigFactorySettings initDefaultSettings()
        {
        ConfigFactorySettings configFactorySettings = new ConfigFactorySettings();
        ConfigFactorySettings.initDefaults(configFactorySettings);
        return configFactorySettings;
        }

    private void constructorInit(ConfigFactorySettings configFactorySettings)
            throws ConfigException
        {
        try
            {
            for (ConfigFeature feature : new ConfigFeature[] {COMPANY_NAME, APPLICATION_NAME, SUB_PATH})
                {
                String value = configFactorySettings.getString(feature);
                if (value != null && !value.isEmpty())
                    configFactorySettings.setString(feature, value);
                }

            // CURRENT_PLATFORM_OS, CURRENT_USER_ID and HOSTNAME are answered by the facts (detection in the facts
            // package), determined on first read: the host-name lookup may fail or take long (MLIB-158, MLIB-159)
            }
        catch (Exception t)
            {
            throw new ConfigException(t);
            }
        testModeDirectories = new EnumMap<ConfigScope, List<String>>(ConfigScope.class);
        manualSchemas = new HashMap<>();
        }

    @Override
    public ConfigFactory build()
            throws ConfigException
        {
        try
            {
            return buildFactory();
            }
        catch (RuntimeException | Error e)
            {
            // the factory erases the credentials of added sources when it closes; without a factory, do it here
            for (SourceSpec pending : manualSources)
                { StorageInstances.eraseSecrets(pending.getInstance()); }
            throw e;
            }
        }

    private ConfigFactory buildFactory()
            throws ConfigException
        {
        // Start-up phases (MLIB-166/169):
        //  0 Boot     - descriptors core and the context class loader see; runtime settings; class loader.
        //  1 Declare  - descriptors of the final class loader, checked; this factory's feature catalogue.
        //  2 Configure- values set by name before the features were known, the component file, the test-mode gates.
        //  3 Select   - one accept/refuse decision per module and contribution, each recorded (ModuleReport.Decision);
        //               mConfig's logger first, from the accepted modules. Messages written before it exists are
        //               held (StartupBufferLogger) and handed to it.
        // Module descriptors come first, so runtime settings and mconfig.properties recognise module features and
        // check their levels (MLIB-164, MLIB-168).
        ModuleLoader moduleLoader = new ModuleLoader();
        ModuleCatalogue modules = new ModuleCatalogue();
        ContributionLoader contributions = new ContributionLoader();
        // core's own module always, first; found again through its registration, it counts once. A lost registration
        // is still reported, by ServiceRegistrationCheck.
        moduleLoader.load(Collections.<ConfigModuleInterface>singletonList(new CoreModule()).iterator());
        moduleLoader.load(this.getClass().getClassLoader());
        moduleLoader.load(Thread.currentThread().getContextClassLoader());
        moduleLoader.load(additionalModulesForTest.iterator());
        modules.checkDefinitions(moduleLoader.getModules());
        configFactorySettings.useCatalogue(modules.getFeatureCatalogue());

        // module runtime settings come from the descriptors; core knows no module by name (MLIB-169)
        List<String> unknownRuntimeSettings = new ArrayList<>();
        List<String> overriddenRuntimeSettings = new ArrayList<>();
        List<String> refusedRuntimeSettings = RuntimeConfigurator.applyRuntimeSettingsFromEnvVars(configFactorySettings, modules.getRuntimeSettings(),
                unknownRuntimeSettings, overriddenRuntimeSettings);

        classLoader = this.getClass().getClassLoader();
        if (configFactorySettings.getBoolean(USE_SYSTEM_CLASS_LOADER))
            {
            classLoader = ClassLoader.getSystemClassLoader();
            }
        if (configFactorySettings.getBoolean(USE_CONTEXT_CLASS_LOADER))
            {
            classLoader = Thread.currentThread().getContextClassLoader();
            }
        // phase 1: the final class loader may see more modules
        if (!moduleLoader.load(classLoader).isEmpty())
            {
            modules.checkDefinitions(moduleLoader.getModules());
            configFactorySettings.useCatalogue(modules.getFeatureCatalogue());
            }
        // mConfig's logger is chosen after the component file and module selection (phase 3), so both take part in
        // the choice: LOGGING_TO_USE_IN_CONFIGLIB and DISABLED_MODULE_IDS from mconfig.properties count, and a disabled
        // or refused module never provides it. Until then, messages are held and handed to it once it exists.
        StartupBufferLogger startupLog = new StartupBufferLogger();
        for (String refused : refusedRuntimeSettings)
            {
            startupLog.warn("runtime setting "+refused+" ignored: only code may set this feature");
            }
        for (String unknown : unknownRuntimeSettings)
            {
            startupLog.warn("runtime setting "+LogSafe.text(unknown)+" ignored: no core setting and no installed module offers it");
            }
        for (String overridden : overriddenRuntimeSettings)
            {
            startupLog.warn("runtime setting "+LogSafe.text(overridden));
            }
        for (String problem : moduleLoader.drainProblems())
            { startupLog.warn(problem); }
        for (String warning : modules.drainWarnings())
            { startupLog.warn(warning); }
        for (String name : configFactorySettings.adoptRawSettings())
            { startupLog.warn("setting "+LogSafe.text(name)+" ignored: its value does not fit the feature's type"); }
        for (Map.Entry<String, String> e : configFactorySettings.drainDeprecatedNamesUsed().entrySet())
            { startupLog.warn("feature name "+LogSafe.text(e.getKey())+" is deprecated; use "+e.getValue()+" instead."); }
        ConfigFactoryInstanceContext ctx = new ConfigFactoryInstanceContext(configFactorySettings);
        ctx.setClassLoader(classLoader);
        // the factory is not a contribution; alternatives come at the level of Configuration implementations (MLIB-177)
        ConfigFactoryInternal configFactory = new DefaultConfigFactory();
        if (configFactory.evaluateRequirements(configFactorySettings) < 0) // also takes over settings it caches
            throw new ConfigException(ConfigException.ConfigExceptionReason.FACTORY_INIT_FAILED);

        // the factory's own facts (MLIB-158), before the component file, which may assert facts (facts/<key>)
        ConfigFactsImpl facts = createFactsForFactory(moduleLoader.getModules(), startupLog);
        configFactorySettings.useFacts(facts);
        ctx.setFacts(facts);
        publishFactLikeFeatures(facts, startupLog); // set by code or runtime settings; before the file, so they win over it

        // self-configuration from mconfig.properties: after code and runtime settings (which win),
        // and before the test-mode gates, so that forbidTestMode() and PERMIT_TEST_MODE also cover file-set test mode.
        SelfConfigurator.apply(configFactorySettings, classLoader, startupLog);

        // enable or disable test mode based on settings. security relevant
        if (testModePermitted && configFactorySettings.getBoolean(PERMIT_TEST_MODE))
            {
            if (testModeActive || configFactorySettings.getBoolean(TEST_MODE))
                {
                configFactorySettings.setBoolean(TEST_MODE, true);
                if (testModeDirectories != null && !testModeDirectories.isEmpty())
                    {
                    List<String> unparsedDirs = new ArrayList<>();
                    for (Map.Entry<ConfigScope, List<String>> entry : testModeDirectories.entrySet())
                        {
                        for (String path : entry.getValue())
                            {
                            unparsedDirs.add(entry.getKey().name()+":"+path);
                            }
                        }
                    configFactorySettings.setStrings(TESTMODE_DIRECTORIES, unparsedDirs);
                    }
                else if (configFactorySettings.isSet(TESTMODE_DIRECTORIES))
                    {
                    // keep existing TESTMODE_DIRECTORIES if they were set via setFeature
                    }
                startupLog.info("test mode enabled");
                }
            }
        else
            {
            configFactorySettings.setBoolean(TEST_MODE, false);
            }

        // mConfig modules present without service registration: broken packaging (MLIB-156). After self-configuration,
        // so a component can accept it in its own mconfig.properties.
        ServiceRegistrationCheck.check(classLoader, configFactorySettings, startupLog);

        // collect the providers
        Map<String, ConfigFormatInterface> configFormats;

        List<String> disabledModules = configFactorySettings.getStrings(DISABLED_MODULE_IDS);
        // module selection: DISABLED_MODULE_IDS by module ID, then capability exclusion (MLIB-168)
        modules.select(disabledModules);
        for (String warning : modules.drainWarnings())
            { startupLog.warn(warning); }

        // mConfig's logger: from the accepted modules only, initialised with all settings (code, runtime, file)
        List<String> loggerProblems = new ArrayList<>();
        ConfigLoggingInterface logger = findLoggerForConfigUse(contributions.create(modules.getAcceptedModules(), ContributionKind.LOGGER, ConfigLoggingInterface.class),
                configFactorySettings.getString(LOGGING_TO_USE_IN_CONFIGLIB), configFactorySettings, loggerProblems);
        logger.trace("logging started");
        startupLog.replayTo(logger);
        for (String problem : loggerProblems)
            { logger.warn(problem); }
        for (String warning : contributions.drainWarnings())
            { logger.warn(warning); }
        facts.setLogger(logger);
        ctx.setLogger(logger);

        if (!modules.getDisabledModuleIDs().isEmpty())
            { logger.debug("modules disabled by DISABLED_MODULE_IDS: "+modules.getDisabledModuleIDs()); }
        logger.debug("modules in use: "+modules.getAcceptedModuleIDs());
        // only accepted modules contribute: refused and disabled modules' contributions are never created
        List<ModuleLoader.LoadedModule> acceptedModules = modules.getAcceptedModules();
        if (acceptedModules.stream().noneMatch(ContributionLoader::isCore))
            {
            throw new ConfigException(ConfigException.ConfigExceptionReason.JAVA_SERVICE_CONFIGURATION_ERROR,
                    "mConfig's core module was refused; another module probably uses the reserved module ID \""+CoreModule.MODULE_ID+"\"");
            }
        declareModuleFacts(facts, acceptedModules);

        List<ContributionLoader.Created<ConfigStorageProvider>> createdStorages = new ArrayList<>(contributions.create(acceptedModules, ContributionKind.STORAGE, ConfigStorageProvider.class));
        // secret accesses take part as storages, through the secrets adapter of mConfigSecrets (MLIB-152, 2026-12-03)
        createdStorages.addAll(adaptSecretAccess(acceptedModules, createdStorages, contributions));
        // rank within a scope: explicit STORAGE_TYPE_PRIORITIES first, then category, then storage ID (MLIB-169)
        Map<String, StorageCategory> storageCategories = new HashMap<>();
        for (ContributionLoader.Created<ConfigStorageProvider> c : createdStorages)
            { storageCategories.put(c.contribution.getId(), c.contribution.getCategory()); }
        StorageOrder storageOrder = new StorageOrder(storageCategories,
                configFactorySettings.isExplicitlySet(STORAGE_TYPE_PRIORITIES.name()) ? configFactorySettings.getStrings(STORAGE_TYPE_PRIORITIES) : null);
        ctx.setStorageOrder(storageOrder);
        Map<String, ConfigStorageProvider> storageProviders = findStorageProviders(createdStorages, disabledModules, contributions, logger);
        Set<String> installedStorageIDs = new HashSet<>(storageCategories.keySet());
        // the application's specs are handed over: their credentials are erased when the factory closes, whether or
        // not they get an instance (if build() fails, by build() itself)
        StorageInstances storageInstances = new StorageInstances();
        List<StorageInstanceSpec> addedSpecs = new ArrayList<>();
        for (SourceSpec pending : manualSources)
            {
            addedSpecs.add(pending.getInstance());
            storageInstances.handOver(pending.getInstance());
            }
        // one instance name with different parameters: fail before any instance exists (refuse, don't guess)
        StorageInstances.checkNamedConflicts(addedSpecs);
        configFormats = findConfigFormats(contributions.create(acceptedModules, ContributionKind.FORMAT, ConfigFormatInterface.class), disabledModules, contributions, logger);
        List<ConfigFactoryHook> factoryHooks = instances(contributions.create(acceptedModules, ContributionKind.FACTORY_HOOK, ConfigFactoryHook.class));
        ctx.setSchemaProviders(instances(contributions.create(acceptedModules, ContributionKind.SCHEMA_PROVIDER, ConfigSchemaProvider.class)));
        // the modules' bootstrap configurations; their schemas are loaded in initialize(), before all others (MLIB-183)
        ctx.setBootstrapSchemas(ModuleBootstrapSchemas.of(acceptedModules));
        for (String warning : contributions.drainWarnings())
            { logger.warn(warning); }
        // selection is done: a report asked for from here on (hooks, postInit()) has these decisions (INCOMPLETE)
        ctx.getReportRecorder().setDecisions(decisions(modules, contributions));

        // guard clauses, with lengthy messages. Problems of this kind are rare and indicate misconfiguration.
        if (storageProviders.isEmpty())
            {
            logger.error("*** No config storages discovered. ***\nHINTS: \n- Enable DEBUG logging (`mConfigLoggingSlf4j` + <logger name=\"metabit.config\" level=\"DEBUG\"/>)\n- Use factory.listAvailableConfigurations()\n- Run `mconfig <company>:<app> list` CLI\n- Verify paths/formats per [Getting Started](https://meta-bit.github.io/mconfig/getting-started.html)\n- See FAQ: [Config values always defaults/null]");
            }
        if (configFormats.isEmpty())
            {
            logger.error("*** No config formats discovered. ***\nHINTS: Add format modules (e.g., `mConfigFormatJavaProperties`, `mConfigFormatYAMLwithJackson`) matching your file extensions (.properties, .yaml, etc.).");
            }

        if (configFactorySettings.getBoolean(TEST_MODE) && (testModeDirectories == null || testModeDirectories.isEmpty()) && !configFactorySettings.isSet(TESTMODE_DIRECTORIES))
            {
            logger.warn("*** Test mode active but no test directories configured. ***\nHINTS: \n- Place files in `src/test/resources/.config/<company>/<app>/`\n- Or `ConfigFactoryBuilder.setFeature(ConfigFeature.TESTMODE_DIRECTORIES, List.of(\"USER:src/test/configs\"));`\n- See [Test Mode docs](https://meta-bit.github.io/mconfig/test-mode.html)");
            }

        // provide full context to formats so they can emit events, etc.
        for (ConfigFormatInterface fmt : configFormats.values())
            {
            try
                {
                fmt.initialize(ctx);
                logger.trace("initialized format "+fmt.getFormatID()+" with context");
                }
            catch (Exception e)
                {
                logger.warn("failed to initialize format "+fmt.getFormatID(), e);
                }
            }

        // store providers found
        ctx.setConfigFormats(configFormats);
        ctx.setStorageProviders(storageProviders);
        ctx.setStorageInstances(storageInstances);

        // merge schemas into immutable map
        if (!schemaJsons.isEmpty() || (manualSchemas != null && !manualSchemas.isEmpty()))
            {
            Map allSchemes = new HashMap();
            if (manualSchemas != null && !manualSchemas.isEmpty())
                { allSchemes.putAll(manualSchemas); }
            for (String json : schemaJsons)
                {
                try
                    {
                    Map parsed = ConfigSchema.fromJSON(json, ctx);
                    allSchemes.putAll(parsed);
                    }
                catch (ConfigCheckedException e)
                    {
                    throw new ConfigException(e);
                    }
                }
            configFactorySettings.setObject(CONFIG_SCHEMA_LIST, Collections.unmodifiableMap(allSchemes));
            }

        // perform post-initialization for all providers found,
        // providing the now fully functional configFactory for self-configuration.
        // order:
        // 1. storage (secret accesses included: they are storages through the secrets adapter)
        // 2. factory hook
        // 3. logger
        // Each of which may want to use/build upon functionality by the previous ones.
        // A component may have multiple roles, which would result in multiple post-init calls.
        // hence defensive programming: avoid duplicate initialization.
        final BootstrapConfigContext bootstrapCtx = (BootstrapConfigContext) configFactory;
        Set<Object> postInitialized = new HashSet<>();
        // From here on storages run: a failure closes them again (and erases the specs' credentials) before build()
        // throws, since no factory reaches the caller who could close it.
        boolean factoryInitialized = false;
        try
            {
            // the default instances (not initialised yet; initialize() does that)
            createDefaultInstances(storageInstances, storageProviders, storageOrder, ctx, logger);
            // init factory with the providers found
            factoryInitialized = true; // initialize() starts the change notifier and the instances even when it fails
            if (!configFactory.initialize(ctx))
                throw new ConfigException(ConfigException.ConfigExceptionReason.FACTORY_INIT_FAILED);
            // events raised before the factory existed (module and contribution refusals)
            for (ConfigEvent event : modules.drainEvents())
                { EventRecorder.record(event, ctx); }
            for (ConfigEvent event : contributions.drainEvents())
                { EventRecorder.record(event, ctx); }

            // register the sources the application added (addSource(SourceSpec)): each gets a shared or a new
            // instance (rule D, StorageInstances). A source of a storage that is not active (test() refused: in test
            // mode, Vault and AWS need their BYPASS_TEST feature) is left out, so tests reach real endpoints only
            // when intended.
            for (SourceSpec pending : manualSources)
                {
                ConfigStorageLocation source = locationForSpec(pending, storageInstances, storageProviders, installedStorageIDs, ctx, logger);
                if (source == null)
                    { continue; }
                ctx.getSearchList().insertAtScopeEnd(source, source.getScope());
                }

            // same order as init(): the default instances in StorageOrder, then those created for added sources
            for (StorageInstances.Entry entry : new ArrayList<>(storageInstances.entries()))
                {
                if (postInitialized.add(entry.instance))
                    {
                    entry.instance.postInit(bootstrapCtx);
                    // locations known only now (bootstrap configuration read in postInit); ranked like default locations
                    List<ConfigStorageLocation> late = entry.instance.getPostInitLocations();
                    for (ConfigStorageLocation location : (late != null) ? late : Collections.<ConfigStorageLocation>emptyList())
                        {
                        if ((location == null) || (location.getStorage() != entry.instance))
                            {
                            logger.warn("storage instance "+LogSafe.text(String.valueOf(entry.instance.getInstanceID()))+": a location that is not its own was ignored");
                            continue;
                            }
                        ctx.getSearchList().insertAsDefault(location, location.getScope()); // ranks like a default location
                        }
                    }
                }
            }
        catch (RuntimeException e)
            {
            closeAfterFailedBuild(configFactory, factoryInitialized, storageInstances, logger);
            throw e;
            }

        // facts are final once the storages have started (MLIB-158): storages publish in init() and postInit().
        // Before the factory hooks and the logger get the factory, so a configuration they open already sees the
        // locations keyed by facts (it is cached). Per-fact finalisation comes with the bring-up order (MLIB-166).
        facts.freeze();

        // perform post-initialization for all factory hooks found,
        // providing the now fully functional configFactory for self-configuration.
        for (ConfigFactoryHook hook : factoryHooks)
            {
            try
                {
                if (hook.initialize(ctx))
                    {
                    if (postInitialized.add(hook))
                        {
                        hook.postInit(configFactory);
                        }
                    }
                else
                    {
                    logger.warn("factory hook "+hook.getHookID()+" initialization failed.");
                    }
                }
            catch (Exception e)
                {
                logger.error("failed to initialize factory hook "+hook.getHookID(), e);
                }
            }

        // finally, allow the logger to refine its configuration using the now fully functional factory
        if (postInitialized.add(logger))
            {
            logger.postInit(configFactory);
            }

        // modules first, then their contributions; shown by `mconfig modules`, dumped at DEBUG (MLIB-169)
        List<ModuleReport.Decision> selection = decisions(modules, contributions);
        ctx.getReportRecorder().setDecisions(selection);
        if (logger.isDebugEnabled())
            {
            for (ModuleReport.Decision r : selection)
                { logger.debug("selection: "+LogSafe.text(r.toString())); }
            }

        // the host name lookup is lazy; only debug logging makes it run at start
        if (logger.isDebugEnabled())
            { logger.debug("facts: "+facts.describe()); }
        ctx.getReportRecorder().markComplete();
        return configFactory;
        }

    /** the decisions for the report: modules first, then their contributions, each in the order made. */
    private static List<ModuleReport.Decision> decisions(ModuleCatalogue modules, ContributionLoader contributions)
        {
        List<ModuleReport.Decision> list = new ArrayList<>(modules.getModuleRecords());
        list.addAll(contributions.getRecords());
        return list;
        }


    @Override
    public ConfigFactoryBuilder setFact(ConfigFactKeyInterface key, String value, ConfigFact.Stability stability)
        {
        codeFacts.publish(key, value, ConfigFact.Level.EXPLICIT, stability, ConfigFactsImpl.PUBLISHER_CODE);
        return this;
        }

    /**
     * the facts for the factory being built: core's detection and what code asserted; the keys of all loaded modules
     * are known (so the component file can name them). Publishing rights follow after module selection
     * ({@link #declareModuleFacts}).
     */
    private ConfigFactsImpl createFactsForFactory(Collection<ModuleLoader.LoadedModule> loadedModules, ConfigLoggingInterface logger)
        {
        ConfigFactsImpl facts = configFactorySettings.facts().withSameDetection();
        facts.setLogger(logger);
        facts.adoptPublications(codeFacts);
        for (ModuleLoader.LoadedModule module : loadedModules)
            {
            for (ConfigFactKeyInterface key : module.descriptor.getFactKeys())
                { facts.know(key); }
            }
        return facts;
        }

    /** the accepted modules may publish the fact keys they declare. */
    private static void declareModuleFacts(ConfigFactsImpl facts, List<ModuleLoader.LoadedModule> acceptedModules)
        {
        for (ModuleLoader.LoadedModule module : acceptedModules)
            {
            for (ConfigFactKeyInterface key : module.descriptor.getFactKeys())
                { facts.declare(module.id(), key); }
            }
        }

    /**
     * {@code HOSTNAME}, {@code CURRENT_USER_ID} and {@code CURRENT_PLATFORM_OS} (all deprecated since 0.9.2) set by code
     * or runtime settings: asserted facts (EXPLICIT, STABLE), unless code asserted the fact with {@code setFact()},
     * which wins. The component file cannot set {@code HOSTNAME} (SelfConfigurator refuses it).
     */
    @SuppressWarnings("deprecation")
    private void publishFactLikeFeatures(ConfigFactsImpl facts, ConfigLoggingInterface logger)
        {
        publishFactLikeFeature(facts, HOSTNAME, ConfigFactKey.HOST, logger);
        publishFactLikeFeature(facts, CURRENT_USER_ID, ConfigFactKey.USER, logger);
        publishFactLikeFeature(facts, CURRENT_PLATFORM_OS, ConfigFactKey.OS, logger);
        }

    private void publishFactLikeFeature(ConfigFactsImpl facts, ConfigFeature feature, ConfigFactKey key, ConfigLoggingInterface logger)
        {
        if (!configFactorySettings.isExplicitlySet(feature))
            { return; }
        Object raw = configFactorySettings.get((Object) feature);
        String value = (raw instanceof Enum) ? ((Enum<?>) raw).name() : ((raw == null) ? null : String.valueOf(raw)); // OS: an enum
        if ((value == null) || value.trim().isEmpty())
            { return; }
        if (facts.isPublishedAt(key, ConfigFact.Level.EXPLICIT))
            {
            logger.debug("feature "+feature.name()+" not used as fact "+key.getKey()+": setFact() asserted it");
            return;
            }
        facts.publish(key, value, ConfigFact.Level.EXPLICIT, ConfigFact.Stability.STABLE, "feature "+feature.name());
        }

    public static void forbidTestMode()
        { testModePermitted = false; }

    public static void permitTestMode()
        { testModePermitted = true; }

    /**
     * Sets the test mode for the configuration factory instance.
     *
     * @param testMode true to activate test mode, false to deactivate.
     */
    @Override
    public ConfigFactoryBuilder setTestMode(boolean testMode)
        {
        if (testMode && !testModePermitted)
            {
            return this;
            }
        testModeActive = testMode;
        configFactorySettings.setBoolean(TEST_MODE, testMode);
        return this;
        }

    @Override
    public ConfigFactoryBuilder setTestConfigPaths(ConfigScope scopeToSetFor, List<String> directories)
            throws ConfigCheckedException
        {
        testModeDirectories.put(scopeToSetFor, Collections.unmodifiableList(directories));
        return this;
        }

    @Override
    public ConfigFactoryBuilder setTestEnvironment(Map<String, String> variables)
            throws ConfigException
        {
        if (variables == null)
            {
            configFactorySettings.setObject(TEST_ENVIRONMENT, Collections.<String, String>emptyMap());
            return this;
            }
        Map<String, String> copy = new HashMap<>(variables.size()*2);
        for (Map.Entry<String, String> e : variables.entrySet())
            {
            if ((e.getKey() == null) || (e.getValue() == null))
                { throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID); }
            copy.put(e.getKey(), e.getValue());
            }
        configFactorySettings.setObject(TEST_ENVIRONMENT, Collections.unmodifiableMap(copy));
        return this;
        }

    /** core's own storages: schema defaults and the in-memory RUNTIME/SESSION layers. Never excluded. */
    private static final List<String> ALWAYS_ALLOWED_STORAGES = Arrays.asList("defaults", "RAM");

    /**
     * whether a storage ID is covered by a STORAGE_TYPE_PRIORITIES list: an entry matches the ID itself, or a family of
     * IDs it is the prefix of, separated by "-" or "." ("RAM" covers "RAM-SESSION", "secrets" covers "secrets.vault").
     */
    static boolean isStorageListed(String storageID, List<String> priorities)
        {
        for (List<String> list : Arrays.asList(ALWAYS_ALLOWED_STORAGES, priorities))
            {
            if (list == null)
                { continue; }
            for (String entry : list)
                {
                if (matchesStorageEntry(storageID, entry))
                    { return true; }
                }
            }
        return false;
        }

    /**
     * position of a storage ID in a STORAGE_TYPE_PRIORITIES list, with the family matching of
     * {@link #isStorageListed(String, List)}: an exact entry counts first, otherwise the first family entry
     * ("RAM" for "RAM-SESSION").
     *
     * @return the index, or -1 if the list is null or does not cover the ID
     */
    static int storagePriorityIndex(String storageID, List<String> priorities)
        {
        if ((priorities == null) || (storageID == null))
            { return -1; }
        int exact = priorities.indexOf(storageID);
        if (exact >= 0)
            { return exact; }
        for (int i = 0; i < priorities.size(); i++)
            {
            if (matchesStorageEntry(storageID, priorities.get(i)))
                { return i; }
            }
        return -1;
        }

    private static boolean matchesStorageEntry(String storageID, String entry)
        {
        return storageID.equals(entry) || storageID.startsWith(entry+"-") || storageID.startsWith(entry+".");
        }

    /**
     * the storages to use: created ones, minus those listed in DISABLED_MODULE_IDS by storage ID, those not covered
     * by STORAGE_TYPE_PRIORITIES when STORAGE_TYPE_ALLOW_ALL_STORAGES is false, and those whose test() refuses.
     * IDs were checked when the contributions were created.
     */
    /** detail code of the event for a secret access without the secrets adapter */
    static final String SECRETS_ADAPTER_MISSING = "SECRETS_ADAPTER_MISSING";

    /**
     * the secret accesses as storage providers, through the secrets adapter ({@code mConfigSecrets}). Without an
     * adapter each secret access is refused (WARNING, {@code SOURCE_UNAVAILABLE} with {@link #SECRETS_ADAPTER_MISSING});
     * with several adapters, the first is used. A secret access whose ID a storage has already is refused; from here on,
     * the secret accesses go the storages' way (DISABLED_MODULE_IDS, allow list, test(), rank, instances).
     */
    private static List<ContributionLoader.Created<ConfigStorageProvider>> adaptSecretAccess(List<ModuleLoader.LoadedModule> modules,
                                                                                             List<ContributionLoader.Created<ConfigStorageProvider>> storages, ContributionLoader contributions)
        {
        List<ContributionLoader.Created<ConfigStorageProvider>> result = new ArrayList<>();
        List<ContributionLoader.Created<ConfigSecretAccess>> providers = contributions.create(modules, ContributionKind.SECRET_ACCESS, ConfigSecretAccess.class);
        if (providers.isEmpty())
            { return result; }
        List<ContributionLoader.Created<ConfigSecretsAdapter>> adapters = contributions.create(modules, ContributionKind.SECRETS_ADAPTER, ConfigSecretsAdapter.class);
        if (adapters.isEmpty())
            {
            for (ContributionLoader.Created<ConfigSecretAccess> p : providers)
                { contributions.refuseCreated(p, SECRETS_ADAPTER_MISSING, "a secret access needs the secrets adapter; add the dependency org.metabit.platform.support.config:mconfigsecrets"
                        +" (or, if it is there, take module \"secrets\" out of DISABLED_MODULE_IDS)"); }
            return result;
            }
        ConfigSecretsAdapter adapter = adapters.get(0).instance;
        for (int i = 1; i < adapters.size(); i++)
            { contributions.refuseCreated(adapters.get(i), ContributionLoader.DETAIL_CODE, "only one secrets adapter is used, the one of module "+adapters.get(0).moduleID); }
        Set<String> storageIDs = new HashSet<>();
        for (ContributionLoader.Created<ConfigStorageProvider> s : storages)
            { storageIDs.add(s.contribution.getId()); }
        for (ContributionLoader.Created<ConfigSecretAccess> p : providers)
            {
            String id = p.contribution.getId();
            if (storageIDs.contains(id))
                {
                contributions.refuseCreated(p, ContributionLoader.DETAIL_CODE, "a storage has the same ID");
                continue;
                }
            ConfigStorageProvider adapted;
            try
                { adapted = adapter.adapt(p.instance, p.contribution.getCategory()); }
            catch (RuntimeException | LinkageError e)
                {
                contributions.refuseCreated(p, ContributionLoader.DETAIL_CODE, "the secrets adapter failed: "+ContributionLoader.causeChain(e));
                continue;
                }
            if ((adapted == null) || !id.equals(adapted.getStorageID()))
                {
                contributions.refuseCreated(p, ContributionLoader.DETAIL_CODE, "the secrets adapter returned no storage provider with its ID");
                continue;
                }
            storageIDs.add(id);
            result.add(new ContributionLoader.Created<>(p.moduleID, p.contribution, adapted));
            }
        return result;
        }

    private Map<String, ConfigStorageProvider> findStorageProviders(List<ContributionLoader.Created<ConfigStorageProvider>> created, List<String> disabledIDs,
                                                                    ContributionLoader contributions, ConfigLoggingInterface logger)
        {
        Map<String, ConfigStorageProvider> storages = new HashMap<>();
        boolean allowAll = configFactorySettings.getBoolean(STORAGE_TYPE_ALLOW_ALL_STORAGES);
        List<String> priorities = configFactorySettings.getStrings(STORAGE_TYPE_PRIORITIES);
        for (ContributionLoader.Created<ConfigStorageProvider> c : created)
            {
            String id = c.contribution.getId();
            String refusal = null;
            if ((disabledIDs != null) && disabledIDs.contains(id))
                { refusal = "listed in DISABLED_MODULE_IDS"; }
            else if (!allowAll && !isStorageListed(id, priorities))
                { refusal = "not in STORAGE_TYPE_PRIORITIES, and STORAGE_TYPE_ALLOW_ALL_STORAGES is false"; }
            else if (!c.instance.test(configFactorySettings, logger))
                { refusal = "its test() refused to run with the current settings"; }
            if (refusal != null)
                {
                logger.debug("config storage "+id+" not used: "+refusal);
                contributions.record(c.moduleID, c.contribution.getKind(), id, false, refusal);
                continue;
                }
            logger.debug("config storage "+id+" accepted");
            storages.put(id, c.instance);
            }
        return storages;
        }

    /**
     * the default instances of the accepted providers, providers in {@link StorageOrder}. Not initialised yet; the
     * factory does that. {@code defaultInstances()} gets a context without reads (0.9.0; reads from 0.9.3). A provider
     * that fails here, or one of its specs, is left out with a WARNING; the factory starts without it.
     */
    private static void createDefaultInstances(StorageInstances instances, Map<String, ConfigStorageProvider> providers, StorageOrder order,
                                               ConfigFactoryInstanceContext ctx, ConfigLoggingInterface logger)
        {
        List<ConfigStorageProvider> sorted = new ArrayList<>(providers.values());
        sorted.sort((a, b)->order.compare(a.getStorageID(), b.getStorageID()));
        for (ConfigStorageProvider provider : sorted)
            {
            String id = provider.getStorageID();
            List<StorageInstanceSpec> specs;
            try
                {
                specs = provider.defaultInstances(new NoReadsBootstrapContext(logger, id));
                }
            catch (RuntimeException e)
                {
                logger.warn("storage "+LogSafe.text(id)+" not used: its default instances could not be determined: "+ContributionLoader.causeChain(e));
                ctx.getReportRecorder().instance(id, null, true, false, "its default instances could not be determined: "+ContributionLoader.causeChain(e));
                continue;
                }
            if (specs == null)
                { continue; }
            for (StorageInstanceSpec spec : specs)
                {
                if ((spec == null) || !id.equals(spec.getProviderID()))
                    {
                    logger.warn("storage "+LogSafe.text(id)+": a default instance for another storage was ignored");
                    continue;
                    }
                try
                    {
                    instances.obtain(spec, provider, ctx, true);
                    }
                catch (RuntimeException e)
                    {
                    logger.warn("storage "+LogSafe.text(id)+": a default instance could not be created: "+ContributionLoader.causeChain(e));
                    ctx.getReportRecorder().instance(id, null, true, false, "a default instance could not be created: "+ContributionLoader.causeChain(e));
                    }
                }
            }
        }

    /**
     * a failed build(): close what was started, so nothing keeps running that nobody can close. The factory's close()
     * stops the change notifier and closes the instances; before initialize(), only the instances are closed. Either
     * way the credentials of every spec handed over are erased. Never throws.
     */
    private static void closeAfterFailedBuild(ConfigFactoryInternal configFactory, boolean factoryInitialized, StorageInstances instances,
                                              ConfigLoggingInterface logger)
        {
        try
            {
            if (factoryInitialized)
                { configFactory.close(); }
            }
        catch (Exception e)
            {
            logger.warn("closing the factory after a failed build() failed: "+ContributionLoader.causeChain(e));
            }
        instances.closeAll(logger); // after the factory's close() nothing is left; otherwise closes the instances
        }

    /**
     * the location for a source added as a spec: through a shared instance, or a new one, initialised here.
     * @return the location; null if the source is left out (logged)
     * @throws ConfigException if the provider rejects the spec, for a named conflict, or from the POLICY guard
     */
    private static ConfigStorageLocation locationForSpec(SourceSpec source, StorageInstances instances, Map<String, ConfigStorageProvider> providers,
                                                         Set<String> installedStorageIDs, ConfigFactoryInstanceContext ctx, ConfigLoggingInterface logger)
        {
        String id = source.getInstance().getProviderID();
        String what = LogSafe.text(String.valueOf(source)); // credentials are [REDACTED] by SourceSpec/StorageInstanceSpec
        ConfigStorageProvider provider = providers.get(id);
        if (provider == null)
            {
            if (installedStorageIDs.contains(id))
                {
                logger.info("added source "+what+" not used: storage "+LogSafe.text(id)+" is not active here (disabled, not allowed by"
                        +" STORAGE_TYPE_PRIORITIES, or its test() refused; in test mode, set its BYPASS_TEST feature to use it)");
                ctx.getReportRecorder().instance(id, null, false, false, "added source "+source+": the storage is not active here");
                }
            else
                {
                logger.warn("added source "+what+" not used: no module provides storage "+LogSafe.text(id));
                ctx.getReportRecorder().instance(id, null, false, false, "added source "+source+": no module provides this storage");
                }
            return null;
            }
        PolicyLocationGuard.checkApplicationLocation(ctx.getSettings(), source.getScope(), "added source "+source);
        boolean shared = (instances.find(source.getInstance()) != null);
        StorageInstances.Entry entry = instances.obtain(source.getInstance(), provider, ctx, false);
        if (!shared && !entry.instance.init(ctx))
            {
            logger.warn("added source "+what+" not used: its storage instance "+LogSafe.text(String.valueOf(entry.instance.getInstanceID()))+" refused to start");
            ctx.getReportRecorder().instance(id, entry.instance.getInstanceID(), false, false, "its init() refused");
            instances.remove(entry);
            try
                { entry.instance.close(); }
            catch (RuntimeException e)
                { logger.warn("close() failed for storage instance "+LogSafe.text(String.valueOf(entry.instance.getInstanceID()))); }
            return null;
            }
        if (!shared) // a shared instance is listed once, where it was started
            { ctx.getReportRecorder().instance(id, entry.instance.getInstanceID(), false, true, null); }
        return ConfigStorageLocations.of(source.getScope(), entry.instance, null, source.getHandle());
        }

    /** the formats to use: created ones, minus those listed in DISABLED_MODULE_IDS by format ID and those whose testComponent() refuses. */
    private Map<String, ConfigFormatInterface> findConfigFormats(List<ContributionLoader.Created<ConfigFormatInterface>> created, List<String> disabledIDs,
                                                                 ContributionLoader contributions, ConfigLoggingInterface logger)
        {
        Map<String, ConfigFormatInterface> formats = new HashMap<>();
        for (ContributionLoader.Created<ConfigFormatInterface> c : created)
            {
            String id = c.contribution.getId();
            String refusal = null;
            if ((disabledIDs != null) && disabledIDs.contains(id))
                { refusal = "listed in DISABLED_MODULE_IDS"; }
            else if (!c.instance.testComponent(configFactorySettings, logger))
                { refusal = "its testComponent() refused to run with the current settings"; }
            if (refusal != null)
                {
                logger.debug("config format "+id+" not used: "+refusal);
                contributions.record(c.moduleID, ContributionKind.FORMAT, id, false, refusal);
                continue;
                }
            formats.put(id, c.instance);
            }
        return formats;
        }

    @Override
    public ConfigFactoryBuilder setFeature(ConfigFeature feature, Integer i)
        {
        try
            {
            configFactorySettings.setInteger(feature, i);
            return this;
            }
        catch (IllegalArgumentException iae)
            {
            throw new ConfigException(iae);
            }
        }

    @Override
    @SuppressWarnings("unchecked")
    public <T> ConfigFactoryBuilder setFeature(ConfigFeatureInterface feature, T value)
        {
        try
            {
            if (feature instanceof ConfigFeature)
                {
                ConfigFeature cf = (ConfigFeature) feature;
                if (cf.isBooleanType()) return setFeature(cf, (Boolean) value);
                if (cf.isStringType()) return setFeature(cf, (String) value);
                if (cf.isNumberType()) return setFeature(cf, (Integer) value);
                if (cf.isStringListType()) return setFeature(cf, (List<String>) value);
                // else it's SPECIAL_CLASS
                configFactorySettings.setObject(cf, value);
                return this;
                }

            switch (feature.getValueType())
                {
                case BOOLEAN:
                    configFactorySettings.setBoolean(feature, (Boolean) value);
                    break;
                case STRING:
                    configFactorySettings.setString(feature, (String) value);
                    break;
                case NUMBER:
                    configFactorySettings.setInteger(feature, (Integer) value);
                    break;
                case STRINGLIST:
                    configFactorySettings.setStrings(feature, (List<String>) value);
                    break;
                case SPECIAL_CLASS:
                    configFactorySettings.setObject(feature, value);
                    break;
                }
            return this;
            }
        catch (Exception e)
            {
            throw new ConfigException(e);
            }
        }

    @Override
    public ConfigFactoryBuilder setFeature(String featureName, Object value)
        {
        try
            {
            configFactorySettings.setFeature(featureName, value);
            return this;
            }
        catch (Exception e)
            {
            throw new ConfigException(e);
            }
        }

    @Override
    public ConfigFactoryBuilder setFeature(ConfigFeature feature, Boolean b)
        {
        try
            {
            if (feature == TEST_MODE && Boolean.TRUE.equals(b) && !testModePermitted)
                {
                return this;
                }
            configFactorySettings.setBoolean(feature, b);
            return this;
            }
        catch (IllegalArgumentException iae)
            {
            throw new ConfigException(iae);
            }
        }

    @Override
    public ConfigFactoryBuilder setFeature(ConfigFeature feature, String s)
        {
        try
            {
            configFactorySettings.setString(feature, s);
            return this;
            }
        catch (IllegalArgumentException iae)
            {
            throw new ConfigException(iae);
            }
        }

    @Override
    public ConfigFactoryBuilder setFeature(ConfigFeature feature, List<String> strs)
        {
        try
            {
            configFactorySettings.setStrings(feature, strs);
            return this;
            }
        catch (IllegalArgumentException iae)
            {
            throw new ConfigException(iae);
            }
        }

    @Override
    public ConfigFactoryBuilder setSpecialFeature(ConfigFeature feature, List<Object> param)
            throws ConfigCheckedException
        {
        configFactorySettings.setObject(feature, param);
        return this;
        }

    @Override
    public ConfigFactoryBuilder setSchemas(Map<String, ConfigSchema> schemas)
            throws ConfigCheckedException
        {
        manualSchemas.clear();
        manualSchemas.putAll(schemas);
        return this;
        }

    @Override
    public ConfigFactoryBuilder addSource(SourceSpec source)
        {
        if (source == null)
            { throw new IllegalArgumentException("source is null"); }
        manualSources.add(source);
        return this;
        }

    @Override
    public ConfigFactoryBuilder addSchemaJson(String jsonSchema)
        {
        schemaJsons.add(jsonSchema);
        return this;
        }
}
//___EOF___
