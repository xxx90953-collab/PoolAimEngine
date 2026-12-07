# PoolAimEngine vision and trajectory research

Updated: 2026-12-07

## Goal

Build an on-device assistant for the visual 8 Ball Pool game. The app must infer the table, pockets, cue ball and object balls from MediaProjection frames, maintain a stable table state, and draw a predicted cue-ball and object-ball route. It must not invent ball numbers from color.

## Research reviewed

### 1. pix2pockets (DTU, 2025)

Paper: https://arxiv.org/abs/2504.12045
Code: https://github.com/viktorseba/pix2pockets

The paper separates perception from shot planning:
1. Detect balls and table reference dots.
2. Fit table-side lines robustly with RANSAC.
3. Estimate a homography from the image to a normalized top-down table.
4. Map ball centers into that table coordinate system.
5. Evaluate candidate actions in a physics environment.

Reported results: AP50 91.2% for object detection and mean ball-location error 0.4 cm on its own real-table dataset. The paper also reports that several standard RL agents failed on full-table states; a simpler baseline performed better. Therefore, importing an RL policy blindly is not justified.

Important domain limitation: its 195 annotated images are real billiards footage from different camera angles, not screenshots of Miniclip's mobile UI. Its 14 MB PyTorch detection checkpoint is not an Android-ready TFLite model. Its results must not be represented as expected performance on game screenshots.

### 2. 8_BallPool_ComputerVision

Code/data: https://github.com/sarataboas/8_BallPool_ComputerVision

Its README identifies a Roboflow 8-ball dataset (247 images) with YOLO labels:
- Black
- Cue
- Dot (rail marker)
- Solid
- Striped

The repository's 44.8 MB `models/best.pth` is a ResNet18 ball-count regression model (validation MAE 0.583), not a per-ball object detector. Its object-detection work is a separate YOLO/DETR task/notebook. It must not be wired into the app as if it returns ball coordinates.

The source pipeline explores table-region extraction, cloth-adaptive segmentation, watershed splitting for touching blobs, and top-view warping. These are useful algorithmic references, but color-only table segmentation is not a safe universal method when table themes vary.

### 3. 8-Ball-Pool-Analysis

Code: https://github.com/brandonabela/8-Ball-Pool-Analysis

This project explicitly analyzes Miniclip 8 Ball Pool footage with OpenCV, vector geometry and graph logic. It exposes ball radius, pocket radius and border distance as resolution-dependent parameters. This confirms that scale and game-frame calibration are essential; defaults tuned to one 1080p video cannot be assumed correct for every device.

### 4. Billiards Sports Analytics (ACM, 2024)

Paper: https://doi.org/10.1145/3686804

The dataset includes break layouts and observed ball trajectories, supporting a future calibration/validation strategy based on measured trajectories rather than arbitrary friction constants.

## Findings in the current Kotlin implementation

1. `AutomaticShotInputFactory` currently constructs table bounds from fixed fractions of the entire screenshot. That is not a detected table boundary and includes UI regions on many layouts. Pocket centers derived from this rectangle can therefore be wrong.
2. `BallImageDetector` uses generic circular/color tests. It has no learned semantic class for balls, rail diamonds, pockets, or HUD controls. Circular UI elements can become false candidates.
3. `PoolBallVisualRecognizer` uses OCR for numbers. Color can identify a color family, but cannot distinguish a solid from its stripe pair or determine the exact number.
4. `PoolGameStateTracker` keeps anonymous tracks but the shot planner only receives identified detections. This is conservative and should remain so; unknown balls still need to act as physical obstacles even before their numbers are read.
5. `PoolShotPlanner` already uses ghost-ball geometry and line-segment obstruction checks and generates direct and one-cushion target routes. It is a useful baseline, not a calibrated game-physics solver.
6. `PoolPhysicsSimulator` uses approximate friction, restitution and spin. These values are not measured for the mobile game and must be calibrated from observed shot sequences before predicted stopping positions are trusted.

## Required architecture

### A. Table and coordinate calibration
- Detect the actual playable rectangle/rail boundary and six pocket centers in each stable frame.
- Use robust line fitting and a homography/affine mapping to a fixed normalized table coordinate system.
- Keep screenshot pixels, normalized table coordinates, and overlay view coordinates as separate types/transformations.
- Reject a frame if the table fit is geometrically implausible; do not fall back silently to full-screen bounds.

### B. Ball perception
- Train/fine-tune a detector on screenshots from the exact mobile game, with classes cue, black 8, solid, stripe, and optionally rail marker/pocket.
- Apply class-agnostic NMS, confidence filtering, physically plausible radius limits, and a maximum of 16 balls.
- Split touching balls using the learned boxes/masks or watershed only as a secondary refinement.
- Read numbers as optional evidence. Do not infer exact numbers from hue.
- Keep unknown balls in collision geometry even when their identity is unresolved.

### C. Temporal state
- Associate detections frame-to-frame using position, radius, appearance embedding/class confidence and motion prediction.
- Preserve identity through brief occlusion.
- Do not calculate a final shot while balls are moving or table calibration is unstable.

### D. Shot planning and visualization
- Generate legal target-to-pocket routes.
- Compute the ghost-ball contact center from the target-to-pocket direction.
- Reject cue-to-ghost and target-to-pocket segments blocked by any other ball.
- Simulate candidate shots and rank by legality, pot probability, cue-ball scratch risk, cue-ball leave and route length.
- Draw separate cue-ball and target-ball predicted paths, with cushion bounce points; draw nothing when state confidence is insufficient.

## Acceptance tests before APK release

1. On a labelled screenshot, ball-center error is measured in ball radii; no UI controls may be accepted as balls.
2. All detected centers must lie inside the calibrated playable region.
3. The cue ball must be unique or the frame is rejected.
4. The number of object balls must not exceed 15 in 8-ball mode.
5. A ball without a reliable number remains an obstacle but is not assigned an invented identity.
6. Every suggested route must pass collision checks and terminate at the selected pocket in simulation.
7. Overlay and captured-frame coordinate transforms must round-trip within a small pixel tolerance.
8. Compare predicted paths against recorded game shots and report angular/path error before claiming accuracy.

## Implementation decision

Do not add the pix2pockets `.pt` checkpoint directly to Android: it is PyTorch, trained on a different visual domain, and has not been exported or validated on this game's screenshots. The game-specific Roboflow labels are the better starting point for detector training, but a deployable detector artifact and licensing/export checks are still required. The immediate engineering priority is replacing the guessed full-screen table geometry and generic circle-only perception with a calibrated table model and a game-specific detector.

## Follow-up integration (2026-12-07)

### Algorithms integrated into the Android app

- AimDirectionStabilizer uses circular-angle interpolation, confidence weighting, and rejects abrupt low-confidence flips. FloatingOverlayService now applies it to the visual cue-line estimate. This reduces frame-to-frame jitter; it does not prove the visual line detector has found the actual in-game guide.
- ShotQualityEvaluator ranks simulated candidates using target pocket capture, cue-ball scratch/near-pocket risk, cut-angle difficulty, and a bank-shot complexity penalty. AutomaticShotEngine uses this evaluator while retaining the existing automatic route enumeration.
- AimDirectionStabilizerTest covers initial acceptance, low-confidence direction flips, and reset.

### Important unresolved limitations

- The current aim-line detector remains a contrast-based heuristic and can mistake cue-stick graphics, table markings, or UI art for the aim guide. A game screenshot test set is required before trusting it.
- The Android service still performs ball detection/OCR on its existing throttled frame cadence; the live aim display is not yet a high-frame-rate tracker.
- The physics scoring uses approximate, uncalibrated game parameters. A simulated pocket event is not a measured in-game pot probability.
- The public datasets/repositories reviewed above are research starting points only. No compatible, licensed, trained 8 Ball Pool screenshot detector has been added. Do not describe the app as having a trained AI model.

### References used

- pix2pockets (DTU research): https://arxiv.org/abs/2504.12045 and https://github.com/viktorseba/pix2pockets
- Miniclip 8 Ball Pool CV analysis: https://github.com/brandonabela/8-Ball-Pool-Analysis
- 8-ball dataset and CV experiments: https://github.com/sarataboas/8_BallPool_ComputerVision
- Google ML Kit custom object detection: https://developers.google.com/ml-kit/vision/object-detection/custom-models/android
- Google LiteRT Android runtime: https://developers.google.com/edge/litert/android
