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

/**
 * The logcat command of the log viewer. The format is {@code threadtime}, so that every entry starts with its time (see {@link LogSince},
 * which hides what the user cleared: logcat of Android 4.4 has no {@code -T}). An app sees only its own entries.
 */
final class LogCommand {

    /** The levels the viewer offers, from the most to the least detailed. */
    static final String[] LEVELS = {"V", "D", "I", "W", "E"};
    static final String DEFAULT_LEVEL = "I";

    private LogCommand() {
    }

    /** The level if it is one of {@link #LEVELS}, else the default (the value comes from a preference file). */
    static String safeLevel(String level) {
        for (String known : LEVELS) {
            if (known.equals(level)) {
                return level;
            }
        }
        return DEFAULT_LEVEL;
    }

    /** @return the command with its arguments, for {@code Runtime#exec(String[])} */
    static String[] build(String level) {
        return new String[]{"logcat", "-d", "-v", "threadtime", "*:" + safeLevel(level)};
    }

    /** The command that tries to empty the buffer as well; the marker of {@link LogSince} is what makes "clear" reliable. */
    static String[] clearBuffer() {
        return new String[]{"logcat", "-c"};
    }
}
