import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.schema.impl.ext.SchemaModule;

module metabit.mconfig.schema
    {
    requires transitive metabit.mconfig.core;

    // schema.impl.ext has no users outside this module and is not exported (MLIB-93).
    // The JSON stream parser is internal, still used by AWS and Kubernetes. Exported to everyone FOR NOW
    // (qualified exports fail in mixed setups, MLIB-93); end state: not exported.
    exports org.metabit.library.format.json;

    provides ConfigModuleInterface with SchemaModule;
    }
