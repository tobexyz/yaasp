#!/usr/bin/env python3
"""Draws the icon (512x512) and the feature graphic (1024x500) of the store listing into fastlane/metadata/android/<locale>/images/.

The icon is the launcher icon of the app (app/src/main/res/mipmap-*/ic_launcher.png) drawn again at 512 pixels, because the launcher icon
has only 192 pixels. It is an own, simple drawing (a rounded square, a play triangle and two sound arcs); no logo of any project is used.
If the launcher icon changes, change the constants in icon() and run this again:

    python3 tools/store-images.py

Needs Pillow and the DejaVu Sans fonts. The phone screenshots are not made here: they are screenshots of the app (see fdroid/README.md).
"""
import os
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
METADATA = os.path.join(ROOT, "fastlane", "metadata", "android")
NAVY = (31, 58, 95, 255)
WHITE = (245, 245, 245, 255)
BLUE = (120, 190, 255, 255)
# one English tagline for every locale: the graphic is not translated (the texts of the store listing are)
TAGLINE = "Sendspin player for old and new Android devices"
LOCALES = ("en-US", "de-DE")
FONT_BOLD = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
SUPER = 4  # drawn four times bigger and scaled down: smooth edges


def icon(size):
    """The launcher icon: a rounded square, a play triangle and two sound arcs. The numbers are in the 192-pixel grid of the launcher icon."""
    k = size / 192 * SUPER
    img = Image.new("RGBA", (size * SUPER, size * SUPER), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle([0, 0, size * SUPER - 1, size * SUPER - 1], radius=33 * k, fill=NAVY)
    d.polygon([(65 * k, 65 * k), (117 * k, 96 * k), (65 * k, 126 * k)], fill=WHITE)
    for radius in (73.2, 92.4):
        d.arc([(65.5 - radius) * k, (96 - radius) * k, (65.5 + radius) * k, (96 + radius) * k], -39.5, 39.5, fill=BLUE, width=int(8.5 * k))
    return img.resize((size, size), Image.LANCZOS)


def feature_graphic(tagline):
    img = Image.new("RGBA", (1024, 500), NAVY)
    big = icon(280)
    img.alpha_composite(big, (70, 110))
    d = ImageDraw.Draw(img)
    d.text((400, 170), "yaasp", font=ImageFont.truetype(FONT_BOLD, 120), fill=WHITE)
    # the tagline is cut into lines that fit the space right of the icon
    font = ImageFont.truetype(FONT, 36)
    lines, line = [], ""
    for word in tagline.split():
        trial = (line + " " + word).strip()
        if d.textlength(trial, font=font) > 580 and line:
            lines.append(line)
            line = word
        else:
            line = trial
    lines.append(line)
    for i, text in enumerate(lines):
        d.text((404, 310 + i * 48), text, font=font, fill=BLUE)
    return img.convert("RGB")


def main():
    for locale in LOCALES:
        folder = os.path.join(METADATA, locale, "images")
        os.makedirs(folder, exist_ok=True)
        icon(512).save(os.path.join(folder, "icon.png"), optimize=True)
        feature_graphic(TAGLINE).save(os.path.join(folder, "featureGraphic.png"), optimize=True)
        print("written", folder)


if __name__ == "__main__":
    main()
