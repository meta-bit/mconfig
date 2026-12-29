/*
 * Copyright (c) 2018-2026 metabit GmbH.
 * Licensed under the mConfig Design Integrity License (v0.7.26 - 1.0.0-pre),
 * based on the Polyform Shield License 1.0.0.
 * See mConfigCore/LICENSE.md for details.
 */

package org.metabit.platform.support.config.facts;

/**
 * CPU architectures. Numerical values aligned with the "U-Boot" bootloader's IH_ARCH_* IDs
 * (https://github.com/u-boot/u-boot/blob/master/include/image.h), like {@link OperatingSystem}.
 * <p>
 * Since 0.9.2 in this package (before: {@code org.metabit.platform.support.osdetection.CPUArchitecture}, deprecated);
 * values and numbers unchanged. Not detected yet.
 *
 * @author jwilkes
 */
public enum CPUArchitecture
{
    INVALID(0), ALPHA(1), ARM(2), I386(3), IA64(4), MIPS(5), MIPS64(6), PPC(7),
    S390(8), SH(9), SPARC(10), SPARC64(11), M68K(12), MISSING(13), MICROBLAZE(14), NIOS2(15),
    BLACKFIN(16), AVR32(17), ST200(18), SANDBOX(19), NDS32(20), OPENRISC(21), ARM64(22), ARC(23), X86_64(24);
/** Constant <code>NAMES</code> */
private static final String[] NAMES = {"INVALID", "alpha", "arm", "x86", "ia64", "mips", "mips64", "ppc" /*= powerpc */,
        "s390", "sh", "sparc", "sparc64", "m68k", "MISSING13", "microblaze", "nios2",
        "blackfin", "avr32", "st200", "sandbox", "nds32", "or1k" /* AKA openRISC 1000*/, "arm64", "arc",
        "x86_64"
};
private final        int      value;

CPUArchitecture(int value) { this.value = value; }

/**
 * <p>Getter for the field <code>value</code>.</p>
 */
public int getValue() { return value; }

/* the names do not map 1:1, so we need above LUT. */
public String getName() { return NAMES[value]; }
}
//___EOF___
