# DATASET.md

## Sources

| Source | What | Link / license |
|---|---|---|
| Kaggle FSL fingerspelling set (Porton) | Public FSL letter images | https://www.kaggle.com/datasets/japorton/fsl-dataset, license CC0 1.0 (https://creativecommons.org/publicdomain/zero/1.0/). |
| Team phone data | Hand crops recorded by the two team members with a phone | sample in data/phone_data_sample/ (10 frames per letter per person), full set: https://drive.google.com/drive/folders/1scLDdHBtmFaxoQLCF2LXbj5fsK2JhU1M?usp=sharing |

An ASL set (Mendeley Data, https://data.mendeley.com/datasets/jdyksv2jhh/1, license CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/)) was tested in a pooled experiment. It did not help and is not in the final model.

## Classes

24 static letters: A to Y without J and Z. J and Z need motion. Ñ is not covered.

## Counts

### Kaggle set after cleaning (`fsl_split3`)

| Split | Images |
|---|---|
| Train | 3,658 |
| Val | 541 |
| Test | 493 |
| **Total** | **4,692** |

Raw count before duplicate removal: [RAW KAGGLE COUNT]. Exact and near-duplicate files were removed with `ml/scripts/dedupe_and_split.py`.

### Team phone crops (`phone_data`)

| Folder | Crops | Person |
|---|---|---|
| `train` | 3,918 | Dave Marcson S. Alarin |
| `heldout` | 1,795 | Razel Sweet G. Gallardo |
| **Total** | **5,713** | |

### Total

4,692 + 5,713 = **10,405** images.

## How the phone crops were made

- Video was recorded of each person signing each letter.
- One frame was saved every 200 ms.
- MediaPipe Hand Landmarker found the hand and a square hand-only crop was saved. No faces are stored.

Because frames come from video bursts, many crops are near-duplicates of each other. For this reason training used at most 150 crops per letter per folder (`PHONE_CAP`). All crops are original captures. None are synthetic, augmented copies or duplicated files.

**On the "5,000 original records" requirement:** the cleaned Kaggle set has 4,692 unique images and the phone data adds 5,713 original crops, for 10,405 in total. We are upfront that the phone crops are correlated within each person, so the number of truly independent samples is lower than the raw count.

## Splitting

- Kaggle set: **group-based split**. The Kaggle set has no participant IDs, so near-duplicate frames and files from the same source are kept in the same split to avoid leakage.
- Phone data: for v1, person 2 was held out entirely as a person-level test. For v2, person 2 was added to training, so v2 has no held-out person.

## Preprocessing

- Hand crop: square box around the detected hand, resized to 160x160
- Input to the model: float32, raw 0-255 RGB (scaling is inside the model)
- Augmentation is used during training only and is never counted as records

## Consent and privacy

- The phone data is hand images of the two team members, collected by the people themselves. Both agreed to its use and sharing.
- Crops are hand-only, with no faces.
- The Kaggle set is public and used under its license.

## Known limitations

- Few participants, so new people generalize poorly (see `MODEL.md`).
- Phone crops are near-duplicate heavy.
- Dataset is static letters only.

