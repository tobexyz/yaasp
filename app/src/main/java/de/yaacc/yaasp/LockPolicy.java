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
 * Which locks the player service holds. The CPU stays awake only while a stream plays. The Wi-Fi lock is held while the service runs (a
 * setting, on by default): old devices put an idle Wi-Fi to sleep, which ends the connection of the server and stops the announcements, and
 * the server can not reach the player again until the user wakes the device.
 */
final class LockPolicy {

    static final String KEEP_WIFI_KEY = "yaasp_keep_wifi";
    static final boolean KEEP_WIFI_DEFAULT = true;

    private LockPolicy() {
    }

    static boolean wifiLockWanted(boolean keepWifi, boolean playing) {
        return keepWifi || playing;
    }

    static boolean wakeLockWanted(boolean playing) {
        return playing;
    }
}
