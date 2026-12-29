package org.metabit.platform.support.config.facts;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * the operating system from the Java system properties, with the values real JVMs report (moved from
 * {@code osdetection.PlatformDetectorTest} in 0.9.2). Before 0.9.2 macOS ("Mac OS X"), the BSDs and Solaris came out
 * INVALID, so mConfig used its fallback search paths there, and Android ("Linux") was never told apart from Linux.
 */
class PlatformDetectionTest
{
    private static final String HOTSPOT = "OpenJDK 64-Bit Server VM";
    private static final String VENDOR  = "Eclipse Adoptium";

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
            "Mac OS X,              MACOS",
            "macOS,                 MACOS",
            "Windows 11,            WINDOWS",
            "Windows Server 2022,   WINDOWS",
            "Windows 10,            WINDOWS",
            "Windows NT (unknown),  WINDOWS",
            "iOS,                   IOS",
            "iOS Simulator,         IOS",
            "Linux,                 LINUX",
            "FreeBSD,               FREEBSD",
            "OpenBSD,               OPENBSD",
            "NetBSD,                NETBSD",
            "DragonFly,             DRAGONFLY",
            "SunOS,                 SOLARIS",
            "Solaris,               SOLARIS",
            "AIX,                   AIX",
            "HP-UX,                 HP_UX",
            "z/OS,                  Z_OS",
            "OS/400,                IBM_I",
            "QNX,                   QNX",
            "Haiku,                 HAIKU",
            "'',                    INVALID"})
    void osName(String osName, OperatingSystem expected)
        {
        assertEquals(expected, PlatformDetection.operatingSystem(osName, HOTSPOT, VENDOR));
        }

    /** Android reports os.name "Linux"; its VM (Dalvik, also on ART) and vendor tell it apart */
    @Test
    void androidByItsVm()
        {
        assertEquals(OperatingSystem.ANDROID, PlatformDetection.operatingSystem("Linux", "Dalvik", "The Android Project"));
        assertEquals(OperatingSystem.ANDROID, PlatformDetection.operatingSystem("Linux", "Dalvik", null));
        assertEquals(OperatingSystem.ANDROID, PlatformDetection.operatingSystem("Linux", null, "The Android Project"));
        assertEquals(OperatingSystem.LINUX, PlatformDetection.operatingSystem("Linux", HOTSPOT, "Termux"), "a desktop VM on Linux stays Linux");
        }

    /**
     * names that contain another system's pattern, or do not tell two systems apart, are not guessed: "darwin" contains
     * "win" and was reported on iOS as well as macOS; "minix", "digital unix" contain "nix"; "gnu/kfreebsd" contains
     * "freebsd"
     */
    @ParameterizedTest(name = "{0} -> INVALID")
    @CsvSource({"Darwin", "darwin", "Minix", "Digital Unix", "GNU", "GNU/kFreeBSD", "BeOS"})
    void ambiguousOrUnknownNamesAreInvalid(String osName)
        {
        assertEquals(OperatingSystem.INVALID, PlatformDetection.operatingSystem(osName, HOTSPOT, VENDOR));
        }

    /** the systems from 260 on have names of their own (getName() indexed a table by value before) */
    @Test
    void namesOfTheNewSystems()
        {
        assertEquals(260, OperatingSystem.AIX.getValue());
        assertEquals(265, OperatingSystem.HAIKU.getValue());
        assertEquals("HP-UX", OperatingSystem.HP_UX.getName());
        assertEquals("z/OS", OperatingSystem.Z_OS.getName());
        assertEquals("IBM i", OperatingSystem.IBM_I.getName());
        assertEquals("4_4BSD", OperatingSystem.BSD4_4.getName());
        assertEquals("ARM TRUSTED FIRMWARE", OperatingSystem.ARM_TRUSTED_FIRMWARE.getName());
        assertEquals(OperatingSystem.HP_UX, OperatingSystem.fromName("hp_ux"));
        }

    @Test
    void nullsAreInvalidNotAnError()
        {
        assertEquals(OperatingSystem.INVALID, PlatformDetection.operatingSystem((String) null, null, null));
        assertEquals(OperatingSystem.INVALID, PlatformDetection.operatingSystem(name->null));
        assertEquals(0, PlatformDetection.addressWidth(name->null));
        }

    /** an environment of its own: a test (or another program) decides what is read */
    @Test
    void environmentIsReplaceable()
        {
        Map<String, String> props = new HashMap<>();
        props.put("os.name", "Mac OS X");
        props.put("os.arch", "aarch64");
        assertEquals(OperatingSystem.MACOS, PlatformDetection.operatingSystem(props::get));
        assertEquals(64, PlatformDetection.addressWidth(props::get));
        props.put("os.arch", "x86");
        assertEquals(32, PlatformDetection.addressWidth(props::get));
        }

    /** this machine: whatever it is, it is detected (the build runs on Linux, macOS and Windows) */
    @Test
    void currentPlatformIsDetected()
        {
        assertNotEquals(OperatingSystem.INVALID, PlatformDetection.operatingSystem(), System.getProperty("os.name"));
        }

    /** ELF had UNITY's value (20) until 0.9.2; U-Boot's table, which the enum follows, has 29 */
    @Test
    void elfHasItsOwnValue()
        {
        assertEquals(29, OperatingSystem.ELF.getValue());
        assertEquals("ELF", OperatingSystem.ELF.getName());
        assertEquals("UNITY", OperatingSystem.UNITY.getName());
        }

    /** the fact's value is an enum name, in any case */
    @Test
    void fromName()
        {
        assertEquals(OperatingSystem.WINDOWS, OperatingSystem.fromName("windows"));
        assertEquals(OperatingSystem.MACOS, OperatingSystem.fromName(" MACOS "));
        assertEquals(OperatingSystem.INVALID, OperatingSystem.fromName("BeOS"));
        assertEquals(OperatingSystem.INVALID, OperatingSystem.fromName(null));
        }

    /**
     * the moved enums keep the whole list (the platforms to be supported, U-Boot IDs): every constant of the deprecated
     * types exists here with the same number and name, and nothing was dropped (the values added in 0.9.2 are in both).
     */
    @SuppressWarnings("deprecation")
    @Test
    void movedEnumsKeepTheWholeList()
        {
        org.metabit.platform.support.osdetection.OperatingSystem[] oldOs = org.metabit.platform.support.osdetection.OperatingSystem.values();
        assertEquals(oldOs.length, OperatingSystem.values().length);
        for (org.metabit.platform.support.osdetection.OperatingSystem old : oldOs)
            {
            OperatingSystem moved = OperatingSystem.valueOf(old.name());
            assertEquals(old.getValue(), moved.getValue(), old.name());
            assertEquals(old.getName(), moved.getName(), old.name());
            assertSame(old, org.metabit.platform.support.osdetection.OperatingSystem.of(moved));
            }
        org.metabit.platform.support.osdetection.CPUArchitecture[] oldCpu = org.metabit.platform.support.osdetection.CPUArchitecture.values();
        assertEquals(oldCpu.length, CPUArchitecture.values().length);
        for (org.metabit.platform.support.osdetection.CPUArchitecture old : oldCpu)
            {
            CPUArchitecture moved = CPUArchitecture.valueOf(old.name());
            assertEquals(old.getValue(), moved.getValue(), old.name());
            assertEquals(old.getName(), moved.getName(), old.name());
            }
        }
}
//___EOF___
