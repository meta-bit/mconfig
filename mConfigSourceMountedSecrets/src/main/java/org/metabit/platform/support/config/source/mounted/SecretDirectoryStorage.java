package org.metabit.platform.support.config.source.mounted;

import org.metabit.platform.support.config.ConfigDiscoveryInfo;
import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.impl.source.mounted.SecretDirectoryLayer;
import org.metabit.platform.support.config.interfaces.*;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.spi.ConfigEventBuilder;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.spi.EventRecorder;
import org.metabit.platform.support.config.spi.LogSafe;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

/**
 * a storage for secret directories a platform mounts into the container (Kubernetes Secret volumes, MLIB-180), or
 * the application declares (Docker/Compose and Podman secrets, systemd credentials; MLIB-204).
 * <p>
 * Layout: {@code <mount>/<config>/<key>}, one file per key. The path below the configuration's directory is the key,
 * unchanged: directory levels become {@code /} levels, dots stay literal ({@code db.password} and {@code db/password}
 * are different keys). Each file is one secret entry, its bytes unchanged; the text view drops one trailing line end.
 * No format parsing. A flat mount point ({@link MountPoint#isFlat()}) is bound to one configuration and read as
 * {@code <mount>/<key>}; with a file-name prefix only the files starting with it, the prefix removed from the key.
 * <p>
 * A declared mount point that is missing or unreadable at start gives a WARNING and a {@code SOURCE_UNAVAILABLE}
 * event ({@code MOUNTED_SECRETS_DIRECTORY_MISSING}) and is not used; a missing platform default is skipped silently.
 * <p>
 * Reading rules (content and layout are outside data): entries are traversed sorted by name; names starting with
 * {@code ..} (kubelet internals such as {@code ..data}) are skipped, other dot names are read
 * ({@code .dockerconfigjson}); links are followed only if they stay inside the mount; only regular files are read;
 * a value larger than {@link MountedSecretsFeatures#MAX_VALUE_SIZE} (at most 1 MiB) is refused, checked while
 * reading. Refusals give a WARNING naming the file, never the content, and a {@code SOURCE_UNAVAILABLE} event.
 * <p>
 * Read-only. Values are wiped when the factory closes. A rotated Secret is seen at the next change check (since
 * 0.9.1; see {@link #hasChangedSincePreviousCheck}). Stability: evolving; used by platform modules.
 *
 * @since 0.9.0
 */
public class SecretDirectoryStorage implements ConfigStorageInstance
{
    /** guard against link cycles and absurd nesting. */
    static final int MAX_DEPTH = 16;

    private final String      storageID;
    private final ConfigScope scope;
    private final MountPoints mountPoints;

    private ConfigFactoryContext        ctx;
    private ConfigLoggingInterface      logger;
    private FactorySettings             settings;
    private long                        maxValueSize = MountedSecretsFeatures.MAX_VALUE_SIZE_CEILING;
    private final Set<MountPoint>       used              = new HashSet<>();
    private List<ConfigStorageLocation> mountLocations    = Collections.emptyList();
    private List<ConfigStorageLocation> postInitLocations = Collections.emptyList();
    private final List<SecretDirectoryLayer> layers = Collections.synchronizedList(new ArrayList<>());
    // per layer handle (configuration directory, or the handle of a flat mount point): what it looked like when
    // read, for the change check (since 0.9.1)
    private final Map<Object, String>   fingerprints = new java.util.concurrent.ConcurrentHashMap<>();
    // flat mount points by the String handle of their location (since 0.9.2); the string is what location strings show
    private final Map<String, MountPoint> flatMounts = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * @param storageID   the storage ID, e.g. {@code kubernetes-secret-mounts}
     * @param scope       the scope of the mount locations, e.g. {@code SESSION}
     * @param mountPoints where the secret volumes are mounted
     */
    public SecretDirectoryStorage(String storageID, ConfigScope scope, MountPoints mountPoints)
        {
        this.storageID = storageID;
        this.scope = scope;
        this.mountPoints = mountPoints;
        }

    @Override public String getProviderID() { return storageID; }

    @Override public String getInstanceID() { return storageID; }

    @Override
    public boolean init(ConfigFactoryContext ctx)
        {
        this.ctx = ctx;
        this.logger = ctx.getLogger();
        this.settings = ctx.getSettings();
        this.maxValueSize = effectiveMaxValueSize(settings.getInteger(MountedSecretsFeatures.MAX_VALUE_SIZE), logger);
        this.mountLocations = locationsFor(mountPoints.mountPointsFromSettings(settings, logger));
        return true;
        }

    /**
     * the limit to apply: the setting, but never above the fixed 1 MiB ceiling, not even from code (MLIB-180).
     */
    static long effectiveMaxValueSize(Integer configured, ConfigLoggingInterface logger)
        {
        long ceiling = MountedSecretsFeatures.MAX_VALUE_SIZE_CEILING;
        if (configured == null)
            { return ceiling; }
        if (configured > ceiling)
            {
            if (logger != null)
                { logger.warn(MountedSecretsFeatures.MAX_VALUE_SIZE.name()+" = "+configured+" ignored: it may only lower the limit of "+ceiling+" bytes"); }
            return ceiling;
            }
        return Math.max(0, configured);
        }

    @Override
    public List<ConfigStorageLocation> getDefaultLocations() { return mountLocations; }

    @Override
    public void postInit(BootstrapConfigContext bootstrapCtx)
        {
        if (bootstrapCtx != null)
            { this.postInitLocations = locationsFor(mountPoints.mountPointsAfterBootstrap(bootstrapCtx, settings)); }
        }

    @Override
    public List<ConfigStorageLocation> getPostInitLocations() { return postInitLocations; }

    private List<ConfigStorageLocation> locationsFor(List<MountPoint> mounts)
        {
        if (mounts == null)
            { return Collections.emptyList(); }
        List<ConfigStorageLocation> result = new ArrayList<>();
        for (MountPoint mp : mounts)
            {
            if (mp == null)
                { continue; }
            ConfigScope locationScope = (mp.getScope() != null) ? mp.getScope() : scope;
            Path dir = mp.getDirectory();
            // a flat mount point's handle is a String: location strings show it, and the URI comes from this storage
            Object handle = mp.isFlat() ? mp.toString() : dir;
            if (!Files.isDirectory(dir) || (mp.isDeclared() && !Files.isReadable(dir)))
                {
                // platforms create these directories before the process starts: no hot-reload for missing ones
                if (mp.isDeclared())
                    {
                    refuse(ConfigStorageLocations.of(locationScope, this, null, handle), null, handle, MountedSecretsFeatures.DIRECTORY_MISSING,
                            "is declared in "+MountedSecretsFeatures.DIRECTORIES.name()+" but missing or not a readable directory; not used");
                    }
                continue;
                }
            if (!used.add(mp))
                {
                // same directory, configuration and prefix: one location only, whatever scope the other entry names
                if (mp.isDeclared() && (logger != null))
                    { logger.warn(storageID+": "+LogSafe.text(handle)+" is declared more than once; only the first entry is used"); }
                continue;
                }
            if (logger != null)
                { logger.info(storageID+": adding mounted secret directory "+LogSafe.text(handle)+" to the search list"); }
            if (mp.isFlat())
                { flatMounts.put(mp.toString(), mp); } // the handle
            result.add(ConfigStorageLocations.of(locationScope, this, null, handle));
            }
        return Collections.unmodifiableList(result);
        }

    /** @return the flat mount point of a location handle, or null */
    private MountPoint flatMount(Object handle)
        {
        return (handle instanceof String) ? flatMounts.get(handle) : null;
        }

    // ---- reading ---------------------------------------------------------------------------------------------------

    @Override
    public void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation location, LayeredConfigurationInterface layeredCfg)
        {
        Object handle = location.getHandle();
        MountPoint flat = flatMount(handle);
        Path mount;
        Path configDir;
        Object layerHandle;
        String namePrefix = null;
        if (flat != null)
            {
            if (!flat.getBoundConfig().equals(sanitizedConfigName))
                { return; }
            mount = flat.getDirectory();
            configDir = mount; // flat: the files are the keys
            layerHandle = handle;
            namePrefix = flat.getNamePrefix();
            }
        else if (handle instanceof Path)
            {
            mount = (Path) handle;
            configDir = mount.resolve(sanitizedConfigName);
            layerHandle = configDir;
            }
        else
            { return; }
        if (!Files.isDirectory(configDir))
            { return; }
        Path realMount;
        try
            { realMount = mount.toRealPath(); }
        catch (IOException e)
            {
            refuse(location, layeredCfg, mount, "MOUNTED_SECRETS_UNREADABLE", "cannot be resolved; skipped");
            return;
            }
        ConfigStorageLocation layerLocation = location.child(null, layerHandle);
        fingerprints.put(layerHandle, fingerprint(configDir, namePrefix)); // before reading: a change meanwhile is seen at the next check
        SortedMap<String, byte[]> data = new TreeMap<>();
        readDirectory(realMount, configDir, "", 0, new HashSet<>(), data, layerLocation, layeredCfg, namePrefix);
        if (data.isEmpty())
            { return; }
        SecretDirectoryLayer layer = new SecretDirectoryLayer(layerLocation, data);
        layers.add(layer);
        layeredCfg.add(layer, location);
        }

    /**
     * @param prefix     the key prefix of this directory level ("" at the top)
     * @param namePrefix at the top level only: read just the files starting with it, removed from the key; null for all
     */
    private void readDirectory(Path realMount, Path dir, String prefix, int depth, Set<Path> visited,
                               SortedMap<String, byte[]> data, ConfigStorageLocation location, LayeredConfigurationInterface cfg,
                               String namePrefix)
        {
        Path realDir;
        try
            { realDir = dir.toRealPath(); }
        catch (IOException e)
            {
            refuse(location, cfg, dir, "MOUNTED_SECRETS_UNREADABLE", "cannot be read; skipped");
            return;
            }
        if ((depth > MAX_DEPTH) || !visited.add(realDir))
            {
            refuse(location, cfg, dir, "MOUNTED_SECRETS_LINK_CYCLE", "nested too deep or in a link cycle; skipped");
            return;
            }
        List<Path> entries;
        try (Stream<Path> listing = Files.list(dir))
            {
            entries = new ArrayList<>();
            listing.forEach(entries::add);
            }
        catch (IOException e)
            {
            refuse(location, cfg, dir, "MOUNTED_SECRETS_UNREADABLE", "cannot be listed; skipped");
            return;
            }
        // sorted by code point: Files.list has no defined order; listings, events and logs stay reproducible
        entries.sort(Comparator.comparing(p->p.getFileName().toString()));
        for (Path entry : entries)
            {
            String name = entry.getFileName().toString();
            if (name.startsWith(".."))
                { continue; } // kubelet internals: ..data, ..<timestamp>, ..data_tmp
            if ((namePrefix != null) && !matchesNamePrefix(name, namePrefix))
                { continue; } // belongs to another configuration in the same flat directory: not ours to report
            if (LogSafe.containsUnsafeCharacters(name))
                {
                refuse(location, cfg, entry, "MOUNTED_SECRETS_UNSAFE_NAME", "has control characters in its name; skipped");
                continue;
                }
            String keyName = (namePrefix != null) ? name.substring(namePrefix.length()) : name;
            String key = prefix.isEmpty() ? keyName : prefix+"/"+keyName;
            Path real;
            try
                { real = entry.toRealPath(); }
            catch (IOException e)
                {
                refuse(location, cfg, entry, "MOUNTED_SECRETS_UNREADABLE", "cannot be resolved (a broken link?); skipped");
                continue;
                }
            if (!real.startsWith(realMount))
                {
                refuse(location, cfg, entry, "MOUNTED_SECRETS_LINK_OUTSIDE_MOUNT", "is a link leading outside the mount; not followed");
                continue;
                }
            if (Files.isDirectory(real))
                {
                readDirectory(realMount, entry, key, depth+1, visited, data, location, cfg, null);
                continue;
                }
            if (!Files.isRegularFile(real))
                {
                refuse(location, cfg, entry, "MOUNTED_SECRETS_NOT_REGULAR_FILE", "is not a regular file (a FIFO, socket or device); skipped");
                continue;
                }
            byte[] value = readBounded(real, location, cfg, entry);
            if (value != null)
                { data.put(key, value); }
            }
        }

    /** @return the content, or null if refused (reported) */
    private byte[] readBounded(Path real, ConfigStorageLocation location, LayeredConfigurationInterface cfg, Path shownAs)
        {
        byte[] bytes;
        try (InputStream in = Files.newInputStream(real))
            {
            // never trust Files.size(): the file can grow, virtual filesystems report 0
            bytes = in.readNBytes((int) Math.min(Integer.MAX_VALUE-8, maxValueSize+1));
            }
        catch (IOException | SecurityException e)
            {
            refuse(location, cfg, shownAs, "MOUNTED_SECRETS_UNREADABLE", "cannot be read; skipped");
            return null;
            }
        if (bytes.length > maxValueSize)
            {
            Arrays.fill(bytes, (byte) 0);
            refuse(location, cfg, shownAs, "MOUNTED_SECRETS_VALUE_TOO_LARGE",
                    "is larger than "+MountedSecretsFeatures.MAX_VALUE_SIZE.name()+" ("+maxValueSize+" bytes); refused");
            return null;
            }
        return bytes;
        }

    /** a name of the flat directory that belongs to the prefix: starts with it, and is longer (the key is not empty) */
    static boolean matchesNamePrefix(String name, String namePrefix)
        {
        return name.startsWith(namePrefix) && (name.length() > namePrefix.length());
        }

    /** WARNING and event naming the file, never its content. */
    private void refuse(ConfigStorageLocation location, LayeredConfigurationInterface cfg, Object path, String detailCode, String reason)
        {
        String message = storageID+": \""+LogSafe.text(path)+"\" "+reason;
        if (logger != null)
            { logger.warn(message); }
        if (ctx == null)
            { return; }
        ConfigEvent event = ConfigEventBuilder.create()
                .severity(ConfigEvent.Severity.WARNING)
                .domain(ConfigEvent.Domain.DISCOVERY)
                .kind(ConfigEvent.Kind.SOURCE_UNAVAILABLE)
                .detailCode(detailCode)
                .message(message)
                .configName((cfg == null) ? null : cfg.getConfigName())
                .location(location)
                .scope(location.getScope())
                .remediation(ConfigEvent.Remediation.NONE)
                .build();
        if (cfg != null)
            { EventRecorder.record(event, cfg, ctx); }
        else
            { EventRecorder.record(event, ctx); }
        }

    // ---- the rest of the SPI ---------------------------------------------------------------------------------------

    /** read-only: no new layers. */
    @Override
    public ConfigLayerInterface createConfigurationLayer(String sanitizedConfigName, ConfigStorageLocation location, ConfigSchema schema, LayeredConfigurationInterface layeredCfg)
        {
        return null;
        }

    @Override
    public Set<ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location)
        {
        MountPoint flat = flatMount(location.getHandle());
        if (flat != null)
            { return listFlat(flat, location); }
        if (!(location.getHandle() instanceof Path))
            { return Collections.emptySet(); }
        Path mount = (Path) location.getHandle();
        Set<ConfigDiscoveryInfo> result = new LinkedHashSet<>();
        try (Stream<Path> listing = Files.list(mount))
            {
            listing.filter(Files::isDirectory)
                   .map(p->p.getFileName().toString())
                   .filter(n->!n.startsWith("..") && !LogSafe.containsUnsafeCharacters(n))
                   .sorted()
                   .forEach(n->result.add(new ConfigDiscoveryInfo(n, location.getScope(), mount.resolve(n).toUri(), null, false)));
            }
        catch (IOException | SecurityException e)
            {
            // an unreadable mount lists nothing; reading it reports the problem
            }
        return result;
        }

    /** the bound configuration, if the flat directory has at least one file for it */
    private static Set<ConfigDiscoveryInfo> listFlat(MountPoint flat, ConfigStorageLocation location)
        {
        Path dir = flat.getDirectory();
        String namePrefix = flat.getNamePrefix();
        try (Stream<Path> listing = Files.list(dir))
            {
            boolean any = listing.map(p->p.getFileName().toString())
                                 .anyMatch(n->!n.startsWith("..") && ((namePrefix == null) || matchesNamePrefix(n, namePrefix)));
            if (any)
                { return Collections.singleton(new ConfigDiscoveryInfo(flat.getBoundConfig(), location.getScope(), dir.toUri(), null, false)); }
            }
        catch (IOException | SecurityException e)
            {
            // an unreadable mount lists nothing; reading it reports the problem
            }
        return Collections.emptySet();
        }

    @Override public boolean isGenerallyWriteable() { return false; }

    @Override
    public URI getURIforConfigLocation(ConfigStorageLocation location, String key, String optionalFragment)
        {
        MountPoint flat = flatMount(location.getHandle());
        if (flat != null)
            {
            Path dir = flat.getDirectory();
            if ((key == null) || key.isEmpty())
                { return dir.toUri(); }
            String file = (flat.getNamePrefix() == null) ? key : flat.getNamePrefix()+key;
            try
                { return dir.resolve(file).toUri(); }
            catch (java.nio.file.InvalidPathException e)
                { return dir.toUri(); }
            }
        if (!(location.getHandle() instanceof Path))
            { return null; }
        Path base = (Path) location.getHandle();
        return ((key == null) || key.isEmpty()) ? base.toUri() : base.resolve(key).toUri();
        }

    /**
     * a configuration's directory changed since it was read (since 0.9.1). The kubelet rotates a Secret volume by
     * pointing {@code ..data} at a new timestamped directory, in one step; that link's target tells. Without it, the
     * names, sizes and modification times of the files. Contents are not read for this. In a flat directory with a
     * file-name prefix only the files starting with it count, so another configuration's files cause no reload.
     */
    @Override
    public boolean hasChangedSincePreviousCheck(Object handle)
        {
        Path configDir;
        String namePrefix = null;
        MountPoint flat = flatMount(handle);
        if (flat != null)
            {
            configDir = flat.getDirectory();
            namePrefix = flat.getNamePrefix();
            }
        else if (handle instanceof Path)
            { configDir = (Path) handle; }
        else
            { return false; }
        String then = fingerprints.get(handle);
        if (then == null)
            { return false; } // not read through this instance
        String now = fingerprint(configDir, namePrefix);
        if (then.equals(now))
            { return false; }
        fingerprints.put(handle, now);
        return true;
        }

    @Override
    public void triggerChangeCheck(Object handle)
        {
        if (handle != null)
            { fingerprints.computeIfPresent(handle, (k, v)->""); } // differs from any fingerprint: read at the next check
        }

    /**
     * what the directory looks like, without reading contents; "-" if it is gone.
     *
     * @param namePrefix only the top-level names starting with it count (and not the directory itself, whose time
     *                   changes with any file); null for all
     */
    static String fingerprint(Path configDir, String namePrefix)
        {
        try
            {
            Path data = configDir.resolve("..data");
            if (Files.isSymbolicLink(data))
                { return "..data->"+Files.readSymbolicLink(data); }
            if (!Files.isDirectory(configDir))
                { return "-"; }
            StringBuilder sb = new StringBuilder();
            try (Stream<Path> walk = Files.walk(configDir, MAX_DEPTH+1))
                {
                List<Path> files = new ArrayList<>();
                walk.forEach(files::add);
                files.sort(Comparator.comparing(Path::toString));
                for (Path p : files)
                    {
                    Path relative = configDir.relativize(p);
                    if ((namePrefix != null) && ((relative.getNameCount() == 0) || relative.toString().isEmpty()
                                                 || !matchesNamePrefix(relative.getName(0).toString(), namePrefix)))
                        { continue; }
                    java.nio.file.attribute.BasicFileAttributes a = Files.readAttributes(p, java.nio.file.attribute.BasicFileAttributes.class);
                    sb.append(relative).append(':').append(a.size()).append(':').append(a.lastModifiedTime().toMillis()).append('\n');
                    }
                }
            return sb.toString();
            }
        catch (IOException | RuntimeException e)
            { return "?"+e.getClass().getSimpleName(); } // unreadable now: differs from what was read
        }

    /** wipes every value read. */
    @Override
    public void close()
        {
        synchronized (layers)
            {
            for (SecretDirectoryLayer layer : layers)
                { layer.erase(); }
            layers.clear();
            }
        }
}
//___EOF___
