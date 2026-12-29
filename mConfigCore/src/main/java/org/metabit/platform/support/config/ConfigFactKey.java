package org.metabit.platform.support.config;

/**
 * the core vocabulary of facts, each with the scope it keys. Storages that key locations by facts use these keys, so
 * that all of them key a tier the same way; modules may add their own keys ({@link ConfigFactKeyInterface}).
 * <p>
 * Who publishes what: core detects {@link #HOST}, {@link #USER} and {@link #OS}; code asserts any of them with
 * {@code ConfigFactoryBuilder.setFact()}; storage modules publish what their environment tells them (a Kubernetes
 * pod name, a cloud zone).
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.2
 */
public enum ConfigFactKey implements ConfigFactKeyInterface
{
    /** the host (machine, VM, container) the program runs on. Key forms: the full name, then the first label. */
    HOST("host", ConfigScope.HOST, false),
    /** the instance identity a cloud gives the host (EC2 instance ID, ECS task ID, pod UID). */
    INSTANCE("instance", ConfigScope.HOST, false),
    /** the node a container runs on (Kubernetes node name). */
    NODE("node", ConfigScope.HOST, false),
    /** the role or service the program fills (Kubernetes workload, ECS service). */
    ROLE("role", ConfigScope.CLUSTER, true),
    /** the cluster the program runs in. */
    CLUSTER("cluster", ConfigScope.CLUSTER, true),
    /** the availability zone. */
    ZONE("zone", ConfigScope.CLOUD, true),
    /** the cloud region. */
    REGION("region", ConfigScope.CLOUD, true),
    /** the environment (e.g. {@code prod}, {@code staging}). */
    ENVIRONMENT("environment", ConfigScope.CLOUD, true),
    /** the tenant: an account, an organisation, a Kubernetes namespace. */
    TENANT("tenant", ConfigScope.ORGANIZATION, true),
    /** the user ID the program runs under; not necessarily the person using it. */
    USER("user", ConfigScope.USER, true),
    /** the operating system; selects search paths, never keys a location. */
    OS("os", null, true);

    private final String      key;
    private final ConfigScope keyedScope;
    private final boolean     settableInComponentFile;

    ConfigFactKey(String key, ConfigScope keyedScope, boolean settableInComponentFile)
        {
        this.key = key;
        this.keyedScope = keyedScope;
        this.settableInComponentFile = settableInComponentFile;
        }

    @Override
    public String getKey() { return key; }

    @Override
    public ConfigScope getKeyedScope() { return keyedScope; }

    @Override
    public boolean isSettableInComponentFile() { return settableInComponentFile; }

    /**
     * @param key a key name, e.g. {@code host}; case-insensitive
     * @return the core key of that name, or null if there is none
     */
    public static ConfigFactKey byKey(String key)
        {
        if (key == null)
            { return null; }
        String wanted = key.trim().toLowerCase(java.util.Locale.ROOT);
        for (ConfigFactKey k : values())
            {
            if (k.key.equals(wanted))
                { return k; }
            }
        return null;
        }
}
//___EOF___
