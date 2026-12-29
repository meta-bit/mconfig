package org.metabit.platform.support.config;

/**
 * the key of a fact: something mConfig finds out about its environment, such as the host it runs on, its role or its
 * zone. The core vocabulary is {@link ConfigFactKey}; modules may define their own keys (declared in their
 * {@code ConfigModuleDescriptor}), which {@code mconfig facts} lists like the core ones.
 * <p>
 * Not to be confused with a feature ({@link ConfigFeatureInterface}): a feature says how mConfig should behave (you set
 * it), a fact says where mConfig is (it finds out, or you assert it).
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.2
 */
public interface ConfigFactKeyInterface
{
    /**
     * the key's name: lower case, labels of {@code a-z 0-9 -} separated by dots. Module keys carry the module's
     * prefix, e.g. {@code aws.asg-name}.
     *
     * @return the key's name, e.g. {@code host}
     */
    String getKey();

    /**
     * the scope whose locations this fact keys, as recommended to all storages so they key consistently (the storage
     * decides where it registers a keyed location).
     *
     * @return the scope, or null if the fact keys no locations (e.g. {@code os})
     */
    ConfigScope getKeyedScope();

    /**
     * whether the component file ({@code .config/<company>/<application>/mconfig.properties}, shipped inside the
     * JAR) may assert this fact as {@code facts/<key>=<value>}. False for facts that tell machines apart (host,
     * instance, node): a value in a JAR would give every installation the same one.
     *
     * @return true unless overridden
     */
    default boolean isSettableInComponentFile() { return true; }
}
//___EOF___
