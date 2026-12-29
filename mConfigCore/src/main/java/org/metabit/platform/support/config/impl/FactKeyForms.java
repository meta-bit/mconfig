/*
 * Copyright (c) 2018-2026 metabit GmbH.
 * Licensed under the mConfig Design Integrity License (v0.7.26 - 1.0.0-pre),
 * based on the Polyform Shield License 1.0.0.
 * See mConfigCore/LICENSE.md for details.
 */

package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigFactKey;
import org.metabit.platform.support.config.ConfigFactKeyInterface;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * the key forms of a fact value: what storages put into keyed locations (MLIB-157 D4).
 * <p>
 * Pipeline: trim, lower case ({@link Locale#ROOT}), check as an RFC 1123 host name (RFC 1123 section 2.1, with the
 * lengths of RFC 1035 section 2.3.4): labels of {@code a-z 0-9 -}, 1 to 63 characters, a letter or digit at both
 * ends, separated by dots, at most 253 characters in total. The strictest rule in wide use, so every store in question
 * accepts the result (ZooKeeper forbids {@code .} and {@code ..} as node names, Vault and etcd are case-sensitive).
 * {@code .} and {@code ..} fail the label rule. A value that fails has no key forms.
 * <p>
 * The host has two forms when its name has several labels: the full name first (more specific), then the first label.
 */
final class FactKeyForms
{
    private static final int     MAX_TOTAL_LENGTH = 253;
    private static final Pattern LABEL            = Pattern.compile("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?");

    private FactKeyForms() { }

    /**
     * @param key   the fact's key
     * @param value the display value
     * @return the key forms, most specific first; empty if the key keys nothing or the value does not pass the check
     */
    static List<String> of(ConfigFactKeyInterface key, String value)
        {
        if ((key == null) || (key.getKeyedScope() == null) || (value == null))
            { return Collections.emptyList(); }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (!isValidHostName(normalized))
            { return Collections.emptyList(); }
        List<String> forms = new ArrayList<>(2);
        forms.add(normalized);
        if (ConfigFactKey.HOST.getKey().equals(key.getKey()))
            {
            int dot = normalized.indexOf('.');
            if (dot > 0)
                { forms.add(normalized.substring(0, dot)); }
            }
        return Collections.unmodifiableList(forms);
        }

    /**
     * @param name a lower-case name
     * @return true if it is an RFC 1123 host name: labels as described above, at most 253 characters
     */
    static boolean isValidHostName(String name)
        {
        if ((name == null) || name.isEmpty() || (name.length() > MAX_TOTAL_LENGTH))
            { return false; }
        for (String label : name.split("\\.", -1)) // -1: keep empty labels, so "a..b", ".a" and "a." fail
            {
            if (!LABEL.matcher(label).matches())
                { return false; }
            }
        return true;
        }
}
//___EOF___
