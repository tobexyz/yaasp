/*
 *
 * Copyright (C) 2026 Tobias Schoene www.yaacc.de
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public License
 * as published by the Free Software Foundation; either version 3
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA  02111-1307, USA.
 */
package de.yaacc.yaasp;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.charset.Charset;
import java.util.List;
import org.junit.Test;

public class AdvertTest {

    private static final Charset UTF8 = Charset.forName("UTF-8");

    @Test
    public void the_instance_name_is_the_id_cut_to_a_dns_label() {
        String id = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQ"; // 43 characters, as the id of a player
        assertEquals(id, Advert.instanceName(id));
        StringBuilder longId = new StringBuilder();
        for (int i = 0; i < 70; i++) {
            longId.append('x');
        }
        assertEquals(63, Advert.instanceName(longId.toString()).length());
        assertEquals(62, Advert.instanceName(longId.substring(0, 62)).length());
        assertEquals(63, Advert.instanceName(longId.substring(0, 63)).length());
        assertEquals("yaasp", Advert.instanceName(null));
        assertEquals("yaasp", Advert.instanceName(""));
    }

    @Test
    public void the_host_label_has_letters_digits_and_hyphens_only() {
        assertEquals("yaasp-ab1cd2ef", Advert.hostLabel("Ab1-Cd2_Ef3GHI"));
        assertEquals("yaasp-ab", Advert.hostLabel("_-Ab-_"));
        assertEquals("yaasp-player", Advert.hostLabel("-_-"));
        assertEquals("yaasp-player", Advert.hostLabel(null));
        assertEquals("yaasp-12345678", Advert.hostLabel("123456789abc"));
        assertEquals("yaasp-az09azaz", Advert.hostLabel("AZ09azAZ"));
        assertEquals("yaasp-xyz789", Advert.hostLabel("xyz789"));
        assertTrue(Advert.hostLabel("x").length() <= Advert.MAX_LABEL);
    }

    @Test
    public void a_player_without_a_name_is_called_yaasp_and_the_model() {
        assertEquals("yaasp Nexus 5", Advert.defaultName("Nexus 5"));
        assertEquals("yaasp Nexus 5", Advert.defaultName("  Nexus 5 "));
        assertEquals("yaasp", Advert.defaultName(""));
        assertEquals("yaasp", Advert.defaultName("   "));
        assertEquals("yaasp", Advert.defaultName(null));
    }

    @Test
    public void the_txt_records_are_path_name_and_the_id() {
        List<String> txt = Advert.txt("/sendspin", "Kitchen", "idid");
        assertEquals(3, txt.size());
        assertEquals("path=/sendspin", txt.get(0));
        assertEquals("name=Kitchen", txt.get(1));
        assertEquals("yaacc=idid", txt.get(2));
        assertEquals(2, Advert.txt("/sendspin", "Kitchen", null).size());
        assertEquals(2, Advert.txt("/sendspin", "Kitchen", "").size());
        assertEquals("name=", Advert.txt("/sendspin", null, null).get(1));
    }

    @Test
    public void a_name_that_is_too_long_is_cut_by_whole_characters_to_255_bytes() {
        StringBuilder ascii = new StringBuilder();
        for (int i = 0; i < 400; i++) {
            ascii.append('a');
        }
        String cut = Advert.fit("name=", ascii.toString());
        assertEquals(255, cut.getBytes(UTF8).length);
        // two-byte characters: 125 of them after 5 bytes of key are 255 bytes exactly
        StringBuilder umlauts = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            umlauts.append('\u00e4');
        }
        cut = Advert.fit("name=", umlauts.toString());
        assertEquals(5 + 125 * 2, cut.getBytes(UTF8).length);
        // four-byte characters (a surrogate pair) are never split: 62 of them are 248 bytes, the 63rd would be 252 > 250
        StringBuilder emoji = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            emoji.appendCodePoint(0x1F3B5);
        }
        cut = Advert.fit("name=", emoji.toString());
        assertEquals(5 + 62 * 4, cut.getBytes(UTF8).length);
        assertEquals(cut, new String(cut.getBytes(UTF8), UTF8));
        // exactly 250 bytes of value fit
        StringBuilder exact = new StringBuilder();
        for (int i = 0; i < 250; i++) {
            exact.append('b');
        }
        assertEquals(255, Advert.fit("name=", exact.toString()).getBytes(UTF8).length);
        assertEquals(255, Advert.fit("name=", exact.append('c').toString()).getBytes(UTF8).length);
        assertEquals("name=", Advert.fit("name=", null));
        assertArrayEquals(new byte[]{'n', 'a', 'm', 'e', '='}, Advert.fit("name=", "").getBytes(UTF8));
    }
}
