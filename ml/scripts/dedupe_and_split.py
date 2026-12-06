"""
Remove near-duplicate images and build a leakage-guarded train/val/test split
for a dataset stored as one folder per class (e.g. Collated/A, Collated/B, ...).

Why: the Kaggle FSL set is cropped from webcam video, so neighboring frames are
almost identical and there are no participant IDs. A random split would put
near-copies of the same frame in both train and test and inflate accuracy.

What it does, per class:
  1. Dedupe: drops an image if a kept image is within --dup bits (perceptual
     dHash, 64 bits). Keeps the first one in natural file order.
  2. Group: links visually similar images into groups ("chains" of frames from
     the same take) so a whole group stays in ONE split. Alternative:
     --group-by blocks uses contiguous runs of the sorted file names.
     Groups are also merged when file names show the same source image, e.g.
     "938.jpg", "938_jpg.rf.<hash>.jpg" and "Q_42 (2).jpg" vs "Q_42.jpg"
     (Roboflow-style augmented or copied files that look different enough to
     escape the hash). Disable with --no-name-merge.
  3. Assign whole groups to train/val/test (default 70/15/15 by image count).
  4. Purge: removes any val/test image that is within --purge bits of an image
     in train (and test images close to val), as a final leakage guard.

Outputs OUT/{train,val,test}/<class>/..., OUT/manifest.csv and a printed summary.
This is a group-based split, NOT a participant split. Say so in your report.

Usage:
    python dedupe_and_split.py DATASET_FOLDER OUT_FOLDER [--exclude J Z]
Requires: pip install pillow
"""
import argparse
import collections
import csv
import os
import random
import re
import shutil
import sys

from PIL import Image

EXTS = (".jpg", ".jpeg", ".png", ".bmp", ".webp")
SPLITS = ("train", "val", "test")
RESAMPLE = getattr(Image, "Resampling", Image).BILINEAR


def natural_key(s):
    return [int(t) if t.isdigit() else t.lower() for t in re.split(r"(\d+)", s)]


def dhash(path, size=8):
    """64-bit difference hash: robust to brightness, sensitive to structure."""
    im = Image.open(path).convert("L").resize((size + 1, size), RESAMPLE)
    px = im.tobytes()  # one byte per pixel in mode "L"
    bits = 0
    for r in range(size):
        for c in range(size):
            bits = (bits << 1) | int(px[r * (size + 1) + c] > px[r * (size + 1) + c + 1])
    return bits


def ham(a, b):
    return bin(a ^ b).count("1")


def name_key(fname):
    """Normalize a file name to a likely 'source image' key."""
    k = re.sub(r"\.[A-Za-z]+$", "", fname)                # extension
    k = re.sub(r"_jpg\.rf\.[0-9a-f]{32}$", "", k)         # Roboflow hash suffix
    k = re.sub(r"\s*\(\d+\)$", "", k)                    # "name (2)"
    k = re.sub(r"\s*-\s*copy$", "", k, flags=re.I)         # "name - Copy"
    k = re.sub(r"-\d+-$", "", k)                           # Roboflow form of "name (2)"
    return k.lower()


def merge_by_name(gid, kept, files):
    """Merge hash groups that contain files with the same normalized name."""
    parent = {g: g for g in set(gid.values())}

    def find(x):
        while parent[x] != x:
            parent[x] = parent[parent[x]]
            x = parent[x]
        return x

    first = {}
    for pos, i in enumerate(kept):
        k = name_key(os.path.basename(files[i]))
        g = gid[pos]
        if k in first:
            ra, rb = find(first[k]), find(g)
            if ra != rb:
                parent[rb] = ra
        else:
            first[k] = g
    return {pos: find(g) for pos, g in gid.items()}


def find_classes(root):
    found = collections.defaultdict(list)
    for dirpath, _dirs, files in os.walk(root):
        imgs = [os.path.join(dirpath, f) for f in files if f.lower().endswith(EXTS)]
        if imgs:
            found[os.path.basename(dirpath)].extend(imgs)
    return found


def chain_groups(hashes, idxs, link):
    """Union-find: link images within `link` bits; return {position: group_id}."""
    parent = list(range(len(idxs)))

    def find(x):
        while parent[x] != x:
            parent[x] = parent[parent[x]]
            x = parent[x]
        return x

    for a in range(len(idxs)):
        for b in range(a + 1, len(idxs)):
            if ham(hashes[idxs[a]], hashes[idxs[b]]) <= link:
                ra, rb = find(a), find(b)
                if ra != rb:
                    parent[rb] = ra
    return {p: find(p) for p in range(len(idxs))}


def assign_groups(groups, total, ratios, rng):
    """Greedy: largest groups first, each to the split furthest below its target."""
    targets = {s: r * total for s, r in zip(SPLITS, ratios)}
    counts = {s: 0 for s in SPLITS}
    order = list(groups.values())
    rng.shuffle(order)
    order.sort(key=len, reverse=True)
    out = {}
    for g in order:
        s = max(SPLITS, key=lambda k: targets[k] - counts[k])
        counts[s] += len(g)
        for pos in g:
            out[pos] = s
    return out


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawTextHelpFormatter)
    ap.add_argument("dataset")
    ap.add_argument("out")
    ap.add_argument("--exclude", nargs="*", default=[], help="class folders to skip, e.g. J Z")
    ap.add_argument("--dup", type=int, default=3, help="dedupe threshold in hash bits (default 3)")
    ap.add_argument("--link", type=int, default=10, help="grouping link threshold (default 10)")
    ap.add_argument("--purge", type=int, default=8, help="cross-split purge threshold (default 8)")
    ap.add_argument("--group-by", choices=["chain", "blocks"], default="chain")
    ap.add_argument("--no-name-merge", action="store_true",
                    help="do not merge groups that share a normalized file name")
    ap.add_argument("--block-size", type=int, default=30)
    ap.add_argument("--ratios", nargs=3, type=float, default=[0.70, 0.15, 0.15])
    ap.add_argument("--seed", type=int, default=42)
    args = ap.parse_args()

    if abs(sum(args.ratios) - 1) > 1e-6:
        sys.exit("--ratios must sum to 1")
    if os.path.exists(args.out) and os.listdir(args.out):
        sys.exit(f"{args.out} exists and is not empty; choose a new folder.")

    rng = random.Random(args.seed)
    skip = {e.lower() for e in args.exclude}
    classes = find_classes(args.dataset)
    names = sorted((n for n in classes if n.lower() not in skip), key=lambda n: (len(n), n))
    if not names:
        sys.exit("No class folders found.")

    rows, summary, name_leaks = [], [], 0
    for name in names:
        files = sorted(classes[name], key=lambda p: natural_key(os.path.basename(p)))
        hashes, ok = {}, []
        for i, p in enumerate(files):
            try:
                hashes[i] = dhash(p)
                ok.append(i)
            except Exception as e:
                print(f"skipped unreadable {p}: {e}")

        # 1. dedupe
        kept = []
        for i in ok:
            if all(ham(hashes[i], hashes[j]) > args.dup for j in kept):
                kept.append(i)

        # 2. group
        if args.group_by == "blocks":
            gid = {p: p // args.block_size for p in range(len(kept))}
        else:
            gid = chain_groups(hashes, kept, args.link)
        if not args.no_name_merge:
            gid = merge_by_name(gid, kept, files)
        groups = collections.defaultdict(list)
        for pos, g in gid.items():
            groups[g].append(pos)
        biggest = max(len(g) for g in groups.values())
        if biggest > 0.5 * len(kept):
            print(f"WARNING class {name}: one group holds {biggest}/{len(kept)} images; "
                  f"lower --link or use --group-by blocks.")
        if len(groups) < 3:
            print(f"WARNING class {name}: only {len(groups)} group(s); split will be uneven.")

        # 3. assign
        split_of = assign_groups(groups, len(kept), args.ratios, rng)

        # 4. purge held-out images that look like training (or val) images
        by_split = {s: [kept[p] for p in range(len(kept)) if split_of[p] == s] for s in SPLITS}
        dropped = 0
        final = {s: [] for s in SPLITS}
        final["train"] = by_split["train"]
        for s, against in (("val", ["train"]), ("test", ["train", "val"])):
            ref = [i for a in against for i in final[a]]
            for i in by_split[s]:
                if any(ham(hashes[i], hashes[j]) <= args.purge for j in ref):
                    dropped += 1
                else:
                    final[s].append(i)

        # leak check: same normalized name in more than one split
        seen = collections.defaultdict(set)
        for s in SPLITS:
            for i in final[s]:
                seen[name_key(os.path.basename(files[i]))].add(s)
        name_leaks += sum(len(v) > 1 for v in seen.values())

        # copy files
        for s in SPLITS:
            d = os.path.join(args.out, s, name)
            os.makedirs(d, exist_ok=True)
            for i in final[s]:
                ext = os.path.splitext(files[i])[1].lower()
                dest = os.path.join(d, f"{name}_{i:04d}{ext}")
                shutil.copy2(files[i], dest)
                rows.append([s, name, dest, files[i], gid[kept.index(i)]])
        summary.append((name, len(files), len(kept), len(groups),
                        len(final["train"]), len(final["val"]), len(final["test"]), dropped))

    with open(os.path.join(args.out, "manifest.csv"), "w", newline="") as f:
        w = csv.writer(f)
        w.writerow(["split", "class", "path", "original_path", "group_id"])
        w.writerows(rows)

    print(f"\n{'class':<6}{'found':>7}{'dedup':>7}{'groups':>8}{'train':>7}{'val':>6}{'test':>6}{'purged':>8}")
    tot = [0] * 7
    for row in summary:
        print(f"{row[0]:<6}{row[1]:>7}{row[2]:>7}{row[3]:>8}{row[4]:>7}{row[5]:>6}{row[6]:>6}{row[7]:>8}")
        for k in range(7):
            tot[k] += row[k + 1]
    print(f"{'ALL':<6}{tot[0]:>7}{tot[1]:>7}{tot[2]:>8}{tot[3]:>7}{tot[4]:>6}{tot[5]:>6}{tot[6]:>8}")
    print(f"\nSame-name keys found in more than one split: {name_leaks}"
          + ("  (expected 0)" if not args.no_name_merge else "  (name merge is off)"))
    print(f"\nManifest: {os.path.join(args.out, 'manifest.csv')}")


if __name__ == "__main__":
    main()
