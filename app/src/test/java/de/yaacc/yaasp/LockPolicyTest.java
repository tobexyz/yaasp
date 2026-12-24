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

import org.junit.Test;

public class LockPolicyTest {

    @Test
    public void the_wifi_stays_on_by_default() {
        // an idle old device that lets its Wi-Fi sleep loses the connection of the server and can not be found again
        assertTrue(LockPolicy.KEEP_WIFI_DEFAULT);
        assertEquals("yaasp_keep_wifi", LockPolicy.KEEP_WIFI_KEY);
    }

    @Test
    public void with_the_setting_on_the_wifi_lock_is_held_while_the_service_runs() {
        assertTrue(LockPolicy.wifiLockWanted(true, false));
        assertTrue(LockPolicy.wifiLockWanted(true, true));
    }

    @Test
    public void with_the_setting_off_the_wifi_lock_is_held_only_while_a_stream_plays() {
        assertFalse(LockPolicy.wifiLockWanted(false, false));
        assertTrue(LockPolicy.wifiLockWanted(false, true));
    }

    @Test
    public void the_wake_lock_is_held_only_while_a_stream_plays() {
        assertTrue(LockPolicy.wakeLockWanted(true));
        assertFalse(LockPolicy.wakeLockWanted(false));
    }
}
