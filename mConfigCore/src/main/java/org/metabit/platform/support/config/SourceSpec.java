package org.metabit.platform.support.config;

import java.util.Objects;

/**
 * a source the application adds to a factory ({@code ConfigFactoryBuilder.addSource(spec)}): an instance, a place
 * within it, and the scope it applies to. The factory creates or shares the instance (rules in
 * {@link StorageInstanceSpec}), owns its life cycle, and sorts the location into the search list at its rank.
 * <p>
 * Usually produced by a module's typed builder:
 * {@code VaultSource.at("https://vault.example.com:8200").token(secret).path("myapp").scope(ConfigScope.CLOUD).build()};
 * files with {@code FilesSource.directory(path).scope(ConfigScope.SESSION).build()}.
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.0, replacing {@code addSource(ConfigStorageLocation)}
 */
public final class SourceSpec
{
    private final ConfigScope         scope;
    private final StorageInstanceSpec instance;
    private final Object              handle;

    private SourceSpec(ConfigScope scope, StorageInstanceSpec instance, Object handle)
        {
        this.scope = Objects.requireNonNull(scope, "scope");
        this.instance = Objects.requireNonNull(instance, "instance");
        this.handle = handle;
        }

    /**
     * @param scope    the scope the source applies to
     * @param instance the instance
     * @param handle   the place within the instance, as the provider's module defines it (a path, a secret name, ...);
     *                 opaque to everyone else
     * @return the spec
     */
    public static SourceSpec of(ConfigScope scope, StorageInstanceSpec instance, Object handle)
        { return new SourceSpec(scope, instance, handle); }

    /** @return the scope */
    public ConfigScope getScope() { return scope; }

    /** @return the instance */
    public StorageInstanceSpec getInstance() { return instance; }

    /** @return the place within the instance; may be null (the instance's root) */
    public Object getHandle() { return handle; }

    @Override
    public String toString() { return instance+" @ "+handle+" ("+scope+")"; }
}
//___EOF___
