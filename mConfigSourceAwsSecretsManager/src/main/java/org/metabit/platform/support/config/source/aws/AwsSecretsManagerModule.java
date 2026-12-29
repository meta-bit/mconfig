package org.metabit.platform.support.config.source.aws;

import org.metabit.platform.support.config.ConfigFactKey;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.interfaces.StorageCategory;

/**
 * describes this module: the AWS Secrets Manager storage and its features ({@link AwsFeatures}).
 * The feature names before 0.9.0 ({@code AWS_BYPASS_TEST}, {@code AWS_BOOTSTRAP_CONFIG_NAME}) are removed.
 */
public final class AwsSecretsManagerModule implements ConfigModuleInterface
{
    /** the module ID */
    static final String MODULE_ID = "source-aws";

    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder(MODULE_ID)
                .capability("aws-secrets", "AWS_SECRETS_")
                .features(AwsFeatures.ALL)
                // instance, zone, region from the EC2 instance metadata service, opt-in publishFacts (MLIB-158)
                .fact(ConfigFactKey.INSTANCE).fact(ConfigFactKey.ZONE).fact(ConfigFactKey.REGION)
                .bootstrapConfig(AwsFeatures.BOOTSTRAP_CONFIG_NAME, "/META-INF/mconfig/source-aws.mconfig-schema.json")
                .storage(AwsSecretsManagerConfigStorage.STORAGE_ID, StorageCategory.SECRET_STORE_SHARED, AwsStorageProvider::new)
                .build();
        }
}
//___EOF___
