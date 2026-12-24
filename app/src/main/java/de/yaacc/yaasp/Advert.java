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

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** What the player announces by mDNS: the service type, the instance name, the host label and the TXT records. Pure. */
final class Advert {

    /** The type of a Sendspin player (the specification: {@code _sendspin._tcp.local.}). */
    static final String TYPE = "_sendspin._tcp.local";

    /** The path the listener serves. */
    static final String PATH = "/sendspin";

    /** A TXT entry is one length-prefixed string of at most 255 bytes (RFC 6763 section 6). */
    static final int MAX_ENTRY_BYTES = 255;

    /** A DNS label has at most 63 bytes. */
    static final int MAX_LABEL = 63;

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private Advert() {
    }

    /** The instance name: the id of the player, at most 63 bytes (the id is base64url text, so one byte per character). */
    static String instanceName(String id) {
        if (id == null || id.length() == 0) {
            return "yaasp";
        }
        return id.length() <= MAX_LABEL ? id : id.substring(0, MAX_LABEL);
    }

    /** The label of the host record ({@code yaasp-<8 letters or digits of the id>.local}): letters, digits and hyphens only. */
    static String hostLabel(String id) {
        StringBuilder sb = new StringBuilder("yaasp-");
        int added = 0;
        for (int i = 0; id != null && i < id.length() && added < 8; i++) {
            char c = Character.toLowerCase(id.charAt(i));
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                sb.append(c);
                added++;
            }
        }
        if (added == 0) {
            sb.append("player");
        }
        return sb.toString();
    }

    /** The name of a player that has none of its own: {@code yaasp <model of the device>} (a name must tell the devices of a household apart). */
    static String defaultName(String model) {
        String m = model == null ? "" : model.trim();
        return m.isEmpty() ? "yaasp" : "yaasp " + m;
    }

    /** The TXT entries: {@code path}, {@code name} (cut to fit, never inside a character) and, if there is one, {@code yaacc}. */
    static List<String> txt(String path, String name, String yaaccId) {
        List<String> entries = new ArrayList<String>();
        entries.add(fit("path=", path));
        entries.add(fit("name=", name));
        if (yaaccId != null && yaaccId.length() > 0) {
            entries.add(fit("yaacc=", yaaccId));
        }
        return entries;
    }

    /** {@code key + value} as at most 255 bytes of UTF-8: the value is cut by whole characters. */
    static String fit(String key, String value) {
        String v = value == null ? "" : value;
        int budget = MAX_ENTRY_BYTES - key.getBytes(UTF8).length;
        int bytes = 0;
        int end = 0;
        while (end < v.length()) {
            int cp = v.codePointAt(end);
            int n = new String(Character.toChars(cp)).getBytes(UTF8).length;
            if (bytes + n > budget) {
                break;
            }
            bytes += n;
            end += Character.charCount(cp);
        }
        return key + v.substring(0, end);
    }

    /** A string for the log or a label: lower case, no control characters. */
    static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }
}
