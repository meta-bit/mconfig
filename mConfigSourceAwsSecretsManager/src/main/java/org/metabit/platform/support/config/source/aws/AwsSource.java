package org.metabit.platform.support.config.source.aws;

import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.SourceSpec;
import org.metabit.platform.support.config.StorageInstanceSpec;

/**
 * an AWS Secrets Manager source for {@code ConfigFactoryBuilder.addSource(...)}: one secret, in a scope.
 * <pre>{@code
 * builder.addSource(AwsSource.inRegion("eu-central-1").secret("myapp/db").build());
 * builder.addSource(AwsSource.configured().secret("shared/api").scope(ConfigScope.ORGANIZATION).build());
 * }</pre>
 * Without a region, the bootstrap configuration's ({@code region} in {@code aws.properties}) or the SDK's default
 * applies. Credentials come from the AWS SDK's default chain; mConfig takes none. Sources with the same region
 * share one client. Default scope: {@code CLOUD}. Not in test mode unless {@code AWS_SECRETS_BYPASS_TEST} is set.
 *
 * @since 0.9.0, replacing {@code AwsSecretsManagerConfigSource.builder()}
 */
public final class AwsSource
{
    private final StorageInstanceSpec.Builder instance = StorageInstanceSpec.builder(AwsSecretsManagerConfigStorage.STORAGE_ID);
    private       ConfigScope                 scope    = ConfigScope.CLOUD;
    private       String                      secretId;

    private AwsSource() { }

    /**
     * the region from the bootstrap configuration, or the SDK's default.
     *
     * @return a builder
     */
    public static AwsSource configured() { return new AwsSource(); }

    /**
     * @param region an AWS region, e.g. {@code eu-central-1}
     * @return a builder
     * @throws IllegalArgumentException if the region is missing
     */
    public static AwsSource inRegion(String region)
        {
        if ((region == null) || region.trim().isEmpty())
            { throw new IllegalArgumentException("AWS region missing"); }
        AwsSource source = new AwsSource();
        source.instance.parameter(AwsSecretsManagerConfigStorage.P_REGION, region.trim());
        return source;
        }

    /**
     * @param secretId the secret's name or ARN
     * @return this builder
     */
    public AwsSource secret(String secretId)
        {
        this.secretId = secretId;
        return this;
        }

    /**
     * @param name an instance name: sources with the same name share one client, and must not differ in their region
     * @return this builder
     */
    public AwsSource name(String name)
        {
        instance.name(name);
        return this;
        }

    /**
     * @param scope the scope the source applies to; default {@code CLOUD}
     * @return this builder
     */
    public AwsSource scope(ConfigScope scope)
        {
        if (scope == null)
            { throw new IllegalArgumentException("scope missing"); }
        this.scope = scope;
        return this;
        }

    /**
     * @return the source, for {@code ConfigFactoryBuilder.addSource(...)}
     * @throws IllegalStateException if no secret was given
     */
    public SourceSpec build()
        {
        if ((secretId == null) || secretId.trim().isEmpty())
            { throw new IllegalStateException("AWS Secrets Manager source without a secret ID"); }
        return SourceSpec.of(scope, instance.build(), secretId);
        }
}
//___EOF___
