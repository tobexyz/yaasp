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
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** What of the log goes into the clipboard or a share: a Binder transaction holds about 1 MB, so only the end of a long log. Plain JVM. */
public class LogShareTest {

    @Test
    public void aShortLogIsTakenAsItIs() {
        assertEquals("a\nb\n", LogShare.tail("a\nb\n", 100));
        assertEquals("", LogShare.tail(null, 100));
        assertEquals("", LogShare.tail("", 100));
    }

    @Test
    public void aLongLogKeepsItsEndFromTheStartOfALine() {
        String text = "11111\n22222\n33333\n";
        assertEquals("33333\n", LogShare.tail(text, 8));
        assertEquals("22222\n33333\n", LogShare.tail(text, 12));
    }

    @Test
    public void theResultIsNeverLongerThanTheLimit() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 1000; i++) {
            text.append("line ").append(i).append('\n');
        }
        for (int max : new int[]{1, 7, 50, 999, 5000}) {
            assertTrue(LogShare.tail(text.toString(), max).length() <= max);
        }
    }

    @Test
    public void aSingleLineLongerThanTheLimitIsCutAtItsEnd() {
        assertEquals("fghij", LogShare.tail("abcdefghij", 5));
    }

    @Test
    public void aTextOfExactlyTheLimitIsTakenAsItIs() {
        assertEquals("a\nb\n", LogShare.tail("a\nb\n", 4));
    }

    @Test
    public void aCutInTheLastLineKeepsTheRestOfThatLineInsteadOfNothing() {
        assertEquals("ef\n", LogShare.tail("abcdef\n", 3));
    }

    @Test
    public void theLimitIsOneHundredThousandCharacters() {
        assertEquals(100_000, LogShare.MAX_CHARS);
    }
}
