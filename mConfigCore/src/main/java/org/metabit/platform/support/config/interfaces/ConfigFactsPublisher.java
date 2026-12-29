package org.metabit.platform.support.config.interfaces;

import org.metabit.platform.support.config.ConfigFact;
import org.metabit.platform.support.config.ConfigFactKeyInterface;

/**
 * how a module publishes facts: what its environment tells it about where the program runs (a Kubernetes pod name and
 * namespace, a cloud zone). One publisher per module; a storage gets it from
 * {@link ConfigFactoryContext#getFactsPublisher(String)} in {@code init()} or from
 * {@link BootstrapConfigContext#getFactsPublisher(String)} in {@code postInit()}.
 * <p>
 * Rules:
 * <ul>
 *     <li>A module publishes only keys it declares in its descriptor ({@link ConfigModuleDescriptor.Builder#fact}).</li>
 *     <li>Levels: {@link ConfigFact.Level#CLOUD} for what the environment says; {@link ConfigFact.Level#EXPLICIT} only
 *     for operator assertions the application allowed (e.g. environment variables behind
 *     {@code ALLOW_MCONFIG_RUNTIME_SETTINGS}). {@link ConfigFact.Level#DETECTED} is mConfig core's own.</li>
 *     <li>Facts become final once the storages have started ({@code init()}, {@code postInit()}), before factory hooks
 *     and loggers get the factory; publishing after that fails. Two publishers at the same level with different
 *     values make the fact conflicted (no key forms, a WARNING), never first-come-first-served.</li>
 * </ul>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.2
 */
public interface ConfigFactsPublisher
{
    /**
     * publish a fact.
     *
     * @param key       the key; declared by the module
     * @param value     the value as the environment gives it; normalized by mConfig for keyed locations
     * @param level     {@code CLOUD} or {@code EXPLICIT}
     * @param stability how long the identity lasts; {@code UNKNOWN} if the module cannot tell
     * @throws IllegalArgumentException if an argument is null, the value is empty, or the level is {@code DETECTED}
     * @throws IllegalStateException    if the module did not declare the key, or the fact is final already
     */
    void publish(ConfigFactKeyInterface key, String value, ConfigFact.Level level, ConfigFact.Stability stability);

    /**
     * @param key the key
     * @return true once the fact can no longer change (the storages have started)
     */
    boolean isFinal(ConfigFactKeyInterface key);
}
//___EOF___
