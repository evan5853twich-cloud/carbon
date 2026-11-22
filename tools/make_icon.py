#!/usr/bin/env python3
"""Generate the classic pixel-style Carbon launcher icon."""
from pathlib import Path

from PIL import Image, ImageDraw

OUT = Path(__file__).resolve().parent.parent / "packaging" / "carbon.ico"
SCALE = 4  # 64x64 pixel art upscaled to 256x256 with hard pixels


def main() -> None:
    image = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)

    # Dark stone plate with a grass-green bevel.
    draw.rounded_rectangle((2, 2, 61, 61), radius=8, fill=(34, 34, 39, 255),
                           outline=(91, 163, 74, 255), width=3)
    draw.rectangle((6, 6, 57, 9), fill=(67, 124, 54, 255))
    draw.rectangle((6, 55, 57, 58), fill=(20, 20, 24, 255))

    # Chunky "C" made from rectangles instead of a font so it stays crisp.
    green = (110, 194, 88, 255)
    shade = (67, 124, 54, 255)
    draw.rectangle((17, 15, 45, 22), fill=green)
    draw.rectangle((12, 20, 19, 44), fill=green)
    draw.rectangle((17, 42, 45, 49), fill=green)
    draw.rectangle((39, 18, 45, 25), fill=shade)
    draw.rectangle((39, 39, 45, 46), fill=shade)
    draw.rectangle((17, 15, 45, 17), fill=(143, 220, 120, 255))

    # Pickaxe handle and head across the C.
    handle = [(31, 45), (34, 42), (38, 37), (42, 32), (45, 27)]
    for point in handle:
        draw.rectangle((point[0], point[1], point[0] + 3, point[1] + 3),
                       fill=(139, 105, 62, 255))
    draw.rectangle((42, 22, 52, 27), fill=(190, 198, 202, 255))
    draw.rectangle((46, 18, 52, 24), fill=(220, 226, 229, 255))
    draw.rectangle((38, 25, 44, 31), fill=(150, 158, 162, 255))

    # Pixel sparkle.
    draw.rectangle((10, 10, 12, 12), fill=(200, 240, 190, 255))
    draw.rectangle((9, 11, 13, 11), fill=(200, 240, 190, 255))

    big = image.resize((64 * SCALE, 64 * SCALE), Image.Resampling.NEAREST)
    OUT.parent.mkdir(parents=True, exist_ok=True)
    big.save(OUT, sizes=[(16, 16), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)])
    print(f"wrote {OUT}")


if __name__ == "__main__":
    main()
