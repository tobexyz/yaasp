package de.yaacc.mdns;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import org.junit.Test;

public class DnsNameTest {

    @Test
    public void a_name_is_a_list_of_labels() {
        DnsName n = DnsName.of("Living Room._sendspin._tcp.local");
        assertEquals(Arrays.asList("Living Room", "_sendspin", "_tcp", "local"), n.labels());
        assertEquals(4, n.size());
    }

    @Test
    public void a_trailing_dot_is_the_same_name() {
        assertEquals(DnsName.of("a.local"), DnsName.of("a.local."));
    }

    @Test
    public void the_empty_text_is_the_root() {
        assertEquals(0, DnsName.of("").size());
        assertEquals(0, DnsName.of(".").size());
    }

    @Test
    public void an_escaped_dot_stays_inside_the_label() {
        DnsName n = DnsName.of("Mr\\. Speaker._sendspin._tcp.local");
        assertEquals("Mr. Speaker", n.labels().get(0));
        assertEquals(4, n.size());
        assertEquals("Mr\\. Speaker._sendspin._tcp.local", n.toString());
    }

    @Test
    public void an_escaped_backslash_is_one_backslash() {
        DnsName n = DnsName.of("a\\\\b.local");
        assertEquals("a\\b", n.labels().get(0));
        assertEquals("a\\\\b.local", n.toString());
    }

    @Test
    public void names_are_equal_without_regard_to_ascii_case() {
        assertEquals(DnsName.of("Living Room._SendSpin._TCP.local"), DnsName.of("living room._sendspin._tcp.LOCAL"));
        assertEquals(DnsName.of("A.local").hashCode(), DnsName.of("a.LOCAL").hashCode());
    }

    @Test
    public void case_folding_is_for_ascii_only() {
        assertNotEquals(DnsName.of("K\u00fcche.local"), DnsName.of("K\u00dcche.local"));
    }

    @Test
    public void different_labels_are_different_names() {
        assertNotEquals(DnsName.of("a.local"), DnsName.of("b.local"));
        assertNotEquals(DnsName.of("a.local"), DnsName.of("a.b.local"));
        assertNotEquals(DnsName.of("a.b.local"), DnsName.of("a.local"));
    }

    @Test
    public void the_label_keeps_its_case_for_display() {
        assertEquals("Living Room", DnsName.of("Living Room.local").labels().get(0));
    }

    @Test
    public void a_label_of_63_bytes_is_the_longest() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 63; i++) s.append('x');
        assertEquals(63, DnsName.ofLabels(s.toString(), "local").labels().get(0).length());
        s.append('x');
        try {
            DnsName.ofLabels(s.toString(), "local");
            fail("64 bytes");
        } catch (IllegalArgumentException expected) {
            // good
        }
    }

    @Test
    public void the_length_is_counted_in_utf8_bytes() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 32; i++) s.append('\u00fc'); // 64 bytes in UTF-8
        try {
            DnsName.ofLabels(s.toString());
            fail("64 bytes in UTF-8");
        } catch (IllegalArgumentException expected) {
            // good
        }
    }

    @Test
    public void an_empty_label_is_refused() {
        try {
            DnsName.ofLabels("a", "", "local");
            fail("empty label");
        } catch (IllegalArgumentException expected) {
            // good
        }
    }

    @Test
    public void a_name_is_at_most_255_bytes_on_the_wire() {
        // 4 labels of 62 bytes = 4*63 + 1 = 253 bytes: fine; 5 labels = 316: too long
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 62; i++) s.append('x');
        String l = s.toString();
        DnsName.ofLabels(l, l, l, l);
        try {
            DnsName.ofLabels(l, l, l, l, l);
            fail("too long");
        } catch (IllegalArgumentException expected) {
            // good
        }
    }

    @Test
    public void ends_with_compares_the_labels_from_the_right() {
        DnsName n = DnsName.of("Kitchen._sendspin._tcp.local");
        assertTrue(n.endsWith(DnsName.of("_sendspin._tcp.local")));
        assertTrue(n.endsWith(DnsName.of("_SENDSPIN._tcp.LOCAL")));
        assertTrue(n.endsWith(n));
        assertTrue(n.endsWith(DnsName.of("")));
        assertFalse(n.endsWith(DnsName.of("_other._tcp.local")));
        assertFalse(DnsName.of("_tcp.local").endsWith(n));
        assertFalse(n.endsWith(DnsName.of("sendspin._tcp.local")));
    }

    @Test
    public void the_labels_cannot_be_changed_from_outside() {
        DnsName n = DnsName.of("a.local");
        try {
            n.labels().set(0, "x");
            fail("read only");
        } catch (UnsupportedOperationException expected) {
            // good
        }
        assertEquals("a", n.labels().get(0));
    }

    @Test
    public void a_name_of_255_wire_bytes_is_the_longest() {
        String l63 = new String(new char[63]).replace('\0', 'x');
        String l61 = new String(new char[61]).replace('\0', 'x');
        String l62 = new String(new char[62]).replace('\0', 'x');
        assertEquals(255, DnsName.ofLabels(l63, l63, l63, l61).wireLength());
        try {
            DnsName.ofLabels(l63, l63, l63, l62);
            fail("256 bytes");
        } catch (IllegalArgumentException expected) {
            // good
        }
    }

    @Test
    public void the_letter_z_is_folded_like_the_others() {
        assertEquals(DnsName.of("ZZZ.local"), DnsName.of("zzz.local"));
        assertEquals(DnsName.of("AAA.local"), DnsName.of("aaa.local"));
        assertNotEquals(DnsName.of("@.local"), DnsName.of("`.local"));
        assertNotEquals(DnsName.of("[.local"), DnsName.of("{.local"));
    }
}
