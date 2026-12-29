/*
 * Copyright 2018-2026 metabit GmbH
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.metabit.platform.support.config.source.aws;

import org.metabit.platform.support.config.ConfigFact;
import org.metabit.platform.support.config.ConfigFactKey;
import org.metabit.platform.support.config.interfaces.ConfigFactsPublisher;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.spi.LogSafe;
import software.amazon.awssdk.http.apache5.Apache5HttpClient;
import software.amazon.awssdk.imds.Ec2MetadataClient;
import software.amazon.awssdk.imds.Ec2MetadataRetryPolicy;

import java.time.Duration;

/**
 * facts from the EC2 instance metadata service (MLIB-158; opt-in bootstrap setting {@code publishFacts}): instance ID
 * (EPHEMERAL), availability zone and region (STABLE). IMDSv2 through the SDK's client, no retries, connect and read
 * bounded by the timeout, so a start off EC2 waits at most about that long. The endpoint is the SDK's: the standard
 * address, or {@code AWS_EC2_METADATA_SERVICE_ENDPOINT} / {@code aws.ec2MetadataServiceEndpoint}.
 */
final class AwsInstanceFacts
{
    static final String INSTANCE_ID = "/latest/meta-data/instance-id";
    static final String ZONE        = "/latest/meta-data/placement/availability-zone";
    static final String REGION      = "/latest/meta-data/placement/region";

    /** one metadata path in, its value out; throws if the service cannot be reached or refuses */
    interface MetadataReader
        {
        String get(String path) throws Exception;
        }

    private AwsInstanceFacts() { }

    /**
     * read the metadata service and publish what it gives. Any failure ends the reading with a WARNING; facts
     * published before it stay.
     *
     * @param timeoutMs connect and read timeout, milliseconds
     */
    static void publish(ConfigFactsPublisher publisher, long timeoutMs, ConfigLoggingInterface logger)
        {
        Duration timeout = Duration.ofMillis(Math.max(1L, timeoutMs));
        try (Ec2MetadataClient imds = Ec2MetadataClient.builder()
                .httpClient(Apache5HttpClient.builder().connectionTimeout(timeout).socketTimeout(timeout))
                .retryPolicy(Ec2MetadataRetryPolicy.none())
                .build())
            {
            publish(path -> imds.get(path).asString(), publisher, logger);
            }
        catch (RuntimeException e) // client could not be built
            {
            logger.warn("AWS: instance metadata not read ("+e.getClass().getSimpleName()+"); no facts from EC2");
            }
        }

    /** the publishing itself, for any reader (tests use a fake). */
    static void publish(MetadataReader reader, ConfigFactsPublisher publisher, ConfigLoggingInterface logger)
        {
        try
            {
            publishOne(publisher, ConfigFactKey.INSTANCE, reader.get(INSTANCE_ID), ConfigFact.Stability.EPHEMERAL);
            publishOne(publisher, ConfigFactKey.ZONE, reader.get(ZONE), ConfigFact.Stability.STABLE);
            publishOne(publisher, ConfigFactKey.REGION, reader.get(REGION), ConfigFact.Stability.STABLE);
            }
        catch (Exception e) // not on EC2, IMDS disabled, or a hop limit too low for a container
            {
            logger.warn("AWS: instance metadata not available ("+e.getClass().getSimpleName()+": "+LogSafe.text(String.valueOf(e.getMessage()))
                    +"); no facts from EC2. Not on EC2? Then switch publishFacts off.");
            }
        }

    private static void publishOne(ConfigFactsPublisher publisher, ConfigFactKey key, String value, ConfigFact.Stability stability)
        {
        if ((value != null) && !value.trim().isEmpty())
            { publisher.publish(key, value.trim(), ConfigFact.Level.CLOUD, stability); }
        }
}
//___EOF___
