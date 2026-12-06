import argparse, os, cv2
import mediapipe as mp
from mediapipe.tasks import python as mpp
from mediapipe.tasks.python import vision

ap = argparse.ArgumentParser()
ap.add_argument("videos_dir")
ap.add_argument("out_dir")
ap.add_argument("model", help="path to hand_landmarker.task")
ap.add_argument("--heldout", nargs="*", default=[], help="person folders to hold out")
ap.add_argument("--step", type=int, default=8)
ap.add_argument("--padding", type=float, default=0.25)
ap.add_argument("--size", type=int, default=160)
a = ap.parse_args()

opts = vision.HandLandmarkerOptions(
    base_options=mpp.BaseOptions(model_asset_path=a.model),
    num_hands=1, min_hand_detection_confidence=0.3)
det = vision.HandLandmarker.create_from_options(opts)

def crop(img):
    h, w = img.shape[:2]
    res = det.detect(mp.Image(image_format=mp.ImageFormat.SRGB,
                              data=cv2.cvtColor(img, cv2.COLOR_BGR2RGB)))
    if not res.hand_landmarks:
        return None
    xs = [p.x * w for p in res.hand_landmarks[0]]
    ys = [p.y * h for p in res.hand_landmarks[0]]
    cx, cy = (min(xs) + max(xs)) / 2, (min(ys) + max(ys)) / 2
    side = max(max(xs) - min(xs), max(ys) - min(ys)) * (1 + 2 * a.padding)
    side = int(min(side, h, w))
    x0 = int(min(max(cx - side / 2, 0), w - side))
    y0 = int(min(max(cy - side / 2, 0), h - side))
    c = img[y0:y0 + side, x0:x0 + side]
    return cv2.resize(c, (a.size, a.size))

kept = {}
for person in sorted(os.listdir(a.videos_dir)):
    pdir = os.path.join(a.videos_dir, person)
    if not os.path.isdir(pdir):
        continue
    split = "heldout" if person in a.heldout else "train"
    for f in sorted(os.listdir(pdir)):
        name, ext = os.path.splitext(f)
        if ext.lower() not in (".mp4", ".mov", ".avi", ".mkv"):
            continue
        letter = name.rstrip("0123456789_ -").upper()
        clip = name  # e.g. A1, used in output filenames
        outd = os.path.join(a.out_dir, split, letter)
        os.makedirs(outd, exist_ok=True)
        cap = cv2.VideoCapture(os.path.join(pdir, f))
        i = n = tot = 0
        while True:
            ok, frame = cap.read()
            if not ok:
                break
            if i % a.step == 0:
                tot += 1
                c = crop(frame)
                if c is not None:
                    cv2.imwrite(os.path.join(outd, f"{person}_{clip}_{i:05d}.jpg"), c)
                    n += 1
            i += 1
        cap.release()
        kept[(person, letter)] = (n, tot)
        print(f"{person} {letter}: kept {n}/{tot}")