
module metabit.mconfig.format.yaml.snakeyaml
    {
    requires metabit.mconfig.core;
    requires org.yaml.snakeyaml;

    // not exported (MLIB-93): internal, found through the module descriptor

    provides org.metabit.platform.support.config.interfaces.ConfigModuleInterface
            with org.metabit.platform.support.config.impl.format.yaml.snakeyaml.YamlSnakeYamlFormatModule;
    }
