package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;

import java.util.*;

/**
 * loads the descriptors of all {@link ConfigModuleInterface}s the given class loaders see.
 * Runs before a logger exists, so problems are collected for logging later.
 * A module seen through several class loaders counts once (by class name).
 * <p>
 * Internal implementation class.
 */
final class ModuleLoader
{
    /** a module and its descriptor. */
    static final class LoadedModule
    {
        final String                 className;
        final ConfigModuleDescriptor descriptor;
        final Class<?>               moduleClass; // loads the module's own resources (bootstrap schemas); null in tests

        LoadedModule(String className, ConfigModuleDescriptor descriptor)
            {
            this(className, descriptor, null);
            }

        LoadedModule(String className, ConfigModuleDescriptor descriptor, Class<?> moduleClass)
            {
            this.className = className;
            this.descriptor = descriptor;
            this.moduleClass = moduleClass;
            }

        String id() { return descriptor.getModuleID(); }
    }

    private final Map<String, LoadedModule> modules  = new LinkedHashMap<>(); // by class name
    private final List<String>              problems = new ArrayList<>();

    /**
     * load the modules a class loader sees; modules already loaded are skipped.
     *
     * @param classLoader the class loader to search; null is skipped
     * @return the modules newly loaded by this call
     */
    List<LoadedModule> load(ClassLoader classLoader)
        {
        if (classLoader == null)
            { return new ArrayList<>(); }
        return load(ServiceLoader.load(ConfigModuleInterface.class, classLoader).iterator());
        }

    /**
     * load modules from an iterator; errors of the iterator ({@link ServiceConfigurationError}) and of
     * {@code describe()} are collected as problems.
     *
     * @param it the modules
     * @return the modules newly loaded by this call
     */
    List<LoadedModule> load(Iterator<ConfigModuleInterface> it)
        {
        List<LoadedModule> added = new ArrayList<>();
        while (true)
            {
            ConfigModuleInterface module;
            try
                {
                if (!it.hasNext())
                    { break; }
                module = it.next();
                }
            catch (ServiceConfigurationError sce)
                {
                problems.add("mConfig module not loaded: "+LogSafe.text(String.valueOf(sce.getMessage())));
                continue;
                }
            String className = module.getClass().getName();
            if (modules.containsKey(className))
                { continue; }
            try
                {
                ConfigModuleDescriptor descriptor = module.describe();
                if (descriptor == null)
                    {
                    problems.add("mConfig module "+className+" ignored: it returned no descriptor");
                    continue;
                    }
                LoadedModule lm = new LoadedModule(className, descriptor, module.getClass());
                modules.put(className, lm);
                added.add(lm);
                }
            catch (RuntimeException | LinkageError e)
                {
                problems.add("mConfig module "+className+" ignored: its descriptor failed: "+LogSafe.text(String.valueOf(e)));
                }
            }
        return added;
        }

    /** @return all modules loaded so far, in load order */
    List<LoadedModule> getModules()
        {
        return new ArrayList<>(modules.values());
        }

    /** @return the problems collected so far; the list is cleared */
    List<String> drainProblems()
        {
        List<String> copy = new ArrayList<>(problems);
        problems.clear();
        return copy;
        }
}
//___EOF___
