module org.metabit.testing.platform.support.config.test.integrationtestJackson
    {
    requires metabit.mconfig.core;
    requires metabit.mconfig.source.filesystem; // FilesystemFeatures (since 0.9.2; ConfigFeature before)
    requires metabit.mconfig.util;
    requires metabit.mconfig.format.json.jackson;
    requires metabit.mconfig.format.yaml.jackson;
    requires metabit.mconfig.mapper;
    }