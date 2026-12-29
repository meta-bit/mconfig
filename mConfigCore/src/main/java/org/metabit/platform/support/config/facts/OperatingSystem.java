/*
 * Copyright (c) 2018-2026 metabit GmbH.
 * Licensed under the mConfig Design Integrity License (v0.7.26 - 1.0.0-pre),
 * based on the Polyform Shield License 1.0.0.
 * See mConfigCore/LICENSE.md for details.
 */

package org.metabit.platform.support.config.facts;

import java.util.Locale;

/**
 * Operating Systems.
 * A list that tries to be complete, at least for practical purposes
 * from the year 2020 onward, and including some
 * historical systems, as well as many embedded ones.
 * Numerical values chosen to be compatible with "U-Boot" bootloader numeric IDs.
 * see IH_OS_* in https://github.com/u-boot/u-boot/blob/master/include/image.h
 * for values below 256. U-Boot's table is the OS tag of a boot image, set when the image is built; it has no entry for
 * the systems from 256 on, so they have numbers of their own: 256 to 259 the desktop and mobile systems, from 260 on
 * further systems Java runs on (since 0.9.2).
 * <p>
 * The list shows the goal: the platforms mConfig is meant to support, embedded ones included, not only those it
 * detects today ({@link PlatformDetection}). Since 0.9.2 in this package (before:
 * {@code org.metabit.platform.support.osdetection.OperatingSystem}, deprecated); values and numbers unchanged.
 *
 * @author jwilkes
 */
public enum OperatingSystem
{
    INVALID(0, "INVALID"),
    OPENBSD(1, "OPENBSD"),
    NETBSD(2, "NETBSD"),
    FREEBSD(3, "FREEBSD"),
    BSD4_4(4, "4_4BSD") /* sorry: 4_4BSD is not acceptable as enum name */,
    LINUX(5, "LINUX"),
    SVR4(6, "SVR4"),
    ESIX(7, "ESIX"),
    SOLARIS(8, "SOLARIS"),
    IRIX(9, "IRIX"),
    SCO(10, "SCO"),
    DELL(11, "DELL"),
    NCR(12, "NCR"),
    LYNXOS(13, "LYNXOS"),
    VXWORKS(14, "VXWORKS"),
    PSOS(15, "PSOS"),
    QNX(16, "QNX"),
    U_BOOT(17, "U-BOOT"),
    RTEMS(18, "RTEMS"),
    ARTOS(19, "ARTOS"),
    UNITY(20, "UNITY"),
    INTEGRITY(21, "INTEGRITY"),
    OSE(22, "OSE"),
    PLAN9(23, "PLAN9"),
    OPENRTOS(24, "OPENRTOS"),
    ARM_TRUSTED_FIRMWARE(25, "ARM TRUSTED FIRMWARE"),
    TEE(26, "TEE"), // "Trusted Execution Environment"
    OPENSBI(27, "OPENSBI"), // RISC-V
    EFI(28, "EFI"), // EFI Firmware
    ELF(29, "ELF"), // ELF image (was 20, UNITY's value, until 0.9.2)
    WINDOWS(256, "WINDOWS"),
    MACOS(257, "MACOS"),
    IOS(258, "iOS"), // Apple iOS
    ANDROID(259, "ANDROID"),
    // since 0.9.2
    AIX(260, "AIX"), // IBM AIX
    IBM_I(261, "IBM i"), // formerly OS/400; os.name "OS/400"
    Z_OS(262, "z/OS"), // IBM z/OS
    HP_UX(263, "HP-UX"),
    DRAGONFLY(264, "DRAGONFLY"), // DragonFly BSD
    HAIKU(265, "HAIKU");

    private final int    value;
    private final String displayName;

    OperatingSystem(int value, String displayName)
        {
        this.value = value;
        this.displayName = displayName;
        }

    /**
     * give the numeric value of an Operating System ID.
     *
     * @return integer value for the operating system enum ID.
     */
    public int getValue() { return value; }

    /**
     * the name of the operating system; differs from the enum name where that is no Java identifier (4_4BSD, U-BOOT,
     * HP-UX, z/OS) or where the system is spelled otherwise (iOS, IBM i).
     *
     * @return OS name, from predefined list.
     */
    public String getName() { return displayName; }

    /**
     * the operating system named by the value of the fact {@code os} (an enum name such as {@code LINUX}, in any case).
     *
     * @param name the name; may be null
     * @return the operating system; {@link #INVALID} for null or an unknown name
     * @since 0.9.2
     */
    public static OperatingSystem fromName(String name)
        {
        if (name == null)
            { return INVALID; }
        try
            { return valueOf(name.trim().toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException e)
            { return INVALID; }
        }
}
// see u-boot include/image.h for reference values to align with
//___EOF___
