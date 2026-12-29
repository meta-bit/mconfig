package org.metabit.platform.support.config.interfaces;

import org.metabit.platform.support.config.ConfigEventList;
import org.metabit.platform.support.config.ConfigLocation;
import org.metabit.platform.support.config.schema.repository.ConfigSchemaRepository;

import java.util.Map;

/**
 * what a factory hands to the contributions of modules (storages, formats, factory hooks, schema providers,
 * schemas): its settings, its logger, the formats it uses, the class loader, the schema repository, and a way to
 * report changed locations.
 * <p>
 * One per factory. Module code must not keep it beyond the factory's life.
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.0, replacing the internal {@code impl.ConfigFactoryInstanceContext} in SPI signatures (MLIB-93 phase B)
 */
public interface ConfigFactoryContext
{
    /** @return the factory's settings, read-only */
    FactorySettings getSettings();

    /** @return the factory's logger */
    ConfigLoggingInterface getLogger();

    /** @return the formats this factory uses, by format ID; for reading only, do not modify */
    Map<String, ConfigFormatInterface> getConfigFormats();

    /** @return the class loader the factory loads resources and modules with */
    ClassLoader getClassLoader();

    /** @return the factory's schema repository */
    ConfigSchemaRepository getSchemaRepository();

    /**
     * the factory's event list. Record events through {@code spi.EventRecorder}, which applies
     * {@code EVENTS_DETAIL_LEVEL}, rather than adding to it directly.
     *
     * @return the factory's events; null before the factory exists
     */
    ConfigEventList getEvents();

    /**
     * report that the data at a location has changed, so the configurations reading it update and notify their
     * subscribers.
     *
     * @param changedLocation the location whose data changed
     */
    void notifyLocationChanged(ConfigLocation changedLocation);

    /**
     * the publisher through which a module publishes facts (see {@link ConfigFactsPublisher}).
     *
     * @param moduleID the module's ID, as in its descriptor
     * @return the module's publisher
     * @throws UnsupportedOperationException if this context takes no facts (contexts of tools)
     * @since 0.9.2
     */
    default ConfigFactsPublisher getFactsPublisher(String moduleID)
        {
        throw new UnsupportedOperationException("this context takes no facts");
        }

    /**
     * the factory's facts, read-only: what mConfig found out or was told about its environment (operating system,
     * host, user, and what modules published). Modules read the facts here instead of the deprecated fact-like
     * settings ({@code CURRENT_PLATFORM_OS}, {@code HOSTNAME}, {@code CURRENT_USER_ID}). During start-up a fact may
     * still change as modules publish; they are final once the factory is built.
     *
     * @return the facts; empty for contexts without any (contexts of tools)
     * @since 0.9.2
     */
    default org.metabit.platform.support.config.ConfigFacts getFacts()
        {
        return org.metabit.platform.support.config.ConfigFacts.empty();
        }
}
//___EOF___
