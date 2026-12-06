# MODEL.md

## Task

Classify a 160x160 hand crop into one of 24 FSL letters (A to Y without J and Z).

## Models

### Baseline CNN
4 convolutional blocks trained from scratch.

### MobileNetV2 (final architecture)
ImageNet weights, two-phase fine-tuning (train the new head first, then unfreeze top layers at a low learning rate). Chosen because it is small and fast enough for real-time use on a phone.

### Phone fine-tuning
- **v1:** the original MobileNetV2 fine-tuned on FSL + person 1 phone data. lr 1e-5, class weights, early stopping on FSL val.
- **v2:** same recipe with person 2 added to training. This is the model in the app.

Phone training used at most 150 crops per letter per folder (`PHONE_CAP`) to limit near-duplicate frames.

## Results

FSL numbers are on the 493-image test set (about +/-3 points of noise). Gains under about 3 points are treated as unproven.

| Model | FSL val acc | FSL test acc / macro-F1 | New-person acc / macro-F1 |
|---|---|---|---|
| Baseline CNN | 65.2% | 66.7% / 0.653 | not run |
| MobileNetV2 | 89.1% | 86.6% / 0.856 | 53.2% / 0.514 |
| MobileNetV2 continued on FSL + ASL | 90.0% | 87.6% / 0.874 | not run (gain within noise) |
| Fresh MobileNetV2 on FSL + ASL | 81.9% | 80.9% / 0.796 | not run, worse, not used |
| Phone v1 | 89.6% | not run | 72.5% / 0.702 |
| Phone v2 (in app) | 90.9% (F1 0.906) | not run | no held-out test |

## What the results mean

- MobileNetV2 beats the baseline by about 20 points on the FSL test set.
- FSL accuracy overstates real use. On a new phone user the original model fell from 86.6% to 53.2%.
- Phone fine-tuning (v1) raised new-person accuracy to 72.5%, a gain well above the noise. **This number belongs to v1 only.**
- v2 is in the app. Its evidence is FSL val 90.9% (within noise of v1) and informal phone testing. **We do not claim v2 is better than v1.**
- Only one held-out person ever existed, and one person's frames are near-duplicates, so 72.5% is directional.
- Overfitting persists (train about 97% vs val about 90%). More people would help more than more epochs.
- Adding ASL data did not help and is not in the final model.

## Per-letter findings (v1, on the new person)

- Improved vs original (F1): E 0.33 to 0.83, T 0.62 to 0.84, U 0.45 to 0.73, X 0.46 to 0.77
- Still weak: D (recall 0.18), H (recall 0.27, called P), M is a sink (N, A, B called M), V (37 of 91 called W), G (called L, X), N (F1 0.47), X (precision 0.63)

## Letter stabilizer

Per-frame predictions flicker, so a letter is only added to the word after it is held steady.

Parameters: [HOLD TIME], [MIN CONFIDENCE], [OTHER PARAMS FROM LetterStabilizer.kt]
How chosen: [e.g. tuned by hand during phone testing. CONFIRM]

## Export

```python
conv = tf.lite.TFLiteConverter.from_keras_model(m)
conv.optimizations = [tf.lite.Optimize.DEFAULT]
conv.target_spec.supported_types = [tf.float16]
```

Output: `fsl_model.tflite` (float16), input 1x160x160x3 float32 raw 0-255 RGB, 24 outputs in `labels.txt` order.

## Not done

- No test on a third person
- No on-device accuracy benchmark
- No J, Z or Ñ (needs a motion model)
