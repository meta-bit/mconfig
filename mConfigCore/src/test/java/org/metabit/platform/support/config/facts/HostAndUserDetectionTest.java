package org.metabit.platform.support.config.facts;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * host and user detection (moved from core's internal {@code HostNameResolver} in 0.9.2). The host name is determined
 * without failing: where the host cannot resolve its own name, the factory start went down with UnknownHostException
 * before 0.9.0 (MLIB-138).
 */
class HostAndUserDetectionTest
{
    /** a machine made by the test: files, environment variables, name resolution */
    private static final class FakeMachine implements HostDetection.Environment
        {
        final Map<String, String> files     = new HashMap<>();
        final Map<String, String> variables = new HashMap<>();
        String                    resolved;
        final List<String>        asked     = new ArrayList<>();

        @Override
        public String firstLine(Path file)
            {
            asked.add(file.toString().replace('\\', '/'));
            return files.get(file.toString().replace('\\', '/'));
            }

        @Override
        public String environmentVariable(String name)
            {
            asked.add("$"+name);
            return variables.get(name);
            }

        @Override
        public String localHostName()
            {
            asked.add("resolve");
            if ("FAIL".equals(resolved))
                { throw new IllegalStateException("lookup failed"); }
            return resolved;
            }
        }

    @Test
    void candidatesInOrderFirstUsableWins()
        {
        FakeMachine machine = new FakeMachine();
        machine.files.put("/etc/hostname", " box-1\n");
        machine.variables.put("COMPUTERNAME", "OTHER");
        assertEquals("box-1", HostDetection.hostName(machine));
        assertEquals(List.of("/proc/sys/kernel/hostname", "/etc/hostname"), machine.asked, "stops at the first usable one; no name resolution");
        }

    @Test
    void nameResolutionIsTheLastResort()
        {
        FakeMachine machine = new FakeMachine();
        machine.resolved = "box-2.example.com";
        assertEquals("box-2.example.com", HostDetection.hostName(machine));
        assertEquals(List.of("/proc/sys/kernel/hostname", "/etc/hostname", "$COMPUTERNAME", "resolve"), machine.asked);
        }

    @Test
    void unusableOrFailingCandidatesAreSkippedAndNothingUsableGivesNull()
        {
        FakeMachine machine = new FakeMachine();
        machine.files.put("/proc/sys/kernel/hostname", "  ");
        machine.files.put("/etc/hostname", "bad\u0000name");
        machine.variables.put("COMPUTERNAME", "a/b");
        machine.resolved = "FAIL";
        assertNull(HostDetection.hostName(machine));
        }

    @Test
    void dotSegmentsAreNotHostNames()
        {
        assertFalse(HostDetection.isUsable("."));
        assertFalse(HostDetection.isUsable(" ..\n"));
        assertFalse(HostDetection.isUsable(null));
        assertTrue(HostDetection.isUsable("box-1.example.com"));
        FakeMachine machine = new FakeMachine();
        machine.files.put("/proc/sys/kernel/hostname", "..");
        machine.files.put("/etc/hostname", ".");
        machine.variables.put("COMPUTERNAME", "box-1");
        assertEquals("box-1", HostDetection.hostName(machine));
        }

    @Test
    void userName()
        {
        Map<String, String> props = new HashMap<>();
        assertNull(UserDetection.userName(props::get), "minimal environments may lack user.name");
        props.put("user.name", "  ");
        assertNull(UserDetection.userName(props::get));
        props.put("user.name", " svc-app ");
        assertEquals("svc-app", UserDetection.userName(props::get));
        }

    /**
     * the detection classes work on their own: no factory, no builder, no settings, only the classes of this package
     * (author's question, 2026-12-28: usable without instantiating all of mConfig).
     */
    @Test
    void usableWithoutBuildingMConfig()
        {
        assertNotEquals(OperatingSystem.INVALID, PlatformDetection.operatingSystem());
        assertDoesNotThrow(()->{ HostDetection.hostName(); }); // may be null on an isolated machine, never an exception
        assertEquals(System.getProperty("user.name").trim(), UserDetection.userName());
        assertDoesNotThrow(()->LaunchDetection.command(LaunchDetection.system()));
        }
}
//___EOF___
