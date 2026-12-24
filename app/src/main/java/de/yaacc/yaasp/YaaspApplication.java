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

import androidx.multidex.MultiDexApplication;
import android.util.Log;
import de.yaacc.logging.LibLog;

/** The app (a MultiDexApplication: Android 4.4 loads only the first dex file by itself): connects the log of the library to the system log and sets the defaults of the first start. */
public final class YaaspApplication extends MultiDexApplication {

    @Override
    public void onCreate() {
        super.onCreate();
        LibLog.setSink(new LibLog.Sink() {
            @Override
            public void log(LibLog.Level level, String tag, String message, Throwable error) {
                String t = "yaasp." + tag;
                switch (level) {
                    case VERBOSE:
                        Log.v(t, message);
                        break;
                    case DEBUG:
                        Log.d(t, message);
                        break;
                    case INFO:
                        Log.i(t, message);
                        break;
                    case WARN:
                        Log.w(t, message);
                        break;
                    default:
                        Log.e(t, message);
                        break;
                }
            }
        });
        Prefs.ensureDefaults(this);
        BootStart.apply(this);
        PlayerService.sync(this);
    }
}
