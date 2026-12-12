package org.metabit.platform.support.config.source.filesystem;

import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.SourceSpec;
import org.metabit.platform.support.config.StorageInstanceSpec;
import org.metabit.platform.support.config.impl.source.filesystem.FileConfigStorage;

import java.nio.file.Path;

/**
 * a directory of configuration files, as a source for {@code ConfigFactoryBuilder.addSource(...)}.
 * <pre>{@code
 * builder.addSource(FilesSource.directory(Paths.get("/srv/myapp/conf")).scope(ConfigScope.HOST).build());
 * }</pre>
 * The directory is read like the standard ones: {@code <directory>/<configuration name>.<extension>}, in the formats
 * available. It is read through the factory's files storage, at its rank within the scope; it need not exist yet.
 * <p>
 * A directory has no natural scope, so the scope must be given.
 *
 * @since 0.9.0
 */
public final class FilesSource
{
    private final Path        directory;
    private       ConfigScope scope;

    private FilesSource(Path directory) { this.directory = directory; }

    /**
     * @param directory the directory; made absolute and normalised
     * @return a builder
     * @throws IllegalArgumentException if the directory is missing
     */
    public static FilesSource directory(Path directory)
        {
        if (directory == null)
            { throw new IllegalArgumentException("directory missing"); }
        return new FilesSource(directory.toAbsolutePath().normalize());
        }

    /**
     * @param scope the scope the directory's files apply to
     * @return this builder
     */
    public FilesSource scope(ConfigScope scope)
        {
        if (scope == null)
            { throw new IllegalArgumentException("scope missing"); }
        this.scope = scope;
        return this;
        }

    /**
     * @return the source, for {@code ConfigFactoryBuilder.addSource(...)}
     * @throws IllegalStateException if no scope was given
     */
    public SourceSpec build()
        {
        if (scope == null)
            { throw new IllegalStateException("files source without a scope"); }
        return SourceSpec.of(scope, StorageInstanceSpec.builder(FileConfigStorage.STORAGE_ID).build(), directory);
        }
}
//___EOF___
