/*
 * Copyright (c) 2018-2026 metabit GmbH.
 * Licensed under the mConfig Design Integrity License (v0.7.26 - 1.0.0-pre),
 * based on the Polyform Shield License 1.0.0.
 * See mConfigCore/LICENSE.md for details.
 */

package org.metabit.platform.support.osdetection;

import org.metabit.platform.support.config.facts.PlatformDetection;

/**
 * @author jwilkes
 * @deprecated since 0.9.2: use {@link PlatformDetection} (same detection), or, within mConfig, the fact {@code os}
 * ({@code ConfigFactory.getFacts()}), which code may have asserted. Forwards to {@link PlatformDetection}; removed by
 * 0.9.10.
 */
@Deprecated
public class PlatformDetector
{
OperatingSystem os;
CPUArchitecture cpuArchitecture;
int             wordWidth;


public PlatformDetector()
    {
    detectCurrentPlatform();
    }

/**
 * maps the Java system properties to an operating system; see
 * {@link PlatformDetection#operatingSystem(String, String, String)}.
 *
 * @param osName   the value of {@code os.name}; may be null
 * @param vmName   the value of {@code java.vm.name}; may be null
 * @param vmVendor the value of {@code java.vendor}; may be null
 * @return the operating system; {@link OperatingSystem#INVALID} if none matches
 * @since 0.9.2 (package-private, for tests)
 */
static OperatingSystem getOSFromName(String osName, String vmName, String vmVendor)
    {
    return OperatingSystem.of(PlatformDetection.operatingSystem(osName, vmName, vmVendor));
    }

/**
 * @return 64 or 32; -2 if not known
 */
public static int checkOSandDetectBitType()
    {
    int width = PlatformDetection.addressWidth(PlatformDetection.system());
    return (width == 0) ? -2 : width;
    }

/**
 * <p>Getter for the field <code>os</code>.</p>
 */
public OperatingSystem getOs()
    {
    return os;
    }

void detectCurrentPlatform()
    {
    os = OperatingSystem.of(PlatformDetection.operatingSystem());
    }
}
//___EOF___
