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

import org.junit.Test;

import java.util.TimeZone;

/**
 * "Clear" of the log viewer: logcat of Android 4.4 has no {@code -T}, so the entries before the clear marker are cut off in Java. The
 * lines of {@code logcat -v threadtime} start with "MM-dd HH:mm:ss.SSS"; a line without it (the rest of a stack trace) belongs to the
 * entry before. Plain JVM.
 */
public class LogSinceTest {

    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");
    // 2026-10-27 21:30:15.123 UTC
    private static final long MARK = 1793136615123L;

    private static final String LOG = ""
            + "--------- beginning of main\n"
            + "10-27 21:30:14.999  631  631 I yaasp.Player: before\n"
            + "10-27 21:30:15.122  631  631 E yaasp.Player: just before\n"
            + "10-27 21:30:15.123  631  631 I yaasp.Player: at the mark\n"
            + "10-27 21:30:15.124  631  631 W yaasp.Player: after\n";

    @Test
    public void withoutAMarkerTheLogIsUnchanged() {
        assertEquals(LOG, LogSince.after(LOG, 0L, UTC));
    }

    @Test
    public void entriesBeforeTheMarkerAreCutOffAndTheMarkerSecondStays() {
        assertEquals("10-27 21:30:15.123  631  631 I yaasp.Player: at the mark\n"
                + "10-27 21:30:15.124  631  631 W yaasp.Player: after\n", LogSince.after(LOG, MARK, UTC));
    }

    @Test
    public void theRestOfAStackTraceFollowsItsEntry() {
        String log = "10-27 21:30:14.000  1  1 E x: old\n\tat a.B.c(B.java:1)\n\tat a.B.d(B.java:2)\n"
                + "10-27 21:30:16.000  1  1 E x: new\n\tat a.B.e(B.java:3)\n";
        assertEquals("10-27 21:30:16.000  1  1 E x: new\n\tat a.B.e(B.java:3)\n", LogSince.after(log, MARK, UTC));
    }

    @Test
    public void theLineOfASectionBeforeTheFirstEntryIsCutOffWithTheMarker() {
        assertEquals("", LogSince.after("--------- beginning of main\n10-27 21:30:00.000  1  1 I x: old\n", MARK, UTC));
    }

    @Test
    public void theMarkerIsReadInTheTimeZoneOfTheDevice() {
        // 21:30:15.123 UTC is 23:30:15.123 at GMT+2: the lines of the log are in that time zone
        String log = "10-27 23:30:15.000  1  1 I x: before\n10-27 23:30:15.200  1  1 I x: after\n";
        assertEquals("10-27 23:30:15.200  1  1 I x: after\n", LogSince.after(log, MARK, TimeZone.getTimeZone("GMT+02:00")));
    }

    @Test
    public void aMarkerAtTheEndOfTheYearKeepsTheEntriesOfJanuary() {
        // 2026-12-31 23:59:59.500 UTC
        long mark = 1798761599500L;
        String log = "12-31 23:59:59.000  1  1 I x: old\n12-31 23:59:59.600  1  1 I x: new\n01-01 00:00:01.000  1  1 I x: next year\n";
        assertEquals("12-31 23:59:59.600  1  1 I x: new\n01-01 00:00:01.000  1  1 I x: next year\n", LogSince.after(log, mark, UTC));
    }

    @Test
    public void aMarkerAtTheStartOfTheYearDropsTheEntriesOfDecember() {
        // 2027-01-01 00:00:05.000 UTC
        long mark = 1798761605000L;
        String log = "12-31 23:59:59.000  1  1 I x: last year\n01-01 00:00:06.000  1  1 I x: new\n";
        assertEquals("01-01 00:00:06.000  1  1 I x: new\n", LogSince.after(log, mark, UTC));
    }

    @Test
    public void anEmptyLogStaysEmptyAndALogWithoutALineBreakAtTheEndKeepsIt() {
        assertEquals("", LogSince.after("", MARK, UTC));
        assertEquals("10-27 21:30:16.000  1  1 I x: new", LogSince.after("10-27 21:30:16.000  1  1 I x: new", MARK, UTC));
    }

    @Test
    public void nothingNewMeansAnEmptyText() {
        assertEquals("", LogSince.after("10-27 21:30:14.000  1  1 I x: old\n", MARK, UTC));
    }
}
