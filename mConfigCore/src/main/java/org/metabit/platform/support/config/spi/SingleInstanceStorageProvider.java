package org.metabit.platform.support.config.spi;

import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.StorageInstanceSpec;
import org.metabit.platform.support.config.interfaces.BootstrapConfigContext;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageProvider;
import org.metabit.platform.support.config.interfaces.FactorySettings;

import java.util.Collections;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Supplier;

/**
 * a provider for storages with exactly one instance per factory and no instance parameters: the environment, the
 * class path, the in-memory layers. Saves such a module a provider class of its own; in its descriptor:
 * {@code .storage("envvar", StorageCategory.DEPLOYMENT, ()->new SingleInstanceStorageProvider("envvar", "environment variables", EnvVarConfigStorage::new))}.
 * <p>
 * A source added for such a storage ({@code addSource(SourceSpec)}) without parameters reads through the one
 * instance; with parameters or an instance name, {@code build()} fails.
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.0
 */
public final class SingleInstanceStorageProvider implements ConfigStorageProvider
{
    private final String                                            id;
    private final String                                            name;
    private final BiPredicate<FactorySettings, ConfigLoggingInterface> test;
    private final Supplier<? extends ConfigStorageInstance>         instances;

    /**
     * a provider that is always active.
     *
     * @param id        the storage ID, as declared in the descriptor
     * @param name      a name for humans
     * @param instances creates the instance; called once per factory
     */
    public SingleInstanceStorageProvider(String id, String name, Supplier<? extends ConfigStorageInstance> instances)
        {
        this(id, name, (settings, logger)->true, instances);
        }

    /**
     * @param id        the storage ID, as declared in the descriptor
     * @param name      a name for humans
     * @param test      may the storage run with these settings ({@link ConfigStorageProvider#test})
     * @param instances creates the instance; called once per factory, only if {@code test} accepted
     */
    public SingleInstanceStorageProvider(String id, String name, BiPredicate<FactorySettings, ConfigLoggingInterface> test,
                                         Supplier<? extends ConfigStorageInstance> instances)
        {
        if ((id == null) || (test == null) || (instances == null))
            { throw new IllegalArgumentException("storage ID, test and instance supplier are required"); }
        this.id = id;
        this.name = (name != null) ? name : id;
        this.test = test;
        this.instances = instances;
        }

    @Override
    public String getStorageID() { return id; }

    @Override
    public String getStorageName() { return name; }

    @Override
    public boolean test(FactorySettings settings, ConfigLoggingInterface logger) { return test.test(settings, logger); }

    @Override
    public List<StorageInstanceSpec> defaultInstances(BootstrapConfigContext bootstrapCtx)
        { return Collections.singletonList(StorageInstanceSpec.builder(id).build()); }

    /** {@inheritDoc} Only the default instance: these storages take no parameters. */
    @Override
    public ConfigStorageInstance createInstance(StorageInstanceSpec spec, ConfigFactoryContext ctx)
        {
        if (!spec.getParameters().isEmpty() || spec.getInstanceName().isPresent())
            { throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID, "storage "+id+" takes no instance parameters"); }
        return instances.get();
        }
}
//___EOF___
