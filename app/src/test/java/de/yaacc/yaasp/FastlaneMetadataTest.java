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

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What F-Droid reads from the repository: the fastlane metadata (texts within the limits of the store, a changelog for the version in the
 * build file, images of the right kind and size) and the draft of the recipe in {@code fdroid/}, which must say the same version as the build
 * file. Plain JVM, run from the module directory {@code app}.
 */
public class FastlaneMetadataTest {

    private static final File ROOT = new File("..");
    private static final File METADATA = new File(ROOT, "fastlane/metadata/android");
    private static final String[] LOCALES = {"en-US", "de-DE"};

    private static String read(File file) throws IOException {
        assertTrue(file.getPath(), file.isFile());
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static String gradle(String name) throws IOException {
        Matcher m = Pattern.compile("\\b" + name + "\\s+'?([^'\\s]+)'?").matcher(read(new File(ROOT, "app/build.gradle")));
        assertTrue(name, m.find());
        return m.group(1);
    }

    /** The size of a PNG from its header: 8 bytes signature, then the IHDR chunk with the width and the height. */
    private static int[] pngSize(File file) throws IOException {
        byte[] b = Files.readAllBytes(file.toPath());
        assertTrue(file.getPath() + " is no PNG", b.length > 24 && b[0] == (byte) 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G');
        return new int[]{u32(b, 16), u32(b, 20)};
    }

    private static int u32(byte[] b, int at) {
        return (b[at] & 0xff) << 24 | (b[at + 1] & 0xff) << 16 | (b[at + 2] & 0xff) << 8 | (b[at + 3] & 0xff);
    }

    @Test
    public void everyLocaleHasTheThreeTexts() throws Exception {
        for (String locale : LOCALES) {
            for (String name : new String[]{"title.txt", "short_description.txt", "full_description.txt"}) {
                assertFalse(locale + "/" + name, read(new File(METADATA, locale + "/" + name)).trim().isEmpty());
            }
        }
    }

    @Test
    public void theTextsAreWithinTheLimitsOfTheStore() throws Exception {
        for (String locale : LOCALES) {
            assertTrue(locale + " title", read(new File(METADATA, locale + "/title.txt")).trim().length() <= 30);
            assertTrue(locale + " short description", read(new File(METADATA, locale + "/short_description.txt")).trim().length() <= 80);
            assertTrue(locale + " full description", read(new File(METADATA, locale + "/full_description.txt")).length() <= 4000);
        }
    }

    @Test
    public void theTitleAndTheShortDescriptionAreOneLine() throws Exception {
        for (String locale : LOCALES) {
            assertFalse(locale, read(new File(METADATA, locale + "/title.txt")).trim().contains("\n"));
            assertFalse(locale, read(new File(METADATA, locale + "/short_description.txt")).trim().contains("\n"));
        }
    }

    @Test
    public void theChangelogOfTheCurrentVersionExistsInEveryLocaleAndIsShort() throws Exception {
        String code = gradle("versionCode");
        for (String locale : LOCALES) {
            File changelog = new File(METADATA, locale + "/changelogs/" + code + ".txt");
            String text = read(changelog);
            assertFalse(changelog.getPath(), text.trim().isEmpty());
            assertTrue(changelog.getPath(), text.getBytes(StandardCharsets.UTF_8).length <= 500);
        }
    }

    @Test
    public void everyChangelogIsNamedAfterAVersionCodeThatIsNotNewerThanTheBuild() throws Exception {
        int current = Integer.parseInt(gradle("versionCode"));
        for (String locale : LOCALES) {
            File[] files = new File(METADATA, locale + "/changelogs").listFiles();
            assertTrue(locale, files != null && files.length > 0);
            for (File f : files) {
                assertTrue(f.getName(), f.getName().matches("\\d+\\.txt"));
                assertTrue(f.getName(), Integer.parseInt(f.getName().replace(".txt", "")) <= current);
            }
        }
    }

    @Test
    public void theIconIsASquarePngOf512Pixels() throws Exception {
        for (String locale : LOCALES) {
            int[] size = pngSize(new File(METADATA, locale + "/images/icon.png"));
            assertEquals(locale, 512, size[0]);
            assertEquals(locale, 512, size[1]);
        }
    }

    @Test
    public void theFeatureGraphicIs1024By500() throws Exception {
        for (String locale : LOCALES) {
            int[] size = pngSize(new File(METADATA, locale + "/images/featureGraphic.png"));
            assertEquals(locale, 1024, size[0]);
            assertEquals(locale, 500, size[1]);
        }
    }

    @Test
    public void everyLocaleHasAtLeastThreePhoneScreenshotsOfAPhoneFormat() throws Exception {
        for (String locale : LOCALES) {
            File[] shots = new File(METADATA, locale + "/images/phoneScreenshots").listFiles();
            assertTrue(locale, shots != null && shots.length >= 3);
            for (File shot : shots) {
                assertTrue(shot.getName(), shot.getName().matches("\\d+\\.png"));
                int[] size = pngSize(shot);
                // a portrait phone: the long side is 1.5 to 2.5 times the short side, and the picture is big enough to read
                assertTrue(shot.getPath(), size[1] > size[0]);
                assertTrue(shot.getPath(), size[1] * 2 >= size[0] * 3 && size[1] * 2 <= size[0] * 5);
                assertTrue(shot.getPath(), size[0] >= 320);
            }
        }
    }

    @Test
    public void theDraftOfTheRecipeNamesTheVersionOfTheBuild() throws Exception {
        String recipe = read(new File(ROOT, "fdroid/de.yaacc.yaasp.yml"));
        String name = gradle("versionName");
        String code = gradle("versionCode");
        assertTrue(recipe, recipe.contains("versionName: " + name + "\n"));
        assertTrue(recipe, recipe.contains("versionCode: " + code + "\n"));
        assertTrue(recipe, recipe.contains("commit: v" + name + "\n"));
        assertTrue(recipe, recipe.contains("CurrentVersion: " + name + "\n"));
        assertTrue(recipe, recipe.contains("CurrentVersionCode: " + code + "\n"));
    }

    /** The schema of YAACC: 6.1.0 is 60100, 4.3.1 is 40301 (major * 10000 + minor * 100 + patch), so the changelogs are named alike. */
    @Test
    public void theVersionCodeFollowsTheSchemaOfYaacc() throws Exception {
        Matcher m = Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+)").matcher(gradle("versionName"));
        assertTrue(m.matches());
        int expected = Integer.parseInt(m.group(1)) * 10000 + Integer.parseInt(m.group(2)) * 100 + Integer.parseInt(m.group(3));
        assertEquals(expected, Integer.parseInt(gradle("versionCode")));
    }

    @Test
    public void theRecipeNamesThePackageOfTheBuild() throws Exception {
        assertEquals("de.yaacc.yaasp", gradle("applicationId"));
        assertTrue(new File(ROOT, "fdroid/de.yaacc.yaasp.yml").isFile());
    }
}
