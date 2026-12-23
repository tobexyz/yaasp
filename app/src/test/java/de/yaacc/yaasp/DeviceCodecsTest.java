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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DeviceCodecsTest {

    @Test
    public void opus_is_offered_from_android_5() {
        assertFalse(DeviceCodecs.opusIsUseful(19));
        assertFalse(DeviceCodecs.opusIsUseful(20));
        assertTrue(DeviceCodecs.opusIsUseful(21));
        assertTrue(DeviceCodecs.opusIsUseful(23));
        assertTrue(DeviceCodecs.opusIsUseful(35));
    }
}
