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
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The texts of the app: every language has every string, with the same placeholders, and the log viewer and the about dialog have theirs. Plain JVM. */
public class StringsTest {

    private static final Pattern STRING = Pattern.compile("<string name=\"([^\"]+)\"[^>]*>(.*?)</string>", Pattern.DOTALL);
    private static final Pattern PLACEHOLDER = Pattern.compile("%\\d\\$[sd]");
    private static final String[] LANGUAGES = {"values-de"};

    private static Map<String, String> read(String dir) throws Exception {
        File file = new File("src/main/res/" + dir + "/strings.xml");
        assertTrue(file.getPath(), file.isFile());
        Matcher m = STRING.matcher(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        Map<String, String> strings = new TreeMap<>();
        while (m.find()) {
            strings.put(m.group(1), m.group(2));
        }
        return strings;
    }

    private static TreeSet<String> placeholders(String text) {
        TreeSet<String> found = new TreeSet<>();
        Matcher m = PLACEHOLDER.matcher(text);
        while (m.find()) {
            found.add(m.group());
        }
        return found;
    }

    @Test
    public void everyLanguageHasExactlyTheStringsOfTheDefault() throws Exception {
        Map<String, String> base = read("values");
        for (String dir : LANGUAGES) {
            assertEquals(dir, base.keySet(), read(dir).keySet());
        }
    }

    @Test
    public void everyTranslationKeepsThePlaceholdersOfTheDefault() throws Exception {
        Map<String, String> base = read("values");
        for (String dir : LANGUAGES) {
            Map<String, String> translated = read(dir);
            for (Map.Entry<String, String> e : base.entrySet()) {
                assertEquals(dir + ": " + e.getKey(), placeholders(e.getValue()), placeholders(translated.get(e.getKey())));
            }
        }
    }

    @Test
    public void noStringIsEmpty() throws Exception {
        for (String dir : new String[]{"values", "values-de"}) {
            for (Map.Entry<String, String> e : read(dir).entrySet()) {
                assertTrue(dir + ": " + e.getKey(), !e.getValue().trim().isEmpty());
            }
        }
    }

    @Test
    public void theLogViewerAndTheAboutDialogHaveTheirTexts() throws Exception {
        Map<String, String> base = read("values");
        for (String key : new String[]{"menu_log", "menu_about", "log_title", "log_pause", "log_resume", "log_clear", "log_level",
                "log_copy", "log_share", "log_empty", "log_error", "log_level_v", "log_level_d", "log_level_i", "log_level_w",
                "log_level_e", "about_title", "about_version", "about_text"}) {
            assertTrue(key, base.containsKey(key));
        }
    }

    @Test
    public void theAboutTextNamesTheLicenceAndTheSource() throws Exception {
        String about = read("values").get("about_text");
        assertTrue(about.contains("GPL") || about.contains("General Public License"));
        assertTrue(about.contains("https://github.com/tobexyz/yaasp"));
    }

    @Test
    public void theVersionLineTakesTheVersionNameAndCode() throws Exception {
        assertEquals(new TreeSet<>(java.util.Arrays.asList("%1$s", "%2$d")), placeholders(read("values").get("about_version")));
    }
}
