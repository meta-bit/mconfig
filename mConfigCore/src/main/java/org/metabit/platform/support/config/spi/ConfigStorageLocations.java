package org.metabit.platform.support.config.spi;

import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigFactKeyInterface;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.impl.ConfigLocationImpl;
import org.metabit.platform.support.config.impl.DetachedFileInstance;
import org.metabit.platform.support.config.impl.KeyedConfigLocation;
import org.metabit.platform.support.config.interfaces.ConfigFormatInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;

import java.nio.file.Path;
import java.util.function.Function;

/**
 * Creates locations for storages. Locations below one are made with {@link ConfigStorageLocation#child} and
 * {@link ConfigStorageLocation#derive}.
 * <p>
 * Locations are immutable. Two are equal when they have the same storage and an equal handle; scope, format and
 * parent do not count.
 */
public final class ConfigStorageLocations
{
    private ConfigStorageLocations() { }

    /**
     * A search location of a storage: a place where the storage looks for configurations, e.g. a directory.
     *
     * @param scope   scope of the location; not null.
     * @param storage the storage the location belongs to; not null.
     * @param format  format used at the location; null if the storage decides per configuration.
     * @param handle  the storage's own handle for the place (a {@code Path}, {@code URI}, name, ...); may be null.
     *                {@code Path} and {@code URI} handles give the location's URI directly; for others the storage
     *                is asked ({@link ConfigStorageInstance#getURIforConfigLocation}).
     * @return the location.
     * @throws org.metabit.platform.support.config.ConfigException {@code ARGUMENT_INVALID} if scope or storage is null.
     */
    public static ConfigStorageLocation of(ConfigScope scope, ConfigStorageInstance storage, ConfigFormatInterface format, Object handle)
        { return new ConfigLocationImpl(scope, storage, format, handle); }

    /**
     * A search location that is read, but never written to, even where its storage could write: its
     * {@link ConfigStorageLocation#isWriteable()} and that of every location found through it is false, and no
     * configuration is created there. For places an operating system reserves to its own interfaces (the
     * Preferences directories on macOS), or that are meant to stay as deployed.
     *
     * @param scope   scope of the location; not null.
     * @param storage the storage instance the location belongs to; not null.
     * @param format  the format used at the location; may be null.
     * @param handle  the storage's own handle for the place; may be null.
     * @return the location.
     * @throws org.metabit.platform.support.config.ConfigException {@code ARGUMENT_INVALID} if scope or storage is null.
     * @since 0.9.1
     */
    public static ConfigStorageLocation readOnly(ConfigScope scope, ConfigStorageInstance storage, ConfigFormatInterface format, Object handle)
        { return new ConfigLocationImpl(scope, storage, format, handle, true); }

    /**
     * A search location keyed by a fact, e.g. {@code /mconfig/hosts/{host}} at HOST scope: config for many hosts in
     * one shared place, each host reading its own. The factory binds it once the facts are final: one ordinary search
     * location per key form of the fact, the most specific ranking highest ({@code /mconfig/hosts/web01} below
     * {@code /mconfig/hosts/web01.example.com}). It is skipped while the fact is not final (bootstrap reads during the
     * factory's start), and when the fact has no value, no key forms, or is conflicted.
     * <p>
     * Key forms are lower case and follow the RFC 1123 host-name rules, so they never contain {@code /}, {@code ..}
     * or control characters; still, build the handle as a child of your own root, never as a path of its own.
     * <p>
     * Write rule: a shared location (see {@link ConfigStorageLocation#isShared()}) is written only if the fact is
     * STABLE; otherwise writes go to the next writable location, and a refusal names the reason.
     *
     * @param scope            scope of the location; not null.
     * @param storage          the storage instance the location belongs to; not null.
     * @param format           format used at the location; may be null.
     * @param factKey          the fact; use the core keys (e.g. {@code ConfigFactKey.HOST}) so all storages key a scope alike.
     * @param displayTemplate  how the location reads unbound, with the fact as {@code {key}}, e.g.
     *                         {@code /mconfig/hosts/{host}}; shown by tools.
     * @param handleForKeyForm gives the storage's handle for one key form, e.g. {@code form -> root + "/hosts/" + form};
     *                         null for a form the storage cannot use.
     * @return the location.
     * @throws org.metabit.platform.support.config.ConfigException {@code ARGUMENT_INVALID} if an argument except
     *                                                             format is null.
     * @since 0.9.2
     */
    public static ConfigStorageLocation keyed(ConfigScope scope, ConfigStorageInstance storage, ConfigFormatInterface format,
                                              ConfigFactKeyInterface factKey, String displayTemplate, Function<String, Object> handleForKeyForm)
        { return new KeyedConfigLocation(scope, storage, format, factKey, displayTemplate, handleForKeyForm, false, false); }

    /**
     * The same location, marked shared ({@link ConfigStorageLocation#isShared()}): for a storage whose category is
     * not a shared one, but some of whose places others see too. Locations of storages with the category SHARED or
     * SECRET_STORE_SHARED are marked when registered; nothing needs to be done for them. There is no way to unmark.
     *
     * @param location a search location made by this class
     * @return an equal location, marked shared
     * @throws IllegalArgumentException if the location was not made by this class, or is not a search location
     * @since 0.9.2
     */
    public static ConfigStorageLocation shared(ConfigStorageLocation location)
        {
        if (location instanceof KeyedConfigLocation)
            { return ((KeyedConfigLocation) location).withShared(); }
        if ((location instanceof ConfigLocationImpl) && (location.getParent() == null))
            { return ((ConfigLocationImpl) location).withShared(); }
        throw new IllegalArgumentException("only search locations made by ConfigStorageLocations can be marked shared");
        }

    /**
     * A search location carrying why the storage registered it ({@link ConfigStorageLocation#getOrigin()}), e.g.
     * {@code "systemd ConfigurationDirectory="}. Equal to the given location (same storage and handle).
     *
     * @param location a search location made by {@link #of} or {@link #readOnly}
     * @param origin   a short text for diagnostics; not null
     * @return the location with the origin
     * @throws IllegalArgumentException for other locations (keyed, layer locations, others' implementations)
     * @since 0.9.2
     */
    public static ConfigStorageLocation withOrigin(ConfigStorageLocation location, String origin)
        {
        if ((location instanceof ConfigLocationImpl) && (location.getParent() == null) && (origin != null))
            { return ((ConfigLocationImpl) location).withOrigin(origin); }
        throw new IllegalArgumentException("only search locations made by ConfigStorageLocations.of/readOnly can carry an origin");
        }

    /**
     * A location for a file outside any factory, e.g. one a tool exports to or imports from. It belongs to no search
     * list and has no change checks; its storage only supports what a format needs to create, read and write the
     * file through the location ({@code createFile(path, location)}, {@code readStream(stream, location.child(format,
     * path))}, {@code writeFile(layer)}). Its URI is the file's URI, with the entry's fragment where the format has one.
     *
     * @param scope  scope the file's entries report; not null.
     * @param file   the file; not null.
     * @param format the file's format; may be null if the caller hands it to the format itself.
     * @return the location; its handle is {@code file}.
     * @throws org.metabit.platform.support.config.ConfigException {@code ARGUMENT_INVALID} if scope or file is null.
     * @since 0.9.0
     */
    public static ConfigStorageLocation detached(ConfigScope scope, Path file, ConfigFormatInterface format)
        {
        if (file == null)
            { throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID, "file"); }
        return new ConfigLocationImpl(scope, DetachedFileInstance.INSTANCE, format, file);
        }
}
//___EOF___
