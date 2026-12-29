package org.metabit.platform.support.config.impl.logging;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.impl.ConfigFactorySettings;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * the redirect target's log file: the write goes to a regular file (a symbolic link counts as what it points to),
 * whichever way the target arrived. Relative paths are resolved against the working directory, and the resolved path
 * is logged once at INFO.
 */
class InternalLoggerTargetTest
{
    @Test
    void absoluteFileIsCreatedAndAppendedTo(@TempDir Path tmp) throws Exception
        {
        Path log = tmp.resolve("mconfig.log");
        InternalLogger first = new InternalLogger("file:"+log.toAbsolutePath());
        assertTrue(first.init(new ConfigFactorySettings()), String.valueOf(first.getInitProblem()));
        assertNull(first.getInitProblem());
        first.warn("one");
        first.exit();
        InternalLogger second = new InternalLogger("file:"+log.toAbsolutePath());
        assertTrue(second.init(new ConfigFactorySettings()));
        second.warn("two");
        second.exit();
        String content = read(log);
        assertTrue(content.contains("one") && content.contains("two"), "appended, not replaced: "+content);
        }

    @Test
    void relativePathIsResolvedAndTheResolvedPathLogged() throws Exception
        {
        Path relative = Paths.get("target/internal-logger-relative.log");
        Files.deleteIfExists(relative);
        try
            {
            InternalLogger logger = new InternalLogger("file:"+relative);
            assertTrue(logger.init(new ConfigFactorySettings()), String.valueOf(logger.getInitProblem()));
            assertNull(logger.getInitProblem());
            logger.exit();
            String content = read(relative);
            assertTrue(content.contains("[INFO] mConfig log file "+relative.toAbsolutePath()), "the resolved path is logged: "+content);
            }
        finally
            {
            Files.deleteIfExists(relative);
            }
        }

    @Test
    void dotDotIsAccepted(@TempDir Path tmp) throws Exception
        {
        Files.createDirectories(tmp.resolve("sub"));
        Path withDotDot = tmp.toAbsolutePath().resolve("sub").resolve("..").resolve("up.log");
        InternalLogger logger = new InternalLogger("file:"+withDotDot);
        assertTrue(logger.init(new ConfigFactorySettings()), String.valueOf(logger.getInitProblem()));
        logger.exit();
        assertTrue(Files.isRegularFile(tmp.resolve("up.log")));
        }

    @Test
    void symbolicLinkToARegularFileIsAccepted(@TempDir Path tmp) throws Exception
        {
        Path real = Files.createFile(tmp.resolve("real.log"));
        Path link;
        try
            { link = Files.createSymbolicLink(tmp.resolve("link.log"), real); }
        catch (UnsupportedOperationException | java.io.IOException e) // e.g. Windows without the privilege
            {
            assumeTrue(false, "symbolic links not available: "+e);
            return;
            }
        InternalLogger logger = new InternalLogger("file:"+link.toAbsolutePath());
        assertTrue(logger.init(new ConfigFactorySettings()), String.valueOf(logger.getInitProblem()));
        logger.warn("through the link");
        logger.exit();
        assertTrue(read(real).contains("through the link"));
        }

    @Test
    void existingNonRegularFileIsRefused(@TempDir Path tmp)
        {
        InternalLogger logger = new InternalLogger("file:"+tmp.toAbsolutePath());
        assertFalse(logger.init(new ConfigFactorySettings()));
        assertTrue(logger.getInitProblem().contains("not a regular file"), logger.getInitProblem());
        }

    @Test
    void emptyFileNameIsRefused()
        {
        InternalLogger logger = new InternalLogger("file:");
        assertFalse(logger.init(new ConfigFactorySettings()));
        assertNotNull(logger.getInitProblem());
        }

    @Test
    void unknownTargetFallsBackToStderrWithANote()
        {
        InternalLogger logger = new InternalLogger("FILE:/tmp/x.log");
        assertTrue(logger.init(new ConfigFactorySettings()), "unchanged: an unknown target still means stderr");
        assertTrue(logger.getInitProblem().contains("stderr is used"), logger.getInitProblem());
        }

    @Test
    void knownStreamTargetsHaveNoProblem()
        {
        for (String target : new String[]{"stdout", "stderr", "quiet"})
            {
            InternalLogger logger = new InternalLogger(target);
            assertTrue(logger.init(new ConfigFactorySettings()), target);
            assertNull(logger.getInitProblem(), target);
            }
        }

    private static String read(Path file) throws Exception
        {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        }
}
//___EOF___
