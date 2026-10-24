"""Recompute nominal sRGB contrast and render the research contact sheet.

Run with a Python that has Pillow. No Android runtime or device is used.
"""
import json
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
DATA = json.loads((HERE / "palettes.json").read_text())


def luminance(color):
    channels = [int(color[i:i + 2], 16) / 255 for i in (1, 3, 5)]
    linear = [v / 12.92 if v <= .04045 else ((v + .055) / 1.055) ** 2.4 for v in channels]
    return sum(v * w for v, w in zip(linear, (.2126, .7152, .0722)))


def contrast(background, foreground):
    a, b = sorted((luminance(background), luminance(foreground)))
    return (b + .05) / (a + .05)


def lines(text, font, width):
    result, current = [], ""
    for char in text:
        if font.getlength(current + char) > width and current:
            # Keep closing punctuation with the preceding character in this
            # comparison sheet; an isolated comma distracts from color review.
            if char in "，。！？；：、）》」』”’" and len(current) > 1:
                result.append(current[:-1])
                current = current[-1] + char
            else:
                result.append(current)
                current = char
        else:
            current += char
    if current:
        result.append(current)
    return result


def main():
    measurements = []
    for group in ("palettes", "referenceSamples", "sourcePairs"):
        for palette in DATA[group]:
            value = contrast(palette["background"], palette["foreground"])
            row = {"group": group, "name": palette.get("name", palette.get("image")),
                   "contrast": round(value, 4), "AA_normal_text": value >= 4.5,
                   "AAA_normal_text": value >= 7,
                   "background_relative_luminance": round(luminance(palette["background"]), 6)}
            if "clearForeground" in palette:
                row["clear_contrast"] = round(contrast(palette["background"], palette["clearForeground"]), 4)
                assert row["clear_contrast"] >= 7
            if palette.get("status") in ("recommend", "reserve"):
                assert value >= 4.5, palette["name"]
            measurements.append(row)
    (HERE / "measurements.json").write_text(json.dumps(measurements, ensure_ascii=False, indent=2) + "\n")
    fonts = ROOT / "app/app/src/main/res/font"
    wenkai = str(fonts / "reader_wenkai.ttf")
    heading = ImageFont.truetype(wenkai, 45)
    label = ImageFont.truetype(wenkai, 31)
    small = ImageFont.truetype(wenkai, 24)
    body = ImageFont.truetype(wenkai, 34)
    image = Image.new("RGB", (1800, 1720), "#F4F4F2")
    draw = ImageDraw.Draw(image)
    draw.text((55, 32), "阅读配色研究 · 四套主推，另留两套备选", font=heading, fill="#292C2B")
    draw.text((57, 99), "同一段落 / 应用内置文楷 / 原貌字色 / 色值为研究候选，尚未接入应用", font=small, fill="#555A57")
    palettes = [p for p in DATA["palettes"] if p["status"] in ("recommend", "reserve")]
    for index, palette in enumerate(palettes):
        column, row = index % 3, index // 3
        x, y = 55 + column * 575, 160 + row * 775
        w, h = 540, 620
        b, f = palette["background"], palette["foreground"]
        draw.rectangle((x, y, x + w, y + h), fill=b)
        draw.text((x + 32, y + 26), "雨后的长街", font=label, fill=f)
        cursor = y + 95
        for paragraph in DATA["sample"][:2]:
            for line in lines("　　" + paragraph, body, w - 64):
                draw.text((x + 32, cursor), line, font=body, fill=f)
                cursor += 58
            cursor += 25
        tag = "主推" if palette["status"] == "recommend" else "备选 · 暂不纳入"
        draw.text((x, y + h + 17), f"{palette['name']} · {tag}", font=label, fill="#292C2B")
        draw.text((x, y + h + 62), f"底 {b} / 字 {f}", font=small, fill="#555A57")
        draw.text((x, y + h + 99), f"名义对比度 {contrast(b, f):.2f}:1", font=small, fill="#555A57")
    draw.text((57, 1690), "2026-10-23 · 对比度不是舒适度排名；此图为色样排版，非 Android 设备截图。", font=small, fill="#555A57")
    image.save(HERE / "preview.png")
    for row in measurements:
        print(f"{row['group']}: {row['name']} {row['contrast']:.2f}:1 AA={row['AA_normal_text']} AAA={row['AAA_normal_text']}")
    print("preview.png rendered with bundled reader_wenkai.ttf")


if __name__ == "__main__":
    main()
