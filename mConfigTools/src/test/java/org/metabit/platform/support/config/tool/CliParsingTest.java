package org.metabit.platform.support.config.tool;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigScope;
import picocli.CommandLine;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class CliParsingTest
{
    @Test
    void testGetScopeParsingCaseInsensitive()
    {
        Main main = new Main();
        CommandLine cmd = new CommandLine(main);
        cmd.setCaseInsensitiveEnumValuesAllowed(true);

        CommandLine.ParseResult result = cmd.parseArgs(
                "get",
                "myco:myapp:myconfig",
                "mykey",
                "--scope",
                "user,HOST"
        );

        CommandLine.ParseResult sub = result.subcommand();
        assertNotNull(sub);

        ConfigScope[] scopes = sub.matchedOptionValue("--scope", null);
        assertNotNull(scopes);
        assertEquals(2, scopes.length);
        assertTrue(Arrays.asList(scopes).contains(ConfigScope.USER));
        assertTrue(Arrays.asList(scopes).contains(ConfigScope.HOST));
        }

    @Test
    void testOutputFormatYamlTomlParsing()
    {
        Main main = new Main();
        CommandLine cmd = new CommandLine(main);
        cmd.setCaseInsensitiveEnumValuesAllowed(true);

        CommandLine.ParseResult yamlResult = cmd.parseArgs("get", "myco:myapp:myconfig:mykey", "-f", "yaml");
        CommandLine.ParseResult yamlSub = yamlResult.subcommand();
        assertEquals(Main.OutputFormat.YAML, yamlSub.matchedOptionValue("-f", null));

        CommandLine.ParseResult tomlResult = cmd.parseArgs("get", "myco:myapp:myconfig:mykey", "-f", "Toml");
        CommandLine.ParseResult tomlSub = tomlResult.subcommand();
        assertEquals(Main.OutputFormat.TOML, tomlSub.matchedOptionValue("-f", null));
        }

    private static Main.ConfigContext context(String shortened, String company, String application, boolean configNameExpected)
        {
        Main main = new Main();
        main.shortened = shortened;
        CommonOptions opts = new CommonOptions();
        opts.company = company;
        opts.application = application;
        return new Main.ConfigContext(main, opts, configNameExpected);
        }

    @Test
    void singleWordIsConfigNameWhenCompanyAndApplicationAreKnown()
        {
        Main.ConfigContext ctx = context("mailer", "acme", "shop", true);
        assertEquals("acme", ctx.company);
        assertEquals("shop", ctx.application);
        assertEquals("mailer", ctx.configName);

        Main.ConfigContext withKey = context("mailer@smtp/port", "acme", "shop", true);
        assertEquals("shop", withKey.application);
        assertEquals("mailer", withKey.configName);
        assertEquals("smtp/port", withKey.key);
        }

    @Test
    void singleWordStaysApplicationOtherwise()
        {
        // list and search-paths take no configuration name
        assertEquals("mailer", context("mailer", "acme", "shop", false).application);
        // company or application not known: the word is the application, as before
        assertEquals("mailer", context("mailer", null, "shop", true).application);
        assertEquals("mailer", context("mailer", "acme", null, true).application);
        // more than one segment is unaffected
        Main.ConfigContext full = context("other:app:cfg", "acme", "shop", true);
        assertEquals("other", full.company);
        assertEquals("app", full.application);
        assertEquals("cfg", full.configName);
        }
}
