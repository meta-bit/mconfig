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

import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigFeatureBase;
import org.metabit.platform.support.config.ConfigFeatureInterface;

/**
 * Configuration features for the AWS Secrets Manager configuration source.
 * Names start with {@code AWS_SECRETS_}, the prefix of the module's capability {@code aws-secrets}.
 */
public final class AwsFeatures
{
    private AwsFeatures() {}

    /**
     * The configuration name used to bootstrap AWS Secrets Manager settings.
     * Named {@code AWS_BOOTSTRAP_CONFIG_NAME} before 0.9.0.
     */
    public static final ConfigFeatureInterface BOOTSTRAP_CONFIG_NAME = new ConfigFeatureBase("AWS_SECRETS_BOOTSTRAP_CONFIG_NAME", ConfigFeature.ValueType.STRING, "aws");

    /**
     * If true, allows AWS Secrets Manager to be active even in TEST_MODE.
     * Named {@code AWS_BYPASS_TEST} before 0.9.0.
     */
    public static final ConfigFeatureInterface BYPASS_TEST = new ConfigFeatureBase("AWS_SECRETS_BYPASS_TEST", ConfigFeature.ValueType.BOOLEAN, false);

    /** all features of this module; declared through {@link AwsSecretsManagerModule}. */
    static final java.util.List<ConfigFeatureInterface> ALL = java.util.List.of(BOOTSTRAP_CONFIG_NAME, BYPASS_TEST);
}
//___EOF___
