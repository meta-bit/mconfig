
module metabit.mconfig.format.yaml.jackson
    {
    requires metabit.mconfig.core;
    requires tools.jackson.core;
    requires tools.jackson.databind;
    requires tools.jackson.dataformat.yaml;

    // not exported (MLIB-93): internal, found through the module descriptor

    provides org.metabit.platform.support.config.interfaces.ConfigModuleInterface
            with org.metabit.platform.support.config.impl.format.yaml.jackson.YamlJacksonFormatModule;
    }
