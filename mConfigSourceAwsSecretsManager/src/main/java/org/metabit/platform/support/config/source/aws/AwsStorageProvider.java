package org.metabit.platform.support.config.source.aws;

import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.StorageInstanceSpec;
import org.metabit.platform.support.config.interfaces.BootstrapConfigContext;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageProvider;
import org.metabit.platform.support.config.interfaces.FactorySettings;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * the AWS Secrets Manager provider: one default instance, configured by the bootstrap configuration, plus one per
 * distinct {@link AwsSource} with a region.
 */
final class AwsStorageProvider implements ConfigStorageProvider
{
    @Override
    public String getStorageID() { return AwsSecretsManagerConfigStorage.STORAGE_ID; }

    @Override
    public String getStorageName() { return "AWS Secrets Manager"; }

    @Override
    public boolean test(FactorySettings settings, ConfigLoggingInterface logger) { return AwsSecretsManagerConfigStorage.runsHere(settings, logger); }

    @Override
    public List<StorageInstanceSpec> defaultInstances(BootstrapConfigContext bootstrapCtx)
        { return Collections.singletonList(StorageInstanceSpec.builder(AwsSecretsManagerConfigStorage.STORAGE_ID).build()); }

    /** {@inheritDoc} Parameter: {@code region} (String); without it, the bootstrap configuration's. */
    @Override
    public ConfigStorageInstance createInstance(StorageInstanceSpec spec, ConfigFactoryContext ctx)
        {
        String region = null;
        for (Map.Entry<String, Object> e : spec.getParameters().entrySet())
            {
            if (!AwsSecretsManagerConfigStorage.P_REGION.equals(e.getKey()))
                { throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID, "AWS Secrets Manager: unknown instance parameter "+e.getKey()); }
            if (!(e.getValue() instanceof String) || ((String) e.getValue()).trim().isEmpty())
                { throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID, "AWS Secrets Manager: invalid value for instance parameter "+e.getKey()); }
            region = ((String) e.getValue()).trim();
            }
        String id = AwsSecretsManagerConfigStorage.STORAGE_ID;
        if (spec.getInstanceName().isPresent())
            { id += ":"+spec.getInstanceName().get(); }
        else if (region != null)
            { id += "@"+region; }
        return new AwsSecretsManagerConfigStorage(id, region);
        }
}
//___EOF___
