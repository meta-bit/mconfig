package org.metabit.platform.support.config.interfaces;

/**
 * What kind of source a storage is. Within one scope, the category sets a storage's rank; mConfig defines the
 * categories and their order, highest first:
 * {@link #IN_MEMORY} &gt; {@link #SECRET_STORE_LOCAL} &gt; {@link #SECRET_STORE_SHARED} &gt; {@link #DEPLOYMENT}
 * &gt; {@link #LOCAL} &gt; {@link #SHARED} &gt; {@link #BUNDLED}.
 * <p>
 * Pick the category by what the source <i>is</i>, not by where it should rank. Every storage contribution in a
 * {@link ConfigModuleDescriptor} declares one. Scope always ranks first: the category orders storages only within
 * one scope.
 * <p>
 * Secret stores rank above deployment sources (decided 2026-11-28): they are run by people and services trusted
 * specifically with secrets, while environment variables and deployment values can be changed by everyone who
 * deploys. A component built for secrets takes precedence for secrets.
 * <p>
 * The order is kept by mConfig, not taken from the declaration order of the constants: mConfig may add or split
 * categories at any position without modules having to be recompiled. Refer to the constants by name only; do not
 * rely on {@link #ordinal()} or {@link #compareTo(Enum)}.
 * <p>
 * API stability: <b>evolving</b>. The list is a working list, reviewed and completed before 1.0.
 *
 * @since 0.9.0
 */
public enum StorageCategory
{
    /** values set by the program at run time. */
    IN_MEMORY,
    /**
     * a secret store read locally, without network access at read time:
     * <ul>
     * <li>a store bound to this machine, user or device: the operating system's credential store (macOS
     * Keychain, Windows Credential Manager, Linux Secret Service), the value side of Android Keystore or the iOS
     * Keychain;</li>
     * <li>a shared secret store's local copy, mounted by the platform and kept current by it: Kubernetes Secret
     * volumes, which the kubelet updates when the Secret changes.</li>
     * </ul>
     * Environment variables are not secret stores, even when the pod spec fills them from a Secret: they are
     * {@link #DEPLOYMENT}, and they do not change when the secret is rotated.
     */
    SECRET_STORE_LOCAL,
    /**
     * a remote secret store shared by many, read over the network: HashiCorp Vault, AWS Secrets Manager, other
     * cloud secret managers.
     */
    SECRET_STORE_SHARED,
    /**
     * values injected by the deployment: process environment, pod spec, mounted ConfigMaps. (Mounted Secret
     * volumes are {@link #SECRET_STORE_LOCAL} since 0.9.0, MLIB-180.)
     */
    DEPLOYMENT,
    /** persistent on this machine: files, the Windows registry. */
    LOCAL,
    /** remote, shared by several machines: ZooKeeper, Consul, etcd. */
    SHARED,
    /** shipped with the program: JAR resources. */
    BUNDLED
}
//___EOF___
