package org.metabit.platform.support.config.source.vault;

import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.SourceSpec;
import org.metabit.platform.support.config.StorageInstanceSpec;
import org.metabit.platform.support.config.interfaces.SecretType;
import org.metabit.platform.support.config.interfaces.SecretValue;
import org.metabit.platform.support.config.spi.BasicSecretValue;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * a Vault source for {@code ConfigFactoryBuilder.addSource(...)}: a path on a Vault server, in a scope.
 * <pre>{@code
 * builder.addSource(VaultSource.at("https://vault.example.com:8200").token(secret).path("myapp").build());
 * builder.addSource(VaultSource.configured().path("shared").scope(ConfigScope.ORGANIZATION).build());
 * }</pre>
 * Parameters set here win over the bootstrap configuration ({@code vault.properties}) key by key; the others
 * ({@code engine}, {@code kvVersion}, Kubernetes login, {@code pollIntervalMs}) come from there. Sources with equal
 * parameters share one connection; {@link #configured()} without parameters reads through the default instance.
 * <p>
 * The token is held as a {@link SecretValue}; the factory erases it when it closes. Default scope: {@code CLOUD}.
 * Not in test mode unless {@code VAULT_BYPASS_TEST} is set.
 *
 * @since 0.9.0, replacing {@code VaultConfigSource.builder()}
 */
public final class VaultSource
{
    private final StorageInstanceSpec.Builder instance = StorageInstanceSpec.builder(VaultConfigStorage.STORAGE_ID);
    private       ConfigScope                 scope    = ConfigScope.CLOUD;
    private       String                      path;

    private VaultSource() { }

    /**
     * the Vault server named by the bootstrap configuration ({@code address} in {@code vault.properties}).
     *
     * @return a builder
     */
    public static VaultSource configured() { return new VaultSource(); }

    /**
     * a Vault server given in code.
     *
     * @param address the server's URL, e.g. {@code https://vault.example.com:8200}
     * @return a builder
     * @throws IllegalArgumentException if the address is missing
     */
    public static VaultSource at(String address)
        {
        if ((address == null) || address.trim().isEmpty())
            { throw new IllegalArgumentException("Vault address missing"); }
        VaultSource source = new VaultSource();
        source.instance.parameter(VaultConfigStorage.P_ADDRESS, address.trim());
        return source;
        }

    /**
     * @param token the Vault token; not copied, so erasing it before the factory is built leaves no token.
     *              The factory erases it when it closes.
     * @return this builder
     */
    public VaultSource token(SecretValue token)
        {
        if (token == null)
            { throw new IllegalArgumentException("token missing"); }
        instance.parameter(VaultConfigStorage.P_TOKEN, token);
        return this;
        }

    /**
     * @param token the Vault token; copied, so the caller may wipe the array right after this call
     * @return this builder
     */
    public VaultSource token(char[] token)
        {
        if (token == null)
            { throw new IllegalArgumentException("token missing"); }
        ByteBuffer encoded = StandardCharsets.UTF_8.encode(CharBuffer.wrap(token));
        byte[] bytes = new byte[encoded.remaining()];
        encoded.get(bytes);
        try
            {
            return token(new BasicSecretValue(bytes, SecretType.PLAIN_TEXT));
            }
        finally
            {
            Arrays.fill(bytes, (byte) 0);
            if (encoded.hasArray())
                { Arrays.fill(encoded.array(), (byte) 0); }
            }
        }

    /**
     * @param engine the mount path of the KV secret engine (bootstrap key {@code engine}, default {@code secret})
     * @return this builder
     */
    public VaultSource engine(String engine)
        {
        instance.parameter(VaultConfigStorage.P_ENGINE, engine);
        return this;
        }

    /**
     * @param kvVersion the KV engine version, 1 or 2 (bootstrap key {@code kvVersion}, default 2)
     * @return this builder
     */
    public VaultSource kvVersion(int kvVersion)
        {
        instance.parameter(VaultConfigStorage.P_KV_VERSION, kvVersion);
        return this;
        }

    /**
     * @param name an instance name: sources with the same name share one connection, and must not differ in
     *             their parameters
     * @return this builder
     */
    public VaultSource name(String name)
        {
        instance.name(name);
        return this;
        }

    /**
     * @param path the secret's path below the engine, e.g. {@code myapp}
     * @return this builder
     */
    public VaultSource path(String path)
        {
        this.path = path;
        return this;
        }

    /**
     * @param scope the scope the source applies to; default {@code CLOUD}
     * @return this builder
     */
    public VaultSource scope(ConfigScope scope)
        {
        if (scope == null)
            { throw new IllegalArgumentException("scope missing"); }
        this.scope = scope;
        return this;
        }

    /**
     * @return the source, for {@code ConfigFactoryBuilder.addSource(...)}
     * @throws IllegalStateException if no path was given
     */
    public SourceSpec build()
        {
        if ((path == null) || path.trim().isEmpty())
            { throw new IllegalStateException("Vault source without a path"); }
        return SourceSpec.of(scope, instance.build(), path);
        }
}
//___EOF___
