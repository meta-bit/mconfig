package org.metabit.platform.support.config.source.aws;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigLocation;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.SourceSpec;
import org.metabit.platform.support.config.StorageInstanceSpec;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * a source added with {@link AwsSource} gets an instance the factory creates, shares and initialises (MLIB-136, MLIB-170).
 * Hermetic: the SDK client is built, but no request is sent.
 * The bootstrap settings come from src/test/resources/.config/awstest/builder/aws.properties.
 */
class AwsBuilderSourceTest
{
    @Test
    void addedSourceIsInitialized()
        {
        try (ConfigFactory factory = bypassing().addSource(AwsSource.inRegion("eu-central-1").secret("test-secret").build()).build())
            {
            List<AwsSecretsManagerConfigStorage> used = instancesOf(factory, "test-secret");
            assertEquals(1, used.size(), "the added source is in the search list");
            assertTrue(used.get(0).isInitialized(), "init and postInit must run on the instance created for the source");
            assertEquals("aws-secrets@eu-central-1", used.get(0).getInstanceID());
            }
        }

    @Test
    void addedSourceIsNotUsedInTestModeWithoutBypass()
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("awstest", "builder");
        builder.setTestMode(true);
        builder.addSource(AwsSource.inRegion("eu-central-1").secret("test-secret").build());
        try (ConfigFactory factory = builder.build())
            {
            assertTrue(instancesOf(factory, "test-secret").isEmpty(), "test mode without BYPASS_TEST must not set up an AWS client");
            }
        }

    @Test
    void sourcesShareAClientPerRegion()
        {
        ConfigFactoryBuilder builder = bypassing();
        builder.addSource(AwsSource.inRegion("eu-central-1").secret("a").build());
        builder.addSource(AwsSource.inRegion("eu-central-1").secret("b").scope(ConfigScope.ORGANIZATION).build());
        builder.addSource(AwsSource.inRegion("us-east-1").secret("c").build());
        try (ConfigFactory factory = builder.build())
            {
            AwsSecretsManagerConfigStorage a = instancesOf(factory, "a").get(0);
            assertSame(a, instancesOf(factory, "b").get(0), "same region: one instance");
            assertNotSame(a, instancesOf(factory, "c").get(0), "another region: another instance");
            }
        }

    @Test
    void closingTheFactoryClosesTheInstances()
        {
        AwsSecretsManagerConfigStorage instance;
        try (ConfigFactory factory = bypassing().addSource(AwsSource.inRegion("eu-central-1").secret("test-secret").build()).build())
            {
            instance = instancesOf(factory, "test-secret").get(0);
            assertTrue(instance.isInitialized());
            }
        assertFalse(instance.isInitialized(), "close() with the factory");
        }

    @Test
    void withoutARegionTheSdkDefaultApplies()
        {
        // aws.properties of awstest/builder has no region; before 0.9.0 the default instance then failed to start.
        // The SDK's region chain starts with the system property aws.region, so nothing is looked up elsewhere.
        String before = System.getProperty("aws.region");
        System.setProperty("aws.region", "eu-west-1");
        try (ConfigFactory factory = bypassing().addSource(AwsSource.configured().secret("test-secret").build()).build())
            {
            AwsSecretsManagerConfigStorage instance = instancesOf(factory, "test-secret").get(0);
            assertEquals(AwsSecretsManagerConfigStorage.STORAGE_ID, instance.getInstanceID(), "no parameters: the default instance");
            assertTrue(instance.isInitialized(), "a missing region key is not an error");
            }
        finally
            {
            if (before == null)
                { System.clearProperty("aws.region"); }
            else
                { System.setProperty("aws.region", before); }
            }
        }

    @Test
    void unknownParameterFailsTheBuild()
        {
        ConfigFactoryBuilder builder = bypassing();
        builder.addSource(SourceSpec.of(ConfigScope.CLOUD, StorageInstanceSpec.builder(AwsSecretsManagerConfigStorage.STORAGE_ID)
                .parameter("regoin", "eu-central-1").build(), "test-secret"));
        assertThrows(ConfigException.class, builder::build);
        assertThrows(IllegalStateException.class, ()->AwsSource.configured().build(), "a secret ID is required");
        }

    private static ConfigFactoryBuilder bypassing()
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("awstest", "builder");
        builder.setTestMode(true);
        builder.setFeature(AwsFeatures.BYPASS_TEST, true); // intentional; nothing is fetched until a read
        return builder;
        }

    /* the AWS instances of the search-list locations with this secret ID, distinct */
    private static List<AwsSecretsManagerConfigStorage> instancesOf(ConfigFactory factory, String secretId)
        {
        Map<AwsSecretsManagerConfigStorage, Boolean> found = new IdentityHashMap<>();
        for (ConfigLocation location : factory.getSearchList())
            {
            if ((location instanceof ConfigStorageLocation) && secretId.equals(((ConfigStorageLocation) location).getHandle())
                    && (((ConfigStorageLocation) location).getStorage() instanceof AwsSecretsManagerConfigStorage))
                { found.put((AwsSecretsManagerConfigStorage) ((ConfigStorageLocation) location).getStorage(), Boolean.TRUE); }
            }
        return new ArrayList<>(found.keySet());
        }
}
//___EOF___
