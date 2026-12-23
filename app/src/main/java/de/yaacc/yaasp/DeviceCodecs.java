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

/** What the decoders of a device can do, by the version of Android. Pure. */
final class DeviceCodecs {

    private DeviceCodecs() {
    }

    /**
     * Opus is decoded by {@code MediaCodec} from API 21 on (API 19 has no such decoder, and the player does not bundle one): below it the codec is
     * not offered. FLAC is offered everywhere (the library decodes it itself where the platform does not), and PCM always.
     */
    static boolean opusIsUseful(int sdkInt) {
        return sdkInt >= 21;
    }
}
