package org.metabit.platform.support.config.source.mounted;

import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.impl.source.filesystem.FileConfigStorage;
import org.metabit.platform.support.config.interfaces.BootstrapConfigContext;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.spi.LogSafe;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * a file storage with an identity of its own, for configuration directories a deployment mounts into the container
 * (Kubernetes ConfigMap volumes). It reads and watches files like {@link FileConfigStorage}, through the format
 * modules, but not the operating system's configuration directories: its locations are the mount points the owning
 * module names ({@link MountPoints}), those that exist as directories, in one scope. So the mounts rank by this
 * storage's own category (e.g. {@code DEPLOYMENT}), not as {@code files} ({@code LOCAL}) (MLIB-169).
 * <p>
 * Secret volumes are read by {@link SecretDirectoryStorage} instead: one file per key, secret by source (MLIB-180).
 * Moved here from {@code mConfigSourceFilesystem} in 0.9.0. Stability: evolving; used by platform modules.
 */
public class MountedDirectoryStorage extends FileConfigStorage
{
    private final String      storageID;
    private final ConfigScope scope;
    private final MountPoints mountPoints;

    private ConfigFactoryContext        factoryCtx;
    private FactorySettings             settings;
    private Set<Path>                   used              = new HashSet<>();
    private List<ConfigStorageLocation> mountLocations    = Collections.emptyList();
    private List<ConfigStorageLocation> postInitLocations = Collections.emptyList();

    /**
     * @param storageID   the storage ID, e.g. {@code kubernetes-mounts}
     * @param scope       the scope of the mount locations, e.g. {@code SESSION}
     * @param mountPoints where the mounts are
     */
    public MountedDirectoryStorage(String storageID, ConfigScope scope, MountPoints mountPoints)
        {
        this.storageID = storageID;
        this.scope = scope;
        this.mountPoints = mountPoints;
        }

    @Override
    public String getProviderID() { return storageID; }

    @Override
    protected boolean registersStandardSearchLocations()
        {
        return false;
        }

    @Override
    public boolean init(ConfigFactoryContext ctx)
        {
        if (!super.init(ctx))
            { return false; }
        this.factoryCtx = ctx;
        this.settings = ctx.getSettings();
        this.mountLocations = locationsFor(mountPoints.fromSettings(settings));
        return true;
        }

    /** {@inheritDoc} The mount points from the settings that exist as directories. */
    @Override
    public List<ConfigStorageLocation> getDefaultLocations()
        {
        return mountLocations;
        }

    @Override
    public void postInit(BootstrapConfigContext bootstrapCtx)
        {
        super.postInit(bootstrapCtx);
        if (bootstrapCtx != null)
            { this.postInitLocations = locationsFor(mountPoints.afterBootstrap(bootstrapCtx, settings)); }
        }

    /** {@inheritDoc} Mount points the bootstrap configuration added, not already in use. */
    @Override
    public List<ConfigStorageLocation> getPostInitLocations()
        {
        return postInitLocations;
        }

    /**
     * no hot-reload for mount points missing at start: in a container they exist before the program starts.
     */
    private List<ConfigStorageLocation> locationsFor(List<Path> paths)
        {
        ConfigFactoryContext ctx = factoryCtx;
        if (paths == null)
            { return Collections.emptyList(); }
        List<ConfigStorageLocation> result = new ArrayList<>();
        for (Path path : paths)
            {
            if ((path == null) || !Files.isDirectory(path) || !used.add(path))
                { continue; }
            if ((ctx != null) && (ctx.getLogger() != null))
                { ctx.getLogger().info(storageID+": adding mounted directory "+LogSafe.text(path)+" to the search list"); }
            result.add(ConfigStorageLocations.of(scope, this, null, path));
            }
        return Collections.unmodifiableList(result);
        }
}
//___EOF___
