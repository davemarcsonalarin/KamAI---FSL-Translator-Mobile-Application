"""
Build a pooled dataset: your FSL split (train/val/test) + capped ASL frames in train only.

  python add_asl_to_split.py ASL_ROOT FSL_SPLIT OUT [--per-video 100] [--per-class 400]

ASL_ROOT  folder that contains Train/ and Test/ (class-per-folder, e.g. Train/V/V1.mp4-img-12.jpg)
FSL_SPLIT your fsl_split3 (train/ val/ test/ with class folders)
OUT       new folder; FSL_SPLIT is copied in untouched, ASL frames are added to OUT/train

val/ and test/ stay 100% FSL, so model selection and the final score remain honest.
ASL's own Test folder goes to OUT/asl_test as an extra out-of-domain check only.
"""
import argparse, csv, re, shutil
from pathlib import Path
import numpy as np

VID = re.compile(r"^([A-Z]\d+)\.mp4-img-(\d+)\.jpg$")


def even_sample(items, k):
    if len(items) <= k:
        return items
    idx = np.linspace(0, len(items) - 1, k).round().astype(int)
    return [items[i] for i in sorted(set(idx))]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("asl_root"); ap.add_argument("fsl_split"); ap.add_argument("out")
    ap.add_argument("--per-video", type=int, default=100)
    ap.add_argument("--per-class", type=int, default=400)
    a = ap.parse_args()

    asl, fsl, out = Path(a.asl_root), Path(a.fsl_split), Path(a.out)
    if out.exists():
        raise SystemExit(f"{out} already exists; delete it or pick another name")
    shutil.copytree(fsl, out)

    classes = sorted(p.name for p in (out / "train").iterdir() if p.is_dir())
    rows = []
    for c in classes:
        cdir = asl / "Train" / c
        if not cdir.is_dir():
            print(f"[warn] no ASL Train folder for {c}"); continue
        by_vid = {}
        for f in cdir.iterdir():
            if f.name.startswith("._"):          # Mac resource-fork junk
                continue
            m = VID.match(f.name)
            if m:
                by_vid.setdefault(m.group(1), []).append((int(m.group(2)), f))
        picked = []
        for vid, fr in by_vid.items():
            fr.sort(key=lambda t: t[0])
            picked += [(vid, f) for _, f in even_sample(fr, a.per_video)]
        if len(picked) > a.per_class:            # thin evenly across all videos
            picked = even_sample(picked, a.per_class)
        for vid, f in picked:
            dst = out / "train" / c / f"asl_{f.name}"
            shutil.copy2(f, dst)
            rows.append(["asl", c, vid, "train", dst.name])
        print(f"{c}: {len(by_vid)} videos -> {len(picked)} ASL frames added")

    tdir = asl / "Test"
    if tdir.is_dir():
        for c in classes:
            (out / "asl_test" / c).mkdir(parents=True, exist_ok=True)
            for f in (tdir / c).glob("*.jpg") if (tdir / c).is_dir() else []:
                if not f.name.startswith("._"):
                    shutil.copy2(f, out / "asl_test" / c / f"asl_{f.name}")

    with open(out / "asl_added.csv", "w", newline="") as fh:
        w = csv.writer(fh); w.writerow(["source", "class", "video", "split", "file"]); w.writerows(rows)
    print("done:", len(rows), "ASL frames added to train")


if __name__ == "__main__":
    main()
