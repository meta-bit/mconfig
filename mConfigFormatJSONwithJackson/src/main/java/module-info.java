
module metabit.mconfig.format.json.jackson
    {
    requires metabit.mconfig.core;
    requires tools.jackson.core;
    requires tools.jackson.databind;

    // internal, still used by TOML-with-Jackson, which builds on the JSON layer. Exported to everyone FOR NOW
    // (qualified exports fail in mixed setups, MLIB-93); end state: not exported.
    exports org.metabit.platform.support.config.impl.format.json.jackson;

    provides org.metabit.platform.support.config.interfaces.ConfigModuleInterface
            with org.metabit.platform.support.config.impl.format.json.jackson.JsonJacksonFormatModule;
    }