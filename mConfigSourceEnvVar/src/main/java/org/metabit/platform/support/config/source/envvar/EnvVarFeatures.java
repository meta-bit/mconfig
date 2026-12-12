package org.metabit.platform.support.config.source.envvar;

import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigFeatureBase;
import org.metabit.platform.support.config.ConfigFeatureInterface;

/**
 * Configuration features for the environment-variable source.
 */
public final class EnvVarFeatures
{
    private EnvVarFeatures() {}

    /**
     * Whether the real environment is read in test mode. Default: true.
     * The environment is set by whoever starts the tests (a CI job, a container), so it is part of the test
     * environment. Set to false to keep variables exported in a developer's shell out of the tests; variables set
     * with {@code ConfigFactoryBuilder.setTestEnvironment()} are read in test mode either way, on top of the real
     * environment or alone. Can be set in code or in the component's {@code mconfig.properties}.
     */
    public static final ConfigFeatureInterface REAL_ENVIRONMENT_IN_TEST_MODE =
            new ConfigFeatureBase("ENVVAR_REAL_ENVIRONMENT_IN_TEST_MODE", ConfigFeature.ValueType.BOOLEAN, null, Boolean.TRUE, ConfigFeature.SettingLevel.COMPONENT);

    /** all features of this module; declared through {@link EnvVarModule}. */
    static final java.util.List<ConfigFeatureInterface> ALL = java.util.List.of(REAL_ENVIRONMENT_IN_TEST_MODE);
}
//___EOF___
