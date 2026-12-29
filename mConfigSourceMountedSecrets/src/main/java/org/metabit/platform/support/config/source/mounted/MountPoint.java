package org.metabit.platform.support.config.source.mounted;

import org.metabit.platform.support.config.ConfigScope;

import java.nio.file.Path;
import java.util.Objects;

/**
 * one mount point for {@link SecretDirectoryStorage}: a directory, and how it is read.
 * <ul>
 * <li>per configuration (no bound configuration): {@code <directory>/<config>/<key>}, as Kubernetes Secret volumes;</li>
 * <li>flat (bound to one configuration): {@code <directory>/<key>}, as Docker/Compose and Podman secrets or systemd
 * credentials; optionally only the files whose names start with a prefix, which is removed from the key.</li>
 * </ul>
 * A <em>declared</em> mount point is one the application named explicitly; if it is missing at start, the storage
 * warns. Platform defaults (e.g. Kubernetes' {@code /etc/secrets}) are skipped silently when missing.
 * <p>
 * Immutable. Stability: evolving.
 *
 * @since 0.9.2
 */
public final class MountPoint
{
    private final Path        directory;
    private final ConfigScope scope;
    private final String      boundConfig;
    private final String      namePrefix;
    private final boolean     declared;

    private MountPoint(Path directory, ConfigScope scope, String boundConfig, String namePrefix, boolean declared)
        {
        this.directory = Objects.requireNonNull(directory, "directory");
        if ((namePrefix != null) && (boundConfig == null))
            { throw new IllegalArgumentException("a file-name prefix needs a bound configuration"); }
        this.scope = scope;
        this.boundConfig = boundConfig;
        this.namePrefix = ((namePrefix == null) || namePrefix.isEmpty()) ? null : namePrefix;
        this.declared = declared;
        }

    /**
     * a platform's default mount point, per-configuration layout, in the storage's scope; silent when missing.
     *
     * @param directory the directory
     * @return the mount point
     */
    public static MountPoint platformDefault(Path directory)
        {
        return new MountPoint(directory, null, null, null, false);
        }

    /**
     * a mount point the application declared.
     *
     * @param directory   the directory
     * @param scope       the scope of its location; null for the storage's scope
     * @param boundConfig the configuration all its files belong to (flat layout); null for one subdirectory per
     *                    configuration
     * @param namePrefix  with a bound configuration: only files whose names start with it, removed from the key; null
     *                    or empty for all files
     * @return the mount point
     */
    public static MountPoint declared(Path directory, ConfigScope scope, String boundConfig, String namePrefix)
        {
        return new MountPoint(directory, scope, boundConfig, namePrefix, true);
        }

    /** @return the directory */
    public Path getDirectory() { return directory; }

    /** @return the scope of its location, or null for the storage's scope */
    public ConfigScope getScope() { return scope; }

    /** @return the configuration all files belong to (flat layout), or null for one subdirectory per configuration */
    public String getBoundConfig() { return boundConfig; }

    /** @return the file-name prefix of a flat mount point, or null for all files */
    public String getNamePrefix() { return namePrefix; }

    /** @return true if the application named it explicitly (warned about when missing) */
    public boolean isDeclared() { return declared; }

    /** @return true for the flat layout: bound to one configuration */
    public boolean isFlat() { return boundConfig != null; }

    /** equal: same directory, bound configuration and prefix; the scope is not compared (one place, one location). */
    @Override
    public boolean equals(Object o)
        {
        if (this == o) return true;
        if (!(o instanceof MountPoint)) return false;
        MountPoint that = (MountPoint) o;
        return directory.equals(that.directory) && Objects.equals(boundConfig, that.boundConfig) && Objects.equals(namePrefix, that.namePrefix);
        }

    @Override
    public int hashCode() { return Objects.hash(directory, boundConfig, namePrefix); }

    /** @return the directory; for the flat layout {@code <directory>/<prefix>* (config <name>)} */
    @Override
    public String toString()
        {
        if (!isFlat())
            { return directory.toString(); }
        // not Path.resolve: '*' is not a valid file name character on Windows
        String files = (namePrefix == null) ? directory.toString() : directory.toString()+directory.getFileSystem().getSeparator()+namePrefix+"*";
        return files+" (config "+boundConfig+")";
        }
}
//___EOF___
