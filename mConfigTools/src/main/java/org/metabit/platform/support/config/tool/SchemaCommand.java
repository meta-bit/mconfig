package org.metabit.platform.support.config.tool;

import picocli.CommandLine;
import picocli.CommandLine.Command;

import java.util.concurrent.Callable;

/** {@code mconfig schema ...}: commands working on schema files. */
@Command(name = "schema", description = "Work with schema files (<config>.mconfig-schema.json).", mixinStandardHelpOptions = true,
        subcommands = {SchemaCheckCommand.class})
public class SchemaCommand implements Callable<Integer>
{
    @CommandLine.Spec
    CommandLine.Model.CommandSpec spec;

    @Override
    public Integer call()
        {
        spec.commandLine().usage(System.out);
        return 0;
        }
}
//___EOF___
