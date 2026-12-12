package org.metabit.platform.support.config.source.mounted;

import org.metabit.platform.support.config.interfaces.BootstrapConfigContext;
import org.metabit.platform.support.config.interfaces.FactorySettings;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

/**
 * the mount points of one deployment platform, as its module configures them; for {@link MountedDirectoryStorage}
 * and {@link SecretDirectoryStorage}. Stability: evolving.
 *
 * @since 0.9.0
 */
public interface MountPoints
{
    /**
     * @param settings the factory's settings
     * @return the mount points known from the settings (or the platform's defaults)
     */
    List<Path> fromSettings(FactorySettings settings);

    /**
     * mount points the module's bootstrap configuration adds or changes; read in postInit().
     *
     * @param bootstrapCtx the restricted view for bootstrap configuration
     * @param settings     the factory's settings
     * @return further mount points; empty if none
     */
    default List<Path> afterBootstrap(BootstrapConfigContext bootstrapCtx, FactorySettings settings) { return Collections.emptyList(); }
}
//___EOF___
