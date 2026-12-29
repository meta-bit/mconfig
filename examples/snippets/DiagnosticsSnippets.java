package com.example.snippets;

import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.util.ConfigUtil;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.EnumSet;
import java.util.Set;

/**
 * Sources of the templates in examples/snippets.md. The parts between the snippet markers
 * are shown there word for word; a test compiles this file and compares the two.
 */
class DiagnosticsSnippets
{
    void diagnostics(ConfigFactory factory, Configuration cfg)
        {
        // snippet:start diagnostics
        // 1. every location searched, in resolution order
        for (ConfigLocation loc : factory.getSearchList())
            {
            System.out.printf("%-12s %s%n", loc.getScope(), loc.toLocationString());
            }

        // 2. every configuration actually discovered
        for (ConfigDiscoveryInfo info : factory.listAvailableConfigurations())
            {
            System.out.printf("%s @ %s (%s, scope=%s, writeable=%b)%n",
                    info.getConfigName(), info.getUri(), info.getFormatID(),
                    info.getScope(), info.isWriteable());
            }

        // 3. which layers back this one configuration
        cfg.getSourceLocations().forEach(System.out::println);

        // 4. non-fatal problems the library recorded (missing files, parse issues, permissions)
        for (ConfigEvent event : factory.getEvents())
            {
            System.out.printf("[%s] %s %s: %s%n",
                    event.getSeverity(), event.getDomain(), event.getDetailCode(), event.getMessage());
            }

        // 5. every key visible in the given scopes
        Set<String> keys = cfg.getAllConfigurationKeysFlattened(EnumSet.allOf(ConfigScope.class));

        // 6. where one value comes from
        ConfigEntry entry = cfg.getConfigEntryFromFullKey("server/port", EnumSet.allOf(ConfigScope.class));
        if (entry != null)
            {
            System.out.printf("server/port: scope=%s, location=%s%n", entry.getScope(), entry.getLocation());
            }

        // 7. every entry for that key, highest priority first: what overrides what, rejected values included
        for (ConfigEntry candidate : cfg.getEntryTrace("server/port"))
            {
            System.out.printf("%-12s %s  %s%n", candidate.getScope(), candidate.getURI(), candidate.getValidationResult());
            }

        // 8. the same as text for people: entry in use, rejected values and schema default marked, secrets redacted
        System.out.print(ConfigUtil.traceKey(cfg, "server/port"));
        // snippet:end diagnostics
        }

    void locationDirectories(ConfigFactory factory, Configuration cfg)
        {
        // snippet:start location-directory
        // directory of each file this configuration was read from
        for (ConfigLocation loc : cfg.getSourceLocations())
            {
            URI uri = loc.getURI("", null);
            if (!"file".equals(uri.getScheme()))
                { continue; }                   // JAR, environment, Vault, Kubernetes, ...: no directory
            Path path = Paths.get(uri);         // the file; a directory for mounted secrets
            Path directory = Files.isDirectory(path) ? path : path.getParent();
            System.out.printf("%-12s %s%n", loc.getScope(), directory);
            }

        // a file location in the search list is the directory itself, also one that does not exist yet
        for (ConfigLocation loc : factory.getSearchList())
            {
            URI uri = loc.getURI("", null);
            if ("file".equals(uri.getScheme()))
                { System.out.printf("%-12s %s%n", loc.getScope(), Paths.get(uri)); }
            }
        // snippet:end location-directory
        }

    ConfigFactory verboseEvents()
        {
        // snippet:start diagnostics-events
        ConfigFactory factory = ConfigFactoryBuilder.create("ACME", "demoApp")
                .setFeature(ConfigFeature.EVENTS_DETAIL_LEVEL, "VERBOSE")   // OFF | FAILURES_ONLY | NORMAL | VERBOSE
                .build();
        // snippet:end diagnostics-events
        return factory;
        }
}
//___EOF___
