package org.metabit.platform.support.config.interfaces;

/**
 * Entry point of an mConfig <b>module</b>: a JAR that plugs into mConfig (a storage, a format, a logger, ...).
 * <p>
 * A module announces itself by returning its {@link ConfigModuleDescriptor}: its ID, the capabilities it takes,
 * the features (mConfig settings) it defines, and its contributions: storages, formats, loggers, factory hooks,
 * schema providers and factories, secrets providers. The factory builder loads all modules through
 * {@link java.util.ServiceLoader} at the start of {@code build()}, checks the descriptors and registers the
 * features, before runtime settings and the component's {@code mconfig.properties} are applied. So a module feature
 * set there is recognised and its setting level checked, whether or not the module's classes have been loaded yet.
 * <p>
 * Register the implementation in
 * {@code META-INF/services/org.metabit.platform.support.config.interfaces.ConfigModuleInterface} and, for the
 * module path, with {@code provides org.metabit.platform.support.config.interfaces.ConfigModuleInterface with ...}
 * in {@code module-info.java}. An implementation needs a public no-argument constructor.
 * <p>
 * Since 0.9.0 this is the only service mConfig reads: per-kind service files (for {@code ConfigStorageInterface},
 * {@code ConfigFormatInterface}, ...) are not read any more, and a JAR that has only those gets a warning.
 * Terms as in the glossary (documentation, 4.6).
 *
 * @since 0.9.0
 */
public interface ConfigModuleInterface
{
    /**
     * describe this module.
     * <p>
     * Passive: no I/O, no side effects, no dependency on factory state. May be called more than once,
     * also by several factories.
     *
     * @return the module descriptor; not null
     */
    ConfigModuleDescriptor describe();
}
//___EOF___
