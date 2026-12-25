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

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Pattern;

/**
 * "Clear" of the log viewer: cuts off the entries before the moment the user cleared the log. An entry starts with the time of
 * {@code logcat -v threadtime} ("MM-dd HH:mm:ss.SSS", the time zone of the device, no year); a line without it (the rest of a stack
 * trace, the line of a buffer) belongs to the entry before. Plain JVM.
 */
final class LogSince {

    private static final Pattern STAMP = Pattern.compile("\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\\.\\d\\d\\d");
    private static final String FORMAT = "MM-dd HH:mm:ss.SSS";
    private static final int STAMP_LENGTH = FORMAT.length();

    private LogSince() {
    }

    /**
     * @param log             the output of the logcat command
     * @param clearedAtMillis when the user cleared the log, 0 or less if never
     * @param zone            the time zone of the device, the one logcat prints in
     * @return the entries from that moment on (the one at the marker second included), with their line breaks
     */
    static String after(String log, long clearedAtMillis, TimeZone zone) {
        if (log == null || log.isEmpty()) {
            return "";
        }
        if (clearedAtMillis <= 0) {
            return log;
        }
        SimpleDateFormat format = new SimpleDateFormat(FORMAT, Locale.US);
        format.setTimeZone(zone);
        String marker = format.format(new Date(clearedAtMillis));
        StringBuilder kept = new StringBuilder(log.length());
        boolean visible = false; // before the first entry: hidden, there is a marker
        int from = 0;
        while (from < log.length()) {
            int lineEnd = log.indexOf('\n', from);
            int next = lineEnd < 0 ? log.length() : lineEnd + 1;
            String line = log.substring(from, next);
            if (STAMP.matcher(line).lookingAt()) {
                visible = notBefore(line.substring(0, STAMP_LENGTH), marker);
            }
            if (visible) {
                kept.append(line);
            }
            from = next;
        }
        return kept.toString();
    }

    /** The stamps have no year: a month that is more than half a year away is the other side of the new year. */
    private static boolean notBefore(String stamp, String marker) {
        int stampMonth = Integer.parseInt(stamp.substring(0, 2));
        int markerMonth = Integer.parseInt(marker.substring(0, 2));
        if (markerMonth - stampMonth > 6) {
            return true; // the marker is in December, the entry in January
        }
        if (stampMonth - markerMonth > 6) {
            return false; // the marker is in January, the entry in December of the year before
        }
        return stamp.compareTo(marker) >= 0;
    }
}
