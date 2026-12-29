module metabit.mconfig.tools
    {
    requires java.base;
    requires metabit.mconfig.core;
    requires metabit.mconfig.schema;
    requires metabit.mconfig.source.jar;
    requires metabit.mconfig.source.filesystem;
    requires metabit.mconfig.source.envvar;
    requires metabit.mconfig.source.winregistry;
    requires metabit.mconfig.source.mounted.secrets; // --secrets-dir sets MOUNTED_SECRETS_DIRECTORIES (MLIB-204)
    requires metabit.mconfig.format.javaproperties;
    requires metabit.mconfig.format.ini;
    requires metabit.mconfig.format.json.jackson;
    requires metabit.mconfig.format.yaml.snakeyaml;
    requires metabit.mconfig.format.toml;
    requires metabit.mconfig.util;
    requires metabit.mconfig.logging.slf4j;
    requires info.picocli;
    requires tools.jackson.databind;
    requires org.yaml.snakeyaml;
    requires tools.jackson.dataformat.toml;
    opens org.metabit.platform.support.config.tool to info.picocli;
    }
