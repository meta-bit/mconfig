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
package org.metabit.platform.support.config.source.zookeeper;

import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigFeatureBase;
import org.metabit.platform.support.config.ConfigFeatureInterface;

/**
 * mConfig settings (features) of the ZooKeeper storage. The connection itself (connect string, root path, timeouts,
 * retries) is configured in the bootstrap configuration ({@code zookeeper} by default), whose schema the module
 * bundles. Before 0.9.0 these were also settings ({@code ZOOKEEPER_CONNECT_STRING}, {@code ZOOKEEPER_ROOT_PATH},
 * {@code ZOOKEEPER_SESSION_TIMEOUT_MS}, {@code ZOOKEEPER_RETRY_BASE_SLEEP_MS}, {@code ZOOKEEPER_RETRY_MAX_RETRIES});
 * they are removed.
 */
public final class ZooKeeperFeatures
{
    private ZooKeeperFeatures() {}

    /**
     * The name of the bootstrap configuration the connection settings are read from.
     */
    public static final ConfigFeatureInterface BOOTSTRAP_CONFIG_NAME = new ConfigFeatureBase("ZOOKEEPER_BOOTSTRAP_CONFIG_NAME", ConfigFeature.ValueType.STRING, "zookeeper");

    /**
     * If true, allows ZooKeeper to be active even in TEST_MODE.
     */
    public static final ConfigFeatureInterface BYPASS_TEST = new ConfigFeatureBase("ZOOKEEPER_BYPASS_TEST", ConfigFeature.ValueType.BOOLEAN, false);

    /** all features of this module; declared through {@link ZooKeeperModule}. */
    static final java.util.List<ConfigFeatureInterface> ALL = java.util.List.of(BOOTSTRAP_CONFIG_NAME, BYPASS_TEST);
}
//___EOF___
