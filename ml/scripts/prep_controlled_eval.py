"""
Sample the "Controlled Evaluation Dataset" into a small test folder.

  python prep_controlled_eval.py "<...>\\Controlled Evaluation Dataset" OUT [--per-video 60]

Takes evenly spaced frames from each clip (e.g. A.MOV, A2.MOV) and copies them to
OUT/asl_test/<letter>/asl_<name>.jpg. Then crop them like the app does:

  python crop_asl_hands.py OUT hand_landmarker.task

Use the result ONLY for testing, never for training.
"""
import argparse, re, shutil
from pathlib import Path

CLIP = re.compile(r"^(.+?\.MOV)-img-(\d+)\.jpg$", re.I)


def even_sample(items, k):
    n = len(items)
    if n <= k:
        return items
    return [items[i] for i in sorted({round(j * (n - 1) / (k - 1)) for j in range(k)})]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("src"); ap.add_argument("out")
    ap.add_argument("--per-video", type=int, default=60)
    a = ap.parse_args()
    src, out = Path(a.src), Path(a.out)
    if out.exists():
        raise SystemExit(f"{out} already exists; delete it or pick another name")
    total = 0
    for cdir in sorted(p for p in src.iterdir() if p.is_dir()):
        clips = {}
        for f in cdir.iterdir():
            if f.name.startswith("._"):
                continue
            m = CLIP.match(f.name)
            if m:
                clips.setdefault(m.group(1), []).append((int(m.group(2)), f))
        n = 0
        (out / "asl_test" / cdir.name).mkdir(parents=True)
        for clip, fr in clips.items():
            fr.sort(key=lambda t: t[0])
            for _, f in even_sample(fr, a.per_video):
                shutil.copy2(f, out / "asl_test" / cdir.name / f"asl_{f.name}")
                n += 1
        total += n
        print(f"{cdir.name}: {len(clips)} clips -> {n} frames")
    print("done:", total)


if __name__ == "__main__":
    main()
