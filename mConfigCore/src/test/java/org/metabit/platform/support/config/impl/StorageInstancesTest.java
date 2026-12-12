package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.StorageInstanceSpec;
import org.metabit.platform.support.config.interfaces.SecretType;
import org.metabit.platform.support.config.spi.BasicSecretValue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * sharing rule D for storage instances (MLIB-170): unnamed specs share by equal parameters (credentials included),
 * named ones by name; one name with different parameters is refused.
 */
class StorageInstancesTest
{
    private final List<String>         log      = new ArrayList<>();
    private final RecordingProvider    provider = new RecordingProvider("sit", log);
    private final StorageInstances     registry = new StorageInstances();

    private static StorageInstanceSpec.Builder spec() { return StorageInstanceSpec.builder("sit"); }

    private static BasicSecretValue secret(String s) { return new BasicSecretValue(s.getBytes(StandardCharsets.UTF_8), SecretType.PLAIN_TEXT); }

    @Test
    void unnamedEqualSpecsShareOneInstance()
        {
        StorageInstances.Entry a = registry.obtain(spec().parameter("endpoint", "a").parameter("token", secret("t1")).build(), provider, null, true);
        StorageInstances.Entry b = registry.obtain(spec().parameter("endpoint", "a").parameter("token", secret("t1")).build(), provider, null, false);
        assertSame(a, b, "equal parameters, credentials equal by content: one instance");
        assertEquals(1, registry.entries().size());
        assertTrue(a.defaultInstance, "the entry keeps where it came from first");
        }

    @Test
    void unnamedSpecsWithOtherCredentialsDoNotShare()
        {
        StorageInstances.Entry a = registry.obtain(spec().parameter("endpoint", "a").parameter("token", secret("t1")).build(), provider, null, true);
        StorageInstances.Entry b = registry.obtain(spec().parameter("endpoint", "a").parameter("token", secret("t2")).build(), provider, null, false);
        assertNotSame(a.instance, b.instance, "same address, other credentials: may see other data");
        assertEquals(2, registry.entries().size());
        }

    @Test
    void namedSpecsShareByName()
        {
        StorageInstances.Entry a = registry.obtain(spec().name("main").parameter("endpoint", "a").build(), provider, null, false);
        StorageInstances.Entry b = registry.obtain(spec().name("main").parameter("endpoint", "a").build(), provider, null, false);
        StorageInstances.Entry c = registry.obtain(spec().parameter("endpoint", "a").build(), provider, null, false);
        assertSame(a, b);
        assertNotSame(a, c, "a named and an unnamed spec are different instances");
        }

    @Test
    void oneNameWithOtherParametersIsRefused()
        {
        registry.obtain(spec().name("main").parameter("endpoint", "a").build(), provider, null, false);
        ConfigException e = assertThrows(ConfigException.class,
                ()->registry.obtain(spec().name("main").parameter("endpoint", "b").parameter("token", secret("hunter2")).build(), provider, null, false));
        assertEquals(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID, e.getReason());
        assertFalse(e.getMessage().contains("hunter2"), "parameters are not named in the message");
        assertEquals(1, registry.entries().size(), "nothing created for the refused spec");
        }

    @Test
    void checkNamedConflictsBeforeCreation()
        {
        List<StorageInstanceSpec> specs = Arrays.asList(spec().name("x").parameter("p", 1).build(), spec().parameter("p", 2).build(),
                spec().name("x").parameter("p", 1).build());
        StorageInstances.checkNamedConflicts(specs); // equal under one name: fine
        List<StorageInstanceSpec> conflicting = Arrays.asList(spec().name("x").parameter("p", 1).build(), spec().name("x").parameter("p", 2).build());
        assertThrows(ConfigException.class, ()->StorageInstances.checkNamedConflicts(conflicting));
        List<StorageInstanceSpec> otherProvider = Arrays.asList(spec().name("x").parameter("p", 1).build(),
                StorageInstanceSpec.builder("other").name("x").parameter("p", 2).build());
        StorageInstances.checkNamedConflicts(otherProvider); // names are per provider
        }

    @Test
    void closeAllClosesLastCreatedFirstAndErasesCredentials()
        {
        BasicSecretValue token = secret("t1");
        registry.obtain(spec().parameter("endpoint", "a").build(), provider, null, true);
        registry.obtain(spec().parameter("endpoint", "b").parameter("token", token).build(), provider, null, false);
        log.clear();
        registry.closeAll(null);
        assertEquals(Arrays.asList("close sit {endpoint=b, token=[REDACTED]}", "close sit {endpoint=a}"), log);
        for (byte x : token.getValue())
            { assertEquals(0, x, "the spec's credentials are erased when the factory closes"); }
        assertTrue(registry.entries().isEmpty());
        }

    @Test
    void removedEntryIsNotSharedAnyMore()
        {
        StorageInstanceSpec s = spec().parameter("endpoint", "a").build();
        StorageInstances.Entry a = registry.obtain(s, provider, null, true);
        registry.remove(a);
        StorageInstances.Entry b = registry.obtain(s, provider, null, false);
        assertNotSame(a.instance, b.instance, "a refused instance is not handed out again");
        }
}
//___EOF___
