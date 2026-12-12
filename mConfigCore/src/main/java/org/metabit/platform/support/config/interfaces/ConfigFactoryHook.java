package org.metabit.platform.support.config.interfaces;


/**
 * A <b>factory hook</b>: an optional part of a module that takes part in the ConfigFactory life cycle
 * (initialise, post-initialise, close). "Hook" in the sense of a hook point: the factory calls it at these moments;
 * it intercepts or replaces nothing.
 * <p>
 * Contributed through a module's {@link ConfigModuleDescriptor} ({@code .factoryHook(id, supplier)}).
 *
 * @since 0.9.0, renamed from {@code ConfigFactoryComponent} (its {@code getComponentID()} is now {@link #getHookID()})
 */
public interface ConfigFactoryHook
{
    /**
     * @return a unique ID for this hook.
     */
    String getHookID();

    /**
     * Initialize the hook.
     * @param ctx the factory instance context
     * @return true if successful
     */
    boolean initialize(ConfigFactoryContext ctx);

    /**
     * post-initialization step: finalize configuration using the ConfigFactory instance.
     * This allows the hook to perform tasks that require a fully functional ConfigFactory.
     *
     * @param factory the fully functional ConfigFactory instance
     */
    default void postInit(final org.metabit.platform.support.config.ConfigFactory factory)
        {
        }

    /**
     * Called when the factory is being closed.
     */
    default void close() {}
}
//___EOF___
