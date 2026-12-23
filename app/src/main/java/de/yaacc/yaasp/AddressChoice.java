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

import java.util.List;
import java.util.Locale;

/**
 * Which network interface and address the announcement uses. The address of the Wi-Fi connection is the first choice; without it the best
 * of the interfaces that are up, can do multicast and have an address of the local network: Wi-Fi and Ethernet before the others, never
 * the mobile data, a tunnel or a link-local address. Pure: the app lists the interfaces, this class chooses.
 */
final class AddressChoice {

    /** One address of one interface. */
    static final class Candidate {
        final String interfaceName;
        final byte[] ipv4;
        final boolean up;
        final boolean loopback;
        final boolean multicast;

        Candidate(String interfaceName, byte[] ipv4, boolean up, boolean loopback, boolean multicast) {
            this.interfaceName = interfaceName == null ? "" : interfaceName;
            this.ipv4 = ipv4;
            this.up = up;
            this.loopback = loopback;
            this.multicast = multicast;
        }
    }

    private AddressChoice() {
    }

    /**
     * @param candidates the addresses of the device
     * @param preferred  the address of the Wi-Fi connection, or null
     * @return the index of the candidate to use, or -1
     */
    static int pick(List<Candidate> candidates, byte[] preferred) {
        int best = -1;
        int bestRank = Integer.MAX_VALUE;
        for (int i = 0; i < candidates.size(); i++) {
            Candidate c = candidates.get(i);
            if (!usable(c)) {
                continue;
            }
            int rank = preferred != null && java.util.Arrays.equals(preferred, c.ipv4) ? 0 : 1 + kind(c.interfaceName);
            if (rank < bestRank) {
                best = i;
                bestRank = rank;
            }
        }
        return best;
    }

    static boolean usable(Candidate c) {
        if (c == null || c.ipv4 == null || c.ipv4.length != 4 || !c.up || c.loopback || !c.multicast) {
            return false;
        }
        int a = c.ipv4[0] & 0xff;
        int b = c.ipv4[1] & 0xff;
        if (a == 0 || a == 127 || a >= 224) {
            return false; // unspecified, loopback, multicast and reserved
        }
        if (a == 169 && b == 254) {
            return false; // link-local: no DHCP answer
        }
        return kind(c.interfaceName) < 9;
    }

    /** 0 Wi-Fi, 1 Ethernet, 2 other, 9 never (mobile data, tunnels). */
    static int kind(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("pdp") || n.startsWith("ppp") || n.startsWith("tun")
                || n.startsWith("tap") || n.startsWith("clat") || n.startsWith("v4-") || n.startsWith("dummy") || n.startsWith("p2p")) {
            return 9;
        }
        if (n.startsWith("wlan") || n.startsWith("wl")) {
            return 0;
        }
        if (n.startsWith("eth") || n.startsWith("en") || n.startsWith("usb") || n.startsWith("rndis")) {
            return 1;
        }
        return 2;
    }
}
