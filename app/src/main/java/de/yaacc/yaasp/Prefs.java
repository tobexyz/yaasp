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

import android.content.Context;
import android.content.SharedPreferences;
import de.yaacc.sendspin.SendspinSettings;
import de.yaacc.sendspin.StringSetStore;
import java.util.HashSet;
import java.util.Set;

/** The settings of the app: one private preferences file, with the keys of the library. */
final class Prefs {

    static final String FILE = "yaasp";

    /** The name of this player; empty: the default name. */
    static final String KEY_NAME = "yaasp_name";
    /** The fixed code of the static code pairing, drawn once per installation. */
    static final String KEY_STATIC_CODE = "sendspin_player_static_code";

    private Prefs() {
    }

    static SharedPreferences of(Context context) {
        return context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /**
     * The first start: what the library reads as switched off by default is switched on here (the app is the player: the Sendspin
     * services are on, and the player with them), and a codec the device cannot decode is off.
     */
    static void ensureDefaults(Context context) {
        SharedPreferences p = of(context);
        SharedPreferences.Editor e = p.edit();
        boolean changed = false;
        if (!p.contains(SendspinSettings.KEY_SERVICES)) {
            e.putBoolean(SendspinSettings.KEY_SERVICES, true);
            changed = true;
        }
        if (!p.contains(SendspinSettings.KEY_PLAYER)) {
            e.putBoolean(SendspinSettings.KEY_PLAYER, true);
            changed = true;
        }
        if (!p.contains(SendspinSettings.KEY_PLAYER_OPUS)) {
            e.putBoolean(SendspinSettings.KEY_PLAYER_OPUS, DeviceCodecs.opusIsUseful(android.os.Build.VERSION.SDK_INT));
            changed = true;
        }
        // a full Sendspin client: the display roles are on from the start (the user switches off what the device is too slow for)
        for (String key : new String[]{SendspinSettings.KEY_PLAYER_SHOW_NOW_PLAYING, SendspinSettings.KEY_PLAYER_SHOW_COVER,
                SendspinSettings.KEY_PLAYER_SHOW_COLORS, SendspinSettings.KEY_PLAYER_SHOW_VISUALIZER}) {
            if (!p.contains(key)) {
                e.putBoolean(key, true);
                changed = true;
            }
        }
        if (changed) {
            e.apply();
        }
    }

    /** The settings as the library reads them. */
    static SendspinSettings.BooleanSource booleans(Context context) {
        final SharedPreferences p = of(context);
        return new SendspinSettings.BooleanSource() {
            @Override
            public boolean getBoolean(String key, boolean defaultValue) {
                return p.getBoolean(key, defaultValue);
            }
        };
    }

    /** The same preferences for the colour tuning (its own interface in the library). */
    static de.yaacc.sendspin.control.ColorTuning.IntSource colorInts(Context context) {
        final SharedPreferences p = of(context);
        return new de.yaacc.sendspin.control.ColorTuning.IntSource() {
            @Override
            public int getInt(String key, int defaultValue) {
                return p.getInt(key, defaultValue);
            }
        };
    }

    static SendspinSettings.IntSource ints(Context context) {
        final SharedPreferences p = of(context);
        return new SendspinSettings.IntSource() {
            @Override
            public int getInt(String key, int defaultValue) {
                return p.getInt(key, defaultValue);
            }
        };
    }

    /** The name of this player for the announcement and the server lists. */
    static String playerName(Context context) {
        String stored = of(context).getString(KEY_NAME, null);
        return SendspinSettings.clientName(stored == null || stored.trim().isEmpty() ? Advert.defaultName(android.os.Build.MODEL) : stored);
    }

    /** Sets of strings (the pairing records) in the same file. */
    static StringSetStore sets(Context context) {
        final SharedPreferences p = of(context);
        return new StringSetStore() {
            @Override
            public Set<String> get(String key) {
                Set<String> stored = p.getStringSet(key, null);
                return stored == null ? new HashSet<String>() : new HashSet<String>(stored); // a copy: the set of the preferences must not be changed
            }

            @Override
            public void put(String key, Set<String> values) {
                p.edit().putStringSet(key, new HashSet<String>(values)).apply();
            }
        };
    }
}
