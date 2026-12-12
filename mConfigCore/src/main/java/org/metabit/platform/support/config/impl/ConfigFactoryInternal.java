package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigFactory;

/**
 * Internal side of a config factory implementation: the methods core needs to select, start and maintain a factory.
 * <p>
 * Extends the public {@link ConfigFactory}, not the other way round, so these methods are not part of the public
 * API (MLIB-133). Factory implementations are found through {@link java.util.ServiceLoader} with this type.
 *
 * @author jwilkes
 * @version $Id: $Id
 * @since 0.9.0 as a subtype of {@link ConfigFactory}; before, {@link ConfigFactory} extended it
 */
public interface ConfigFactoryInternal extends ConfigFactory
{
    /**
     * self-evaluate whether and how well this factory implementation can fulfil the requirements.
     *
     * @param configFactorySettings the settings
     * @return negative if it cannot do the job at all, 0 if it is barely possible; positive values indicate how many
     * additional "good" points it can make
     */
    int evaluateRequirements(ConfigFactorySettings configFactorySettings);

    /**
     * initialise the factory with its instance context.
     *
     * @param ctx internal context
     * @return true on success
     */
    boolean initialize(ConfigFactoryInstanceContext ctx);

    /**
     * a configuration of this factory has been closed.
     *
     * @param sanitizedConfigName name of the closed configuration
     */
    void notifyConfigurationClosed(String sanitizedConfigName);
}
//___EOF___
