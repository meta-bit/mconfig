package org.metabit.platform.support.config.source.mounted;

import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.impl.source.filesystem.FileConfigStorage;
import org.metabit.platform.support.config.interfaces.BootstrapConfigContext;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigEventBuilder;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.spi.EventRecorder;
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
    /**
     * detail code of the {@code IGNORED} event for a file in a mount that no format claims (a plain ConfigMap key)
     * @since 0.9.2
     */
    public static final String DETAIL_PLAIN_KEY_IGNORED = "MOUNTED_KEY_IGNORED";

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
            ConfigStorageLocation location = ConfigStorageLocations.of(scope, this, null, path);
            result.add(location);
            reportPlainKeys(ctx, location, path);
            }
        return Collections.unmodifiableList(result);
        }

    /**
     * in a mount every file is a key the deployment put there on purpose, so one that is not read is reported: a
     * WARNING and an {@code IGNORED} event (detail code {@value #DETAIL_PLAIN_KEY_IGNORED}), once per file, when the
     * mount is added. A file is read if a format claims its name ({@code network.properties}); a plain key
     * ({@code log_level}) is not. The kubelet's own entries ({@code ..data}, {@code ..<timestamp>}) and directories
     * are passed over. Ordinary configuration directories stay quiet about such files; this is the mounts' rule only.
     */
    private void reportPlainKeys(ConfigFactoryContext ctx, ConfigStorageLocation location, Path directory)
        {
        if (ctx == null)
            { return; }
        List<String> names = new ArrayList<>();
        try (java.nio.file.DirectoryStream<Path> entries = Files.newDirectoryStream(directory))
            {
            for (Path entry : entries)
                {
                String name = entry.getFileName().toString();
                if (!name.startsWith("..") && Files.isRegularFile(entry) && !isConfigurationFileName(name))
                    { names.add(name); }
                }
            }
        catch (java.io.IOException|java.nio.file.DirectoryIteratorException|SecurityException e)
            {
            // reading the mount reports its own problems; this check only adds a hint
            if (ctx.getLogger() != null)
                { ctx.getLogger().debug(storageID+": could not list "+LogSafe.text(directory)+" for plain keys: "+LogSafe.text(e.getMessage())); }
            return;
            }
        Collections.sort(names);
        for (String name : names)
            {
            String message = storageID+": key "+LogSafe.text(name)+" in mounted directory "+LogSafe.text(directory)
                    +" is not read: no installed format claims its name, so it is neither a configuration nor an entry of one";
            String hint = "Put the value into a key named like a configuration file (network.properties holding "
                    +LogSafe.text(name)+"=...), or read the ConfigMap through the API, where plain keys become entries.";
            if (ctx.getLogger() != null)
                { ctx.getLogger().warn(message+". "+hint); }
            EventRecorder.record(ConfigEventBuilder.create()
                    .severity(ConfigEvent.Severity.WARNING)
                    .domain(ConfigEvent.Domain.DISCOVERY)
                    .kind(ConfigEvent.Kind.IGNORED)
                    .detailCode(DETAIL_PLAIN_KEY_IGNORED)
                    .message(message)
                    .location(location)
                    .scope(scope)
                    .attributes(Collections.singletonMap("resource", directory.resolve(name).toString()))
                    .remediation(ConfigEvent.Remediation.RENAME_EXTENSION)
                    .remediationMessage(hint)
                    .build(), ctx);
            }
        }
}
//___EOF___
