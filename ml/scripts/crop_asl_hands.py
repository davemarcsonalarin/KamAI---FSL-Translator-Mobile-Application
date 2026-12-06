"""
Crop the ASL frames in your pooled folder down to the hand, like the app does.

  python crop_asl_hands.py POOLED_DIR hand_landmarker.task [--padding 0.25] [--size 160]

Only files starting with "asl_" are touched (train/ and asl_test/); your FSL images are left alone.
Each frame is replaced by a square crop around the detected hand. Frames where no hand is
found are deleted. Re-running add_asl_to_split.py regenerates the originals if you need them.

hand_landmarker.task is the same file in your app's assets folder.
Requires: pip install mediapipe opencv-python
"""
import argparse
from pathlib import Path
import cv2
import numpy as np
import mediapipe as mp
from mediapipe.tasks import python as mpt
from mediapipe.tasks.python import vision


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("pooled_dir"); ap.add_argument("model")
    ap.add_argument("--padding", type=float, default=0.25)   # match CROP_PADDING in HandTracker.kt
    ap.add_argument("--size", type=int, default=160)
    a = ap.parse_args()

    det = vision.HandLandmarker.create_from_options(vision.HandLandmarkerOptions(
        base_options=mpt.BaseOptions(model_asset_path=a.model),
        running_mode=vision.RunningMode.IMAGE, num_hands=1,
        min_hand_detection_confidence=0.3))

    root = Path(a.pooled_dir)
    files = [f for sub in ("train", "asl_test") if (root / sub).is_dir()
             for f in (root / sub).rglob("asl_*.jpg")]
    kept = dropped = 0
    dropped_by = {}
    for i, f in enumerate(files, 1):
        img = cv2.imdecode(np.fromfile(str(f), np.uint8), cv2.IMREAD_COLOR)
        res = None
        if img is not None:
            rgb = cv2.cvtColor(img, cv2.COLOR_BGR2RGB)
            res = det.detect(mp.Image(image_format=mp.ImageFormat.SRGB, data=np.ascontiguousarray(rgb)))
        if res is None or not res.hand_landmarks:
            f.unlink(); dropped += 1
            dropped_by[f.parent.name] = dropped_by.get(f.parent.name, 0) + 1
            continue
        h, w = img.shape[:2]
        xs = [p.x * w for p in res.hand_landmarks[0]]; ys = [p.y * h for p in res.hand_landmarks[0]]
        cx, cy = (min(xs) + max(xs)) / 2, (min(ys) + max(ys)) / 2
        side = max(max(xs) - min(xs), max(ys) - min(ys)) * (1 + 2 * a.padding)
        s = min(int(round(side)), w, h)           # the square can't be bigger than the frame
        x0 = max(0, min(int(round(cx - s / 2)), w - s))   # slide the square back inside the frame
        y0 = max(0, min(int(round(cy - s / 2)), h - s))   # (real pixels only, no stretched edges)
        crop = cv2.resize(img[y0:y0 + s, x0:x0 + s], (a.size, a.size), interpolation=cv2.INTER_AREA)
        ok, buf = cv2.imencode(".jpg", crop, [cv2.IMWRITE_JPEG_QUALITY, 95])
        buf.tofile(str(f)); kept += 1
        if i % 500 == 0:
            print(f"{i}/{len(files)}")
    print(f"done: {kept} cropped, {dropped} dropped (no hand found)")
    if dropped_by:
        print("dropped per letter:", dict(sorted(dropped_by.items())))


if __name__ == "__main__":
    main()
