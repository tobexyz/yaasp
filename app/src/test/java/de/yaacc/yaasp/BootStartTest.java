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

public class BootStartTest {

    @Test
    public void the_start_of_the_device_starts_the_player() {
        assertTrue(BootStart.isStartAction("android.intent.action.BOOT_COMPLETED"));
    }

    @Test
    public void the_quick_boot_of_some_devices_starts_the_player() {
        assertTrue(BootStart.isStartAction("android.intent.action.QUICKBOOT_POWERON"));
        assertTrue(BootStart.isStartAction("com.htc.intent.action.QUICKBOOT_POWERON"));
    }

    @Test
    public void an_update_of_the_app_starts_the_player_again() {
        // the update stops the service; with the setting on the user expects the player to come back
        assertTrue(BootStart.isStartAction("android.intent.action.MY_PACKAGE_REPLACED"));
    }

    @Test
    public void everything_else_is_ignored() {
        assertFalse(BootStart.isStartAction(null));
        assertFalse(BootStart.isStartAction(""));
        assertFalse(BootStart.isStartAction("android.intent.action.MAIN"));
        assertFalse(BootStart.isStartAction("android.intent.action.BOOT_COMPLETED "));
        assertFalse(BootStart.isStartAction("android.intent.action.boot_completed"));
        assertFalse(BootStart.isStartAction("android.intent.action.PACKAGE_REPLACED"));
        assertFalse(BootStart.isStartAction("android.intent.action.ACTION_SHUTDOWN"));
    }

    @Test
    public void the_setting_is_off_until_the_user_switches_it_on() {
        assertFalse(BootStart.DEFAULT);
        assertEquals("yaasp_start_on_boot", BootStart.KEY);
    }

    @Test
    public void the_system_stops_media_services_at_boot_from_android_15() {
        assertFalse(BootStart.mediaServiceRefusedAtBoot(30));
        assertFalse(BootStart.mediaServiceRefusedAtBoot(34));
        assertTrue(BootStart.mediaServiceRefusedAtBoot(35));
        assertTrue(BootStart.mediaServiceRefusedAtBoot(36));
    }
}
