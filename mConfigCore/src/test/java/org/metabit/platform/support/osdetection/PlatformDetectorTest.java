package org.metabit.platform.support.osdetection;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.facts.PlatformDetection;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * the deprecated detector forwards to {@link PlatformDetection} (0.9.2); the detection itself is tested in
 * {@code facts.PlatformDetectionTest}. Removed with the package by 0.9.10.
 */
@SuppressWarnings("deprecation")
class PlatformDetectorTest
{
    @Test
    void forwardsToPlatformDetection()
        {
        assertEquals(OperatingSystem.of(PlatformDetection.operatingSystem()), new PlatformDetector().getOs());
        assertEquals(OperatingSystem.MACOS, PlatformDetector.getOSFromName("Mac OS X", "OpenJDK 64-Bit Server VM", "Eclipse Adoptium"));
        assertEquals(OperatingSystem.ANDROID, PlatformDetector.getOSFromName("Linux", "Dalvik", null));
        assertEquals(OperatingSystem.INVALID, PlatformDetector.getOSFromName(null, null, null));
        int width = PlatformDetector.checkOSandDetectBitType();
        assertEquals(true, (width == 64) || (width == 32) || (width == -2), String.valueOf(width));
        }
}
//___EOF___
