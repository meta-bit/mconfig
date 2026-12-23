package org.metabit.testing.platform.support.config.test.formats;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The recipe in "2.4 Comment Handling" for keeping comments in YAML and TOML files with the Jackson modules on the
 * class path (as with {@code mconfigstandard}): add the SnakeYAML and native TOML modules and switch the Jackson ones
 * off with {@code DISABLED_MODULE_IDS}. Default format priorities otherwise. Realistic input: files as a person writes
 * them, changed through {@code put()}.
 */
class CommentKeepingModulesRecipeTest
{
    @TempDir
    Path userDir;

    private ConfigFactory factory(boolean recipe) throws ConfigCheckedException
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "CommentRecipeIT")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(userDir.toAbsolutePath().toString()))
                .setFeature(ConfigFeature.WRITE_SYNC, true);
        if (recipe)
            { builder.setFeature(ConfigFeature.DISABLED_MODULE_IDS, List.of("format-yaml-jackson", "format-toml-jackson")); }
        return builder.build();
        }

    private String putAndRead(boolean recipe, String fileName, List<String> content) throws Exception
        {
        Path file = userDir.resolve(fileName);
        Files.write(file, content, StandardCharsets.UTF_8);
        String config = fileName.substring(0, fileName.indexOf('.'));
        try (ConfigFactory factory = factory(recipe))
            {
            factory.getConfig(config).put("server/zeta", "zz", ConfigScope.USER);
            }
        return Files.readString(file, StandardCharsets.UTF_8);
        }

    @Test
    void yamlKeepsCommentsWithTheRecipe() throws Exception
        {
        String written = putAndRead(true, "svc.yaml", List.of(
                "# service settings",
                "server:",
                "  # port the service listens on",
                "  port: 8080",
                "  zeta: z"));
        assertTrue(written.contains("# service settings"), written);
        assertTrue(written.contains("# port the service listens on"), written);
        assertTrue(written.contains("zeta: zz"), written);
        }

    @Test
    void tomlKeepsCommentsWithTheRecipe() throws Exception
        {
        String written = putAndRead(true, "svc.toml", List.of(
                "[server]",
                "# port the service listens on",
                "port = 8080",
                "zeta = \"z\""));
        assertTrue(written.contains("# port the service listens on"), written);
        assertTrue(written.contains("zeta = \"zz\""), written);
        }

    @Test
    void controlWithoutTheRecipeYamlCommentsAreLost() throws Exception
        {
        String written = putAndRead(false, "ctl.yaml", List.of(
                "# service settings",
                "server:",
                "  # port the service listens on",
                "  port: 8080",
                "  zeta: z"));
        assertFalse(written.contains("# port the service listens on"),
                "without the recipe the Jackson module writes the file; if this fails, update 2.4: "+written);
        }
}
//___EOF___
