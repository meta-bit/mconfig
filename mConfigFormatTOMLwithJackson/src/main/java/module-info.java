import org.metabit.platform.support.config.impl.format.toml.jackson.TomlJacksonFormatModule;

module metabit.mconfig.format.toml.jackson
    {
    requires metabit.mconfig.format.json.jackson;
    requires transitive metabit.mconfig.core;
    requires tools.jackson.core;
    requires tools.jackson.databind;
    requires tools.jackson.dataformat.toml;

    // not exported (MLIB-93): internal, found through the module descriptor

    provides org.metabit.platform.support.config.interfaces.ConfigModuleInterface
            with TomlJacksonFormatModule;
    }
