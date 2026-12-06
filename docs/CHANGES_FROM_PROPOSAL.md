# CHANGES_FROM_PROPOSAL.md

Differences between the approved proposal and the final KamAI project.

| Item | Proposal | Built | Reason |
|---|---|---|---|
| Platform | Streamlit/Flask web app, TFLite optional | Native Android app, fully offline (CameraX, MediaPipe, TFLite) | [CONFIRM: real-time camera use on a phone, works without internet, practical for everyday use] |
| Dataset | In-The-Wild FSL (DLSU), 8,100 images, 100 participants | Kaggle FSL set (Porton) plus team phone-collected hand crops | [WRITE THE REAL REASON: e.g. DLSU access request was not granted in time] |
| Classes | 27 | 24 (A to Y without J, Z) | J and Z need motion, which a single-frame classifier cannot see. Ñ is not covered |
| Split | By participant | Group-based split, near-duplicates kept together. One phone person held out entirely (v1 only) | The Kaggle set has no participant IDs |
| Pipeline | Image -> model -> letter | Added MediaPipe hand detection and square crop, hold-to-commit stabilizer, phone fine-tuning | A cropped hand improves accuracy, the stabilizer stops flicker, and fine-tuning closed part of the gap on new users |
| App features | Live capture, prediction + confidence, word builder | Plus space/delete/clear/copy, settings sheet, permission and error states, haptics, debug readout | Usability and validation |
| On-screen note | Automated-estimate note on the main screen | Moved to the About text in the settings sheet | Keeps the main screen clean. Text: "KamAI gives an automated estimate and may be less accurate in poor lighting or cluttered backgrounds." |

## Unchanged

- Baseline CNN vs MobileNetV2 comparison (ImageNet weights, two-phase fine-tuning)
- Same metrics (accuracy, macro-F1, per-letter reports, confusion matrices)
