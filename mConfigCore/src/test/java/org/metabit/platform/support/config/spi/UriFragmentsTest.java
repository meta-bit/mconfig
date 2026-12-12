package org.metabit.platform.support.config.spi;

import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.*;

/** MLIB-133: JSON Pointer from mConfig keys, RFC 3986 fragment encoding. */
class UriFragmentsTest
{
    @Test
    void jsonPointerFromKey()
        {
        assertEquals("/server/port", UriFragments.jsonPointer("server/port"));
        assertEquals("/a~0b/c", UriFragments.jsonPointer("a~b/c"), "~ escaped as ~0 (RFC 6901)");
        assertEquals("/flat.key", UriFragments.jsonPointer("flat.key"), "a dot is part of the key, not a separator");
        assertEquals("", UriFragments.jsonPointer(""));
        assertNull(UriFragments.jsonPointer(null));
        }

    @Test
    void encodingKeepsFragmentCharactersReadable()
        {
        assertEquals("/server/port", UriFragments.encode("/server/port"), "/ stays, unlike URLEncoder (%2F)");
        assertEquals("/a~0b", UriFragments.encode("/a~0b"));
        assertEquals("/a%20b", UriFragments.encode("/a b"), "space as %20, not +");
        assertEquals("/%C3%BC", UriFragments.encode("/ü"), "UTF-8 bytes");
        assertEquals("/x%23y%25", UriFragments.encode("/x#y%"), "# and % are encoded");
        assertNull(UriFragments.encode(null));
        }

    @Test
    void encodedFragmentIsAValidUriFragment()
        {
        String raw = "/we ird/ü~0/#%{}";
        URI uri = URI.create("file:///tmp/x.json#"+UriFragments.encode(raw));
        assertEquals(raw, uri.getFragment(), "decodes back to the raw fragment");
        }
}
//___EOF___
