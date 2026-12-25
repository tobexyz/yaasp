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

/** What of the log goes into the clipboard or a share: a Binder transaction holds about 1 MB, so a long log is cut at its start. Plain JVM. */
final class LogShare {

    static final int MAX_CHARS = 100_000;

    private LogShare() {
    }

    /** The end of {@code text}, at most {@code maxChars} characters, beginning with a whole line where the text has one. Never null. */
    static String tail(String text, int maxChars) {
        if (text == null) {
            return "";
        }
        if (text.length() <= maxChars) {
            return text;
        }
        int cut = text.length() - maxChars;
        String end = text.substring(cut);
        if (text.charAt(cut - 1) == '\n') {
            return end; // the cut is at the start of a line
        }
        int lineBreak = end.indexOf('\n');
        return lineBreak >= 0 && lineBreak + 1 < end.length() ? end.substring(lineBreak + 1) : end;
    }
}
