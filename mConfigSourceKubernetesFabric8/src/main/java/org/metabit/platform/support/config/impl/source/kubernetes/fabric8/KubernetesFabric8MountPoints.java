package org.metabit.platform.support.config.impl.source.kubernetes.fabric8;

import org.metabit.platform.support.config.Configuration;
import org.metabit.platform.support.config.interfaces.BootstrapConfigContext;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.source.mounted.MountPoints;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

/**
 * where the ConfigMap or the Secret volumes are mounted: {@code configDirs} or {@code secretsDirs} (comma-separated,
 * as in the native module; before 0.9.0 one directory) in the module's bootstrap configuration; defaults
 * {@code /etc/config} and {@code /etc/secrets} from its schema. Known only after the bootstrap read, so all mount
 * points arrive through {@link #afterBootstrap} (MLIB-183).
 */
final class KubernetesFabric8MountPoints implements MountPoints
{
    /** which volumes. */
    enum Kind { CONFIG_MAPS, SECRETS }

    private final Kind kind;

    KubernetesFabric8MountPoints(Kind kind)
        {
        this.kind = kind;
        }

    /** {@inheritDoc} None: the directories come from the bootstrap configuration. */
    @Override
    public List<Path> fromSettings(FactorySettings settings)
        {
        return Collections.emptyList();
        }

    /** {@inheritDoc} The same restricted read the Fabric8 storage makes. */
    @Override
    public List<Path> afterBootstrap(BootstrapConfigContext bootstrapCtx, FactorySettings settings)
        {
        Configuration config;
        try
            {
            config = KubernetesFabric8Bootstrap.read(bootstrapCtx, settings);
            }
        catch (RuntimeException e)
            {
            return Collections.emptyList();
            }
        String key = (kind == Kind.CONFIG_MAPS) ? KubernetesFabric8Bootstrap.CONFIG_DIRS : KubernetesFabric8Bootstrap.SECRETS_DIRS;
        return KubernetesFabric8Bootstrap.directories(KubernetesFabric8Bootstrap.string(config, key, bootstrapCtx.getLogger()));
        }
}
//___EOF___
