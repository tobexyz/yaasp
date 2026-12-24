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

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

/**
 * Starting the player when the device starts (a setting, off by default). The receiver of the start is declared disabled in the manifest and
 * enabled only while the setting is on: with the setting off the device's start does not even start the process of the app.
 */
final class BootStart {

    /** The setting; the player starts at the start of the device only when the user asks for it. */
    static final String KEY = "yaasp_start_on_boot";
    static final boolean DEFAULT = false;

    private BootStart() {
    }

    /** True for the broadcasts that mean "the device has started" (or the app was updated, which stops its service). */
    static boolean isStartAction(String action) {
        return "android.intent.action.BOOT_COMPLETED".equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)
                || "com.htc.intent.action.QUICKBOOT_POWERON".equals(action)
                || "android.intent.action.MY_PACKAGE_REPLACED".equals(action);
    }

    /**
     * From Android 15 (API 35) the system does not allow a foreground service of the type media playback to be started from the broadcast of the
     * start of the device. The player then asks the user to start it with one tap (a notification).
     */
    static boolean mediaServiceRefusedAtBoot(int sdk) {
        return sdk >= 35;
    }

    static boolean isOn(Context context) {
        return Prefs.of(context).getBoolean(KEY, DEFAULT);
    }

    /** Makes the receiver match the setting. Cheap: the system is asked only when the state differs. */
    static void apply(Context context) {
        ComponentName receiver = new ComponentName(context, BootReceiver.class);
        PackageManager packages = context.getPackageManager();
        int wanted = isOn(context) ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        if (packages.getComponentEnabledSetting(receiver) != wanted) {
            packages.setComponentEnabledSetting(receiver, wanted, PackageManager.DONT_KILL_APP);
        }
    }
}
