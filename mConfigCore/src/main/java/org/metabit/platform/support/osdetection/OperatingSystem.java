/*
 * Copyright (c) 2018-2026 metabit GmbH.
 * Licensed under the mConfig Design Integrity License (v0.7.26 - 1.0.0-pre),
 * based on the Polyform Shield License 1.0.0.
 * See mConfigCore/LICENSE.md for details.
 */

package org.metabit.platform.support.osdetection;

/**
 * Operating Systems.
 * A list that tries to be complete, at least for practical purposes
 * from the year 2020 onward, and including some
 * historical systems, as well as many embedded ones.
 * Numerical values chosen to be compatible with "U-Boot" bootloader numeric IDs.
 * see IH_OS_* in https://github.com/u-boot/u-boot/blob/master/include/image.h
 * for values below 256.
 *
 * @author jwilkes
 * @deprecated since 0.9.2: moved to {@link org.metabit.platform.support.config.facts.OperatingSystem} (same values);
 * the operating system mConfig runs on is the fact {@code os}. Removed by 0.9.10.
 */
@Deprecated
public enum OperatingSystem
{
    INVALID(0),
    OPENBSD(1),
    NETBSD(2),
    FREEBSD(3),
    BSD4_4(4) /* sorry: 4_4BSD is not acceptable as enum name */,
    LINUX(5),
    SVR4(6),
    ESIX(7),
    SOLARIS(8),
    IRIX(9),
    SCO(10),
    DELL(11),
    NCR(12),
    LYNXOS(13),
    VXWORKS(14),
    PSOS(15),
    QNX(16),
    U_BOOT(17),
    RTEMS(18),
    ARTOS(19),
    UNITY(20),
    INTEGRITY(21),
    OSE(22),
    PLAN9(23),
    OPENRTOS(24),
    ARM_TRUSTED_FIRMWARE(25),
    TEE(26),
    OPENSBI(27),
    EFI(28), // EFI Firmware
    ELF(29), // ELF image (was 20, UNITY's value, until 0.9.2)
    WINDOWS(256),
    MACOS(257),
    IOS(258), // Apple iOS
    ANDROID(259),
    // since 0.9.2, so that of() covers every value of the new type
    AIX(260),
    IBM_I(261),
    Z_OS(262),
    HP_UX(263),
    DRAGONFLY(264),
    HAIKU(265);

    private final int value;

    OperatingSystem(int value) { this.value = value; }

    /**
     * give the numeric value of an Operating System ID.
     *
     * @return integer value for the operating system enum ID.
     */
    public int getValue() { return value; }

    /**
     * the name of the operating system, as {@link org.metabit.platform.support.config.facts.OperatingSystem#getName()}.
     *
     * @return OS name, from predefined list.
     */
    public String getName()
        { return org.metabit.platform.support.config.facts.OperatingSystem.valueOf(name()).getName(); }

    /**
     * @param os an operating system of the new type; may be null
     * @return the same operating system of this deprecated type; {@link #INVALID} for null
     * @since 0.9.2
     */
    public static OperatingSystem of(org.metabit.platform.support.config.facts.OperatingSystem os)
        {
        return (os == null) ? INVALID : valueOf(os.name());
        }

}
// see u-boot include/image.h for reference values to align with
//___EOF___
