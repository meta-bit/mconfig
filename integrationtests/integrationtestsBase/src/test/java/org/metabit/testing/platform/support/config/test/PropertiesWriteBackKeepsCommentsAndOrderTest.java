package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Writing back into a {@code .properties} file keeps its comments and the order of its keys, with the default
 * settings ({@code COMMENTS_READING} / {@code COMMENTS_WRITING} off), unlike {@code java.util.Properties.store()}, which
 * drops comments and writes keys in hash order. Documented in "2.4 Comment Handling". Realistic input: a file as a
 * person writes it, changed through {@code put()}.
 */
class PropertiesWriteBackKeepsCommentsAndOrderTest
{
    @TempDir
    Path userDir;

    @Test
    void commentsAndOrderSurviveAPut() throws Exception
        {
        Path file = userDir.resolve("server.properties");
        Files.write(file, List.of(
                "# Server settings for the order service",
                "# maintained by ops; ask before changing",
                "",
                "# port the service listens on",
                "port=8080",
                "# keep in sync with the load balancer",
                "host=orders.internal",
                "zeta=last in hash order, first here",
                "alpha=1",
                "! timeout in seconds",
                "timeout=30",
                "# end of file"), StandardCharsets.UTF_8);

        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "COMMENT_ORDER_TEST")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(userDir.toAbsolutePath().toString()))
                .setFeature(ConfigFeature.WRITE_SYNC, true)
                .build())
            {
            Configuration cfg = factory.getConfig("server");
            cfg.put("port", "9090", ConfigScope.USER);
            cfg.put("added", "new", ConfigScope.USER);
            }

        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        String content = String.join("\n", lines);
        assertEquals(List.of(
                "# Server settings for the order service",
                "# maintained by ops; ask before changing",
                "",
                "# port the service listens on",
                "port=9090",
                "# keep in sync with the load balancer",
                "host=orders.internal",
                "zeta=last in hash order, first here",
                "alpha=1",
                "! timeout in seconds",
                "timeout=30",
                "added=new",
                "# end of file"), lines, content);
        }
}
//___EOF___
