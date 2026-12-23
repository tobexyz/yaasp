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
import de.yaacc.sendspin.SendspinClientPairings;
import de.yaacc.sendspin.SendspinSettings;
import de.yaacc.sendspin.player.ClientCodePairing;
import de.yaacc.sendspin.secure.Base64Url;
import de.yaacc.sendspin.secure.Identity;
import java.security.SecureRandom;

/** The keys and the pairing records of this installation: made on the first use, kept in the private preferences, one set per process. */
final class Credentials {

    private static Credentials shared;

    private final SecureRandom random = new SecureRandom();
    private final Identity identity;
    private final SendspinClientPairings pairings;
    private final ClientCodePairing codePairing;

    private Credentials(Context context) {
        SharedPreferences p = Prefs.of(context);
        String stored = p.getString(SendspinSettings.KEY_CLIENT_IDENTITY, null);
        byte[] key = stored == null ? null : Base64Url.decode32(stored);
        if (key != null) {
            identity = Identity.fromPrivateKey(key);
        } else {
            identity = Identity.generate(random);
            p.edit().putString(SendspinSettings.KEY_CLIENT_IDENTITY, Base64Url.encode(identity.exportPrivateKey())).apply();
        }
        pairings = new SendspinClientPairings(Prefs.sets(context), random);
        String code = p.getString(Prefs.KEY_STATIC_CODE, null);
        if (!ClientCodePairing.isStaticCode(code)) {
            code = ClientCodePairing.newStaticCode(random);
            p.edit().putString(Prefs.KEY_STATIC_CODE, code).apply();
        }
        codePairing = new ClientCodePairing(code, new java.util.function.LongSupplier() {
            @Override
            public long getAsLong() {
                return System.currentTimeMillis();
            }
        });
    }

    static synchronized Credentials of(Context context) {
        if (shared == null) {
            shared = new Credentials(context.getApplicationContext());
        }
        return shared;
    }

    Identity identity() {
        return identity;
    }

    SendspinClientPairings pairings() {
        return pairings;
    }

    ClientCodePairing codePairing() {
        return codePairing;
    }

    /** The fixed code of the static code pairing (8 digits). */
    String staticCode(Context context) {
        return Prefs.of(context).getString(Prefs.KEY_STATIC_CODE, "");
    }

    SecureRandom random() {
        return random;
    }
}
