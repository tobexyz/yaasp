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

import org.junit.Test;

/** The logcat command of the log viewer (Android 4.4 has no {@code -T}: see {@link LogSince}) and the level. Plain JVM. */
public class LogCommandTest {

    @Test
    public void theLogIsDumpedWithTheTimeOfEveryEntryAtTheChosenLevel() {
        assertArrayEquals(new String[]{"logcat", "-d", "-v", "threadtime", "*:W"}, LogCommand.build("W"));
    }

    @Test
    public void everyKnownLevelIsKept() {
        for (String level : new String[]{"V", "D", "I", "W", "E"}) {
            assertEquals("*:" + level, LogCommand.build(level)[4]);
        }
    }

    @Test
    public void anUnknownLevelFallsBackToTheDefault() {
        assertEquals("I", LogCommand.DEFAULT_LEVEL);
        for (String bad : new String[]{null, "", "X", "EE", "e", "F", "E; rm -rf /"}) {
            assertEquals("*:I", LogCommand.build(bad)[4]);
        }
    }

    @Test
    public void theLevelsAreOrderedFromTheMostToTheLeastDetailed() {
        assertArrayEquals(new String[]{"V", "D", "I", "W", "E"}, LogCommand.LEVELS);
    }

    @Test
    public void theClearCommandEmptiesTheBuffer() {
        assertArrayEquals(new String[]{"logcat", "-c"}, LogCommand.clearBuffer());
    }
}
