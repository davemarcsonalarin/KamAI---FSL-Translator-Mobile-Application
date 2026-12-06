"""
Build contact sheets from a dataset where each class is its own folder
(for example Collated/A/*.jpg, Collated/B/*.jpg, ...).

Usage:
    python make_folder_contact_sheets.py DATASET_FOLDER [OUT_DIR]

DATASET_FOLDER is the folder that contains the per-letter subfolders. If you
point it one level too high (for example the unzipped archive), the script
searches downward for folders that contain images.

Each row shows one class with images sampled evenly across the whole folder,
so you see variety instead of near-identical neighboring frames.
Requires: pip install pillow
"""
import os
import sys

from PIL import Image, ImageDraw, ImageOps

EXTS = (".jpg", ".jpeg", ".png", ".bmp", ".webp")
TILE = 120          # tile size in pixels
COLS = 8            # sample images per class
LABEL_W = 80        # width of label column
ROWS_PER_SHEET = 9  # classes per output image


def class_folders(root):
    """Return {class_name: [image paths]} for every folder that holds images."""
    found = {}
    for dirpath, _dirs, files in os.walk(root):
        imgs = sorted(f for f in files if f.lower().endswith(EXTS))
        if imgs:
            name = os.path.basename(dirpath)
            found[name] = [os.path.join(dirpath, f) for f in imgs]
    return found


def even_sample(items, k):
    if len(items) <= k:
        return items
    step = (len(items) - 1) / (k - 1)
    return [items[round(i * step)] for i in range(k)]


def fit_tile(path):
    im = Image.open(path).convert("RGB")
    im = ImageOps.contain(im, (TILE, TILE))
    tile = Image.new("RGB", (TILE, TILE), "white")
    tile.paste(im, ((TILE - im.width) // 2, (TILE - im.height) // 2))
    return tile


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    root = sys.argv[1]
    out_dir = sys.argv[2] if len(sys.argv) > 2 else "contact_sheets"
    os.makedirs(out_dir, exist_ok=True)

    classes = class_folders(root)
    if not classes:
        sys.exit("No image folders found under " + root)
    names = sorted(classes, key=lambda n: (len(n), n))
    print(f"Found {len(names)} class folders:")
    for n in names:
        print(f"  {n}: {len(classes[n])} images")

    groups = [names[i:i + ROWS_PER_SHEET] for i in range(0, len(names), ROWS_PER_SHEET)]
    for n, group in enumerate(groups, 1):
        sheet = Image.new("RGB", (LABEL_W + COLS * TILE, len(group) * TILE), "white")
        draw = ImageDraw.Draw(sheet)
        for r, name in enumerate(group):
            draw.text((8, r * TILE + TILE // 2 - 6),
                      f"{name}\n(n={len(classes[name])})", fill="black")
            for c, path in enumerate(even_sample(classes[name], COLS)):
                try:
                    sheet.paste(fit_tile(path), (LABEL_W + c * TILE, r * TILE))
                except Exception as e:  # unreadable image
                    print("skipped", path, e)
        out = os.path.join(out_dir, f"folder_sheet_{n}.jpg")
        sheet.save(out, quality=85)
        print("wrote", out)


if __name__ == "__main__":
    main()
