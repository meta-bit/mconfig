package org.metabit.platform.support.config.test;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.impl.ModuleContributions;
import org.metabit.platform.support.config.impl.logging.ConsoleLogging;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests discovery of ConsoleLogging: since 0.9.0 through core's module descriptor, not a per-kind service file.
 */
public class ConsoleLoggingDiscoveryTest
{
    @Test
    public void testConsoleLoggingIsDiscovered()
        {
        List<ConfigLoggingInterface> loggers = ModuleContributions.createAll(ConfigModuleDescriptor.ContributionKind.LOGGER, ConfigLoggingInterface.class, null);

        Optional<ConfigLoggingInterface> console = loggers.stream()
                .filter(logger->"console".equals(logger.getServiceModuleName()))
                .findFirst();

        assertTrue(console.isPresent(), "ConsoleLogging should be contributed by core's module");
        assertInstanceOf(ConsoleLogging.class, console.get());
        }
}
//___EOF___
