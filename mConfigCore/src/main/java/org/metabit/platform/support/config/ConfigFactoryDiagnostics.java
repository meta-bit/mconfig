package org.metabit.platform.support.config;

/**
 * diagnostics a factory may offer besides {@link ConfigFactory}: for debugging, development and tests, not for
 * regular use. Kept apart from {@code ConfigFactory} on purpose.
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.0
 */
public interface ConfigFactoryDiagnostics
{
    /**
     * @return the factory's decisions about modules and contributions, and its storage order; status
     * {@link ModuleReport.Status#INCOMPLETE} while {@code build()} is still running
     */
    ModuleReport getModuleReport();

    /**
     * the factory's effective mConfig settings (features): values from code, runtime settings and the component file,
     * merged, with defaults for the rest. Read-only; for checking that a setting took effect.
     *
     * @return the settings, read-only
     * @since 0.9.0
     */
    org.metabit.platform.support.config.interfaces.FactorySettings getEffectiveSettings();

    /**
     * the effective settings of any factory.
     *
     * @param factory a factory
     * @return its settings, read-only
     * @throws UnsupportedOperationException if the factory does not offer diagnostics
     * @since 0.9.0
     */
    static org.metabit.platform.support.config.interfaces.FactorySettings settingsOf(ConfigFactory factory)
        {
        if (factory instanceof ConfigFactoryDiagnostics)
            { return ((ConfigFactoryDiagnostics) factory).getEffectiveSettings(); }
        throw new UnsupportedOperationException("this factory does not offer diagnostics: "+((factory == null) ? "null" : factory.getClass().getName()));
        }

    /**
     * the module report of any factory.
     *
     * @param factory a factory
     * @return its report; {@link ModuleReport#notAvailable()} if the factory does not offer diagnostics
     */
    static ModuleReport of(ConfigFactory factory)
        {
        if (factory instanceof ConfigFactoryDiagnostics)
            { return ((ConfigFactoryDiagnostics) factory).getModuleReport(); }
        return ModuleReport.notAvailable();
        }
}
//___EOF___
