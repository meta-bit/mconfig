package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.Configuration;
import org.metabit.platform.support.config.interfaces.BootstrapConfigContext;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;

import java.util.EnumSet;

/**
 * the context {@code ConfigStorageProvider.defaultInstances()} gets in 0.9.0: a logger, but no reads. When default
 * instances are chosen, no storage runs yet that could serve a read; bootstrap reads at that point come with the
 * bring-up order in 0.9.3 (MLIB-170, decision A of 2026-12-01). Until then, providers return their default instances
 * unconditionally and read their bootstrap configuration in {@code postInit()}.
 */
final class NoReadsBootstrapContext implements BootstrapConfigContext
{
    private final ConfigLoggingInterface logger;
    private final String                 providerID;

    NoReadsBootstrapContext(ConfigLoggingInterface logger, String providerID)
        {
        this.logger = logger;
        this.providerID = providerID;
        }

    /** @throws ConfigException always (FACTORY_INIT_FAILED) */
    @Override
    public Configuration getRestrictedConfig(String configName, EnumSet<ConfigScope> scopes)
        {
        throw new ConfigException(ConfigException.ConfigExceptionReason.FACTORY_INIT_FAILED,
                "storage "+providerID+": no configuration can be read while default instances are chosen (supported from mConfig 0.9.3);"
                +" read the bootstrap configuration in postInit() instead");
        }

    @Override
    public ConfigLoggingInterface getLogger() { return logger; }
}
//___EOF___
