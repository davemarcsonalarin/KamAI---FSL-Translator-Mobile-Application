# KamAI

**KamAI = kamay (Filipino for "hand") + AI**

An offline, real-time Android app that reads Filipino Sign Language (FSL) fingerspelling from the phone camera and builds words letter by letter.

- **Course:** CpE Elective 1 (Applied Machine Learning and Software Development), 1st sem AY 2026-2027
- **School:** Caraga State University Cabadbaran Campus
- **Instructor:** Issa Joyce C. Carsula
- **Team:** Dave Marcson S. Alarin, Razel Sweet G. Gallardo

![KamAI app](docs/screenshots/screenshot.png)

## What it does

Point the camera at a hand signing a letter. KamAI detects the hand, crops it, classifies the letter, and adds it to a word once the sign is held steady. Everything runs on the phone. No internet is needed.

Covers **24 static letters**: A to Y without J and Z (J and Z need motion; Ñ is not covered).

## Pipeline

```
CameraX frame
   -> MediaPipe Hand Landmarker (find the hand)
   -> square hand crop, resized to 160x160
   -> TFLite MobileNetV2 (float16, raw 0-255 RGB input)
   -> letter stabilizer (hold-to-commit)
   -> word builder
```

## Features

1. Live camera capture with real-time letter prediction and confidence
2. Hold-to-commit stabilizer with progress bar (avoids flickering letters)
3. Word builder: Space, Delete, Clear, Copy
4. Settings sheet: debug readout (hand ms, model ms, fps), haptics, text size, About
5. Permission and error states (camera denied, no hand detected, model load failure)

## Setup

Requirements: Android Studio, a phone running Android 9 or newer (minSdk 28), USB debugging on.

1. Clone the repo.
2. Open the `app/` folder in Android Studio and let Gradle sync.
3. Make sure these two files are in `app/src/main/assets/`:
   - `fsl_model.tflite` (from `models/`)
   - `hand_landmarker.task` (MediaPipe model, see Credits; not included if too large, download it from the MediaPipe site)
4. Connect the phone and press Run.

Key versions: CameraX 1.4.1, MediaPipe tasks-vision 1.3.0, LiteRT 1.4.1, compileSdk/targetSdk 37.

## Usage

1. Open KamAI and allow camera access.
2. Hold one hand in view against a plain background with good light.
3. Hold the sign steady until the progress bar fills. The letter is added to the word box.
4. Use Space, Delete, Clear or Copy as needed.

## Results summary

Full details are in [`docs/MODEL.md`](docs/MODEL.md).

| Model | FSL test accuracy | New-person accuracy |
|---|---|---|
| Baseline CNN (from scratch) | 66.7% | not run |
| MobileNetV2 (ImageNet, 2-phase fine-tune) | 86.6% | 53.2% |
| MobileNetV2 + phone fine-tune (v1) | not run | 72.5% |

- FSL test accuracy overstates real use. On a person the model never saw, the original MobileNetV2 dropped from 86.6% to 53.2%.
- Fine-tuning on phone-collected hand crops raised that to 72.5% (v1).
- The model in the app is **v2** (v1 recipe plus a second person in training). It has no held-out person test. It performed well in informal testing. We do not claim v2 is better than v1.

## Limitations

- Only 24 static letters. No J, Z, Ñ, words or phrases.
- Only one held-out person was ever tested, and frames from one person are near-duplicates, so 72.5% is a rough indication, not a precise number.
- Test sets are small (about +/-3 points of noise).
- Weak letters on a new person: D, H, M (acts as a sink), V (confused with W), G, N.
- Less accurate in poor lighting or cluttered backgrounds.
- The model overfits (train about 97% vs val about 90%). More people would help more than more epochs.

## AI tool disclosure

Claude (Anthropic) was used for code, model training scripts, documentation and report drafting. The team can explain all components.

## Dataset

See [`docs/DATASET.md`](docs/DATASET.md). Datasets are not stored in this repo.

- FSL fingerspelling (Kaggle): https://www.kaggle.com/datasets/japorton/fsl-dataset, license CC0 1.0 (https://creativecommons.org/publicdomain/zero/1.0/)
- Team phone crops (hand-only): sample in data/phone_data_sample/ (10 frames per letter per person), full set: https://drive.google.com/drive/folders/1scLDdHBtmFaxoQLCF2LXbj5fsK2JhU1M?usp=sharing

## Credits and licenses

- Kaggle FSL fingerspelling dataset (Porton): https://www.kaggle.com/datasets/japorton/fsl-dataset, license CC0 1.0 (https://creativecommons.org/publicdomain/zero/1.0/). Changes: removed duplicates, regrouped into train/val/test, resized to 160x160.
- MediaPipe Hand Landmarker (Google), Apache 2.0
- TensorFlow / LiteRT (Google), Apache 2.0
- CameraX (Android Jetpack), Apache 2.0
- ASL dataset (Mendeley Data, https://data.mendeley.com/datasets/jdyksv2jhh/1), license CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/). Changes: hand-cropped with MediaPipe and resized. Used only in a pooled experiment that did not help. Not in the final model.

## Repo layout

```
app/                 Android project
ml/notebooks/        fsl_train_and_export, fsl_phone_finetune, fsl_phone_finetune_v2
ml/scripts/          dedupe_and_split.py, crop scripts
models/              fsl_model.tflite, .keras files
results/             reports, confusion matrices, results json
docs/                DATASET.md, MODEL.md, screenshots
```

Notebooks contain absolute Windows paths. Change the path config cell at the top before running them.

