package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor.Contribution;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor.ContributionKind;

import java.util.*;

/**
 * contributions of the modules a class loader sees, for the code paths that run without a factory: the static
 * {@code ConfigSchemaFactory.create()}, schema parsing, secret entries created outside a storage, the mapper.
 * <p>
 * No module selection happens here ({@code DISABLED_MODULE_IDS}, capabilities): these paths have no factory settings.
 * A contribution whose supplier fails is skipped silently, as these paths have no logger either; the factory's own
 * discovery in {@code build()} reports the same failure.
 * <p>
 * Not cached, as the {@code ServiceLoader} lookups it replaces weren't: a cache keyed by class loader would keep the
 * class loader alive through the suppliers.
 * <p>
 * Internal implementation class (MLIB-169).
 */
public final class ModuleContributions
{
    private ModuleContributions() { }

    /**
     * create all contributions of one kind.
     *
     * @param kind        the kind of contribution
     * @param type        the contribution's interface
     * @param classLoader the class loader whose modules to use; null means core's own class loader. The thread's
     *                    context class loader is searched too.
     * @param <T>         the contribution's interface
     * @return the created contributions, in module load order; one per class
     */
    public static <T> List<T> createAll(ContributionKind kind, Class<T> type, ClassLoader classLoader)
        {
        ModuleLoader loader = new ModuleLoader();
        loader.load((classLoader != null) ? classLoader : ModuleContributions.class.getClassLoader());
        loader.load(Thread.currentThread().getContextClassLoader());
        List<T> result = new ArrayList<>();
        Set<Class<?>> seen = new HashSet<>();
        for (ModuleLoader.LoadedModule m : loader.getModules())
            {
            for (Contribution<?> c : m.descriptor.getContributions(kind))
                {
                Object created;
                try
                    { created = c.getSupplier().get(); }
                catch (RuntimeException | LinkageError e)
                    { continue; }
                // by the class doing the work: unmigrated storages all share the wrapper class (MLIB-170 bridge)
                if (type.isInstance(created) && seen.add(ContributionLoader.implementationClass(created)))
                    { result.add(type.cast(created)); }
                }
            }
        return result;
        }
}
//___EOF___
