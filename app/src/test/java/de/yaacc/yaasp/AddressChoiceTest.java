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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class AddressChoiceTest {

    private static AddressChoice.Candidate c(String name, int a, int b, int c, int d) {
        return new AddressChoice.Candidate(name, new byte[]{(byte) a, (byte) b, (byte) c, (byte) d}, true, false, true);
    }

    private static List<AddressChoice.Candidate> list(AddressChoice.Candidate... items) {
        return new ArrayList<AddressChoice.Candidate>(Arrays.asList(items));
    }

    @Test
    public void the_address_of_the_wifi_connection_wins() {
        List<AddressChoice.Candidate> all = list(c("eth0", 192, 168, 1, 5), c("wlan0", 192, 168, 1, 20));
        assertEquals(1, AddressChoice.pick(all, new byte[]{(byte) 192, (byte) 168, 1, 20}));
        assertEquals(0, AddressChoice.pick(all, new byte[]{(byte) 192, (byte) 168, 1, 5}));
    }

    @Test
    public void without_a_preferred_address_wifi_comes_before_ethernet_before_the_rest() {
        assertEquals(1, AddressChoice.pick(list(c("eth0", 10, 0, 0, 2), c("wlan0", 10, 0, 0, 3)), null));
        assertEquals(0, AddressChoice.pick(list(c("wlan0", 10, 0, 0, 3), c("eth0", 10, 0, 0, 2)), null));
        assertEquals(0, AddressChoice.pick(list(c("enp3s0", 10, 0, 0, 3), c("br0", 10, 0, 0, 2)), null));
        assertEquals(1, AddressChoice.pick(list(c("br0", 10, 0, 0, 3), c("usb0", 10, 0, 0, 2)), null));
        assertEquals(0, AddressChoice.pick(list(c("br0", 10, 0, 0, 3)), null));
    }

    @Test
    public void a_preferred_address_that_no_interface_has_is_ignored() {
        assertEquals(0, AddressChoice.pick(list(c("wlan0", 10, 0, 0, 3)), new byte[]{1, 2, 3, 4}));
    }

    @Test
    public void mobile_data_tunnels_loopback_and_link_local_are_never_chosen() {
        assertEquals(-1, AddressChoice.pick(list(c("rmnet0", 10, 1, 1, 1), c("ccmni1", 10, 2, 2, 2), c("tun0", 10, 3, 3, 3), c("ppp0", 10, 4, 4, 4),
                c("v4-rmnet", 10, 5, 5, 5), c("p2p0", 10, 6, 6, 6)), null));
        assertEquals(-1, AddressChoice.pick(list(c("wlan0", 169, 254, 3, 4)), null));
        assertEquals(-1, AddressChoice.pick(list(c("lo", 127, 0, 0, 1)), null));
        assertEquals(-1, AddressChoice.pick(list(c("wlan0", 0, 0, 0, 0)), null));
        assertEquals(-1, AddressChoice.pick(list(c("wlan0", 224, 0, 0, 5)), null));
        assertEquals(-1, AddressChoice.pick(new ArrayList<AddressChoice.Candidate>(), null));
        // even a preferred address is refused on such an interface
        assertEquals(-1, AddressChoice.pick(list(c("rmnet0", 10, 1, 1, 1)), new byte[]{10, 1, 1, 1}));
    }

    @Test
    public void an_interface_that_is_down_or_cannot_do_multicast_is_skipped() {
        AddressChoice.Candidate down = new AddressChoice.Candidate("wlan0", new byte[]{10, 0, 0, 1}, false, false, true);
        AddressChoice.Candidate noMulticast = new AddressChoice.Candidate("wlan1", new byte[]{10, 0, 0, 2}, true, false, false);
        AddressChoice.Candidate loopback = new AddressChoice.Candidate("wlan2", new byte[]{10, 0, 0, 3}, true, true, true);
        AddressChoice.Candidate good = c("eth0", 10, 0, 0, 4);
        assertEquals(3, AddressChoice.pick(list(down, noMulticast, loopback, good), null));
        assertFalse(AddressChoice.usable(down));
        assertFalse(AddressChoice.usable(noMulticast));
        assertFalse(AddressChoice.usable(loopback));
        assertFalse(AddressChoice.usable(null));
        assertFalse(AddressChoice.usable(new AddressChoice.Candidate("wlan0", null, true, false, true)));
        assertFalse(AddressChoice.usable(new AddressChoice.Candidate("wlan0", new byte[]{1, 2, 3}, true, false, true)));
        assertFalse(AddressChoice.usable(new AddressChoice.Candidate("wlan0", new byte[]{10, 1, 2, 3, 4}, true, false, true)));
        assertTrue(AddressChoice.usable(good));
    }

    @Test
    public void only_the_link_local_range_is_refused_not_other_addresses_with_169_or_254() {
        assertTrue(AddressChoice.usable(c("wlan0", 169, 253, 0, 1)));
        assertTrue(AddressChoice.usable(c("wlan0", 169, 255, 0, 1)));
        assertTrue(AddressChoice.usable(c("wlan0", 10, 254, 0, 1)));
        assertTrue(AddressChoice.usable(c("wlan0", 168, 254, 0, 1)));
        assertFalse(AddressChoice.usable(c("wlan0", 169, 254, 0, 0)));
        assertFalse(AddressChoice.usable(c("wlan0", 169, 254, 255, 255)));
        assertTrue(AddressChoice.usable(c("wlan0", 223, 1, 1, 1)));
        assertFalse(AddressChoice.usable(c("wlan0", 224, 1, 1, 1)));
        assertTrue(AddressChoice.usable(c("wlan0", 126, 1, 1, 1)));
        assertTrue(AddressChoice.usable(c("wlan0", 1, 1, 1, 1)));
    }

    @Test
    public void of_two_equally_good_addresses_the_first_is_taken() {
        assertEquals(0, AddressChoice.pick(list(c("wlan0", 10, 0, 0, 1), c("wlan0", 10, 0, 0, 2)), null));
        assertEquals(0, AddressChoice.pick(list(c("wlan0", 10, 0, 0, 1), c("wlan1", 10, 0, 0, 2)), new byte[]{9, 9, 9, 9}));
        assertEquals(1, AddressChoice.pick(list(c("wlan0", 10, 0, 0, 1), c("wlan1", 10, 0, 0, 2)), new byte[]{10, 0, 0, 2}));
    }

    @Test
    public void every_name_of_a_mobile_or_virtual_interface_is_refused() {
        for (String name : new String[]{"rmnet0", "ccmni0", "pdp0", "ppp0", "tun0", "tap0", "clat4", "v4-wlan0", "dummy0", "p2p-wlan0-0"}) {
            assertEquals(name, 9, AddressChoice.kind(name));
            assertFalse(name, AddressChoice.usable(c(name, 10, 0, 0, 1)));
        }
        assertFalse(AddressChoice.usable(c("RMNET0", 10, 0, 0, 1)));
    }

    @Test
    public void the_kinds_of_interface_names() {
        assertEquals(0, AddressChoice.kind("wlan0"));
        assertEquals(0, AddressChoice.kind("WLAN1"));
        assertEquals(0, AddressChoice.kind("wl0"));
        assertEquals(1, AddressChoice.kind("eth0"));
        assertEquals(1, AddressChoice.kind("eth1"));
        assertEquals(1, AddressChoice.kind("en0"));
        assertEquals(1, AddressChoice.kind("rndis0"));
        assertEquals(2, AddressChoice.kind("ap0"));
        assertEquals(2, AddressChoice.kind("br0"));
        assertEquals(9, AddressChoice.kind("rmnet_data0"));
        assertEquals(9, AddressChoice.kind("tun1"));
    }
}
