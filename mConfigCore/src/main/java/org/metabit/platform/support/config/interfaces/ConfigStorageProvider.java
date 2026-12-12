package org.metabit.platform.support.config.interfaces;

import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.StorageInstanceSpec;

import java.util.List;

/**
 * a kind of storage: files, JAR resources, environment variables, Vault, ... (provider in the Terraform sense: the
 * plug-in for one kind of backend, which creates the instances).
 * <p>
 * Contributed through a module's {@link ConfigModuleDescriptor} ({@code .storage(id, category, supplier)}); one
 * per factory. A provider holds no connection of its own: everything that reads data is a
 * {@link ConfigStorageInstance}, and the factory owns the life cycle of every instance, whoever asked for it.
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.0, replacing {@code ConfigStorageInterface} together with {@link ConfigStorageInstance} (MLIB-155 A)
 */
public interface ConfigStorageProvider
{
    /**
     * @return the storage ID: matched by {@code STORAGE_TYPE_PRIORITIES}, the allow list and
     * {@code DISABLED_MODULE_IDS}; equal to the ID declared in the descriptor. ASCII letters, digits, {@code -} and
     * {@code _}.
     */
    String getStorageID();

    /** @return a name for humans */
    String getStorageName();

    /**
     * may this kind of storage run at all with these settings (platform, test mode, an explicit opt-out)? Called once
     * per factory, before any instance exists. A refusal is recorded as a selection record.
     *
     * @param settings the factory's settings
     * @param logger   the factory's logger
     * @return false to refuse; no instance is created then
     */
    boolean test(FactorySettings settings, ConfigLoggingInterface logger);

    /**
     * the instances this provider contributes without being asked: none (Vault without a bootstrap configuration),
     * one (files, JAR, environment variables) or several (one per endpoint listed in a bootstrap configuration).
     * Read the bootstrap configuration only through {@code bootstrapCtx}; it offers no access to the scope or the
     * storage being set up (no self-reads).
     *
     * @param bootstrapCtx restricted view for reading bootstrap configuration
     * @return the specs of the default instances; empty if none. Never null.
     */
    List<StorageInstanceSpec> defaultInstances(BootstrapConfigContext bootstrapCtx);

    /**
     * create an instance for a spec: a default instance, or one the application asked for with
     * {@code ConfigFactoryBuilder.addSource(...)}. The factory decides which specs share an instance (equal
     * parameters, or the same instance name); a provider is asked once per distinct instance.
     *
     * @param spec the instance's parameters; its provider ID equals {@link #getStorageID()}
     * @param ctx  the factory's context
     * @return the new instance, not yet initialised
     * @throws ConfigException (ARGUMENT_INVALID) if the spec's parameters are missing or invalid
     */
    ConfigStorageInstance createInstance(StorageInstanceSpec spec, ConfigFactoryContext ctx);
}
//___EOF___
