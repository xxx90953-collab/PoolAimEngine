# Google Android Vision implementation guide for PoolAimEngine

Research date: 2026-12-07

## Official Google guidance reviewed

1. ML Kit custom object detection on Android:
   https://developers.google.com/ml-kit/vision/object-detection/custom-models/android
   - A bundled custom model is loaded from app/src/main/assets using LocalModel.
   - Custom detector uses STREAM_MODE for low-latency tracking, but early frames can have incomplete boxes/labels.
   - ML Kit's documented multi-object mode detects/tracks up to five objects. This is not sufficient as the only detector for a 16-ball pool table.
   - ML Kit custom object detector combines its object detector with a custom image classifier; verify the model type and compatibility before integration.

2. Google LiteRT Model Maker object detection:
   https://developers.google.com/edge/litert/libraries/modify/object_detection
   - Train with labelled bounding boxes and distinct train/validation/test splits.
   - EfficientDet-Lite models are mobile-oriented.
   - The tutorial reports Lite0 quantized size 4.4 MB and 37 ms on Pixel 4 CPU; these numbers are not a performance promise for other phones.
   - Export a .tflite model and evaluate the exported model separately.
   - Quantization can reduce model size substantially but may reduce accuracy.
   - The tutorial notes TFLite global NMS differs from Keras per-class NMS and can reduce accuracy; inspect dense/overlapping ball layouts carefully.
   - The example model output is capped at 25 detections, enough in principle for a table with up to 16 balls plus false positives, but this must be verified for the selected architecture/export.

3. Google LiteRT Android:
   https://developers.google.com/edge/litert/android
   - LiteRT supports Android inference; choose the runtime API based on model compatibility and device acceleration support.

4. OpenCV Hough circle tutorial:
   https://docs.opencv.org/4.x/d4/d70/tutorial_hough_circle.html
   - Hough circles are a geometric candidate generator based on edges/gradients, not semantic recognition. It must not be the sole ball classifier because UI circles and pockets can also look circular.

## Implementation decisions for this project

- Do NOT use the standard ML Kit object detector as the only 16-ball detector: its documented multi-object API limit is five objects.
- Do NOT use generic ML Kit categories to identify pool-ball numbers.
- Use a custom object-detection model trained on screenshots from the exact mobile game, with classes at minimum: cue_ball, eight_ball, solid_ball, striped_ball. Optionally add pocket and rail/table landmarks as separate classes if the dataset supports them.
- Exact ball number must be a second-stage per-ball classifier/OCR and must remain unknown when confidence is insufficient. Never infer number from hue alone.
- Keep every plausible unknown ball as a collision obstacle; only confidently identified/legal balls can be selected as shot targets.
- Calibrate table bounds and pocket centers from image features/landmarks, then transform all centers to normalized table coordinates before physics.
- Apply confidence filtering, radius/shape plausibility, non-maximum suppression, and temporal association. Evaluate false positives in HUD areas and missed balls in clustered racks.
- Run the trained/exported model on a labelled test set of game screenshots before adding it to the APK. Report precision, recall, mAP/center error, and per-frame latency.
- Validate the .tflite model on the target TECNO Android device; Pixel benchmark figures in Google's tutorial are not transferable.

## Required dataset protocol

Create labelled screenshots from the actual game across:
- different table themes and cloth colors;
- full rack, scattered balls, overlapping/touching balls;
- cue ball near rails and pockets;
- HUD elements, buttons, power meter and chat/emoji controls;
- different screen resolutions and aspect ratios.

Split by game session/screenshot sequence, not random adjacent frames, to avoid leakage. Keep a held-out test set never used during training or threshold tuning.

## Acceptance gates before integration

1. The detector returns all visible balls in representative full-table screenshots; no five-object API cap.
2. False-positive detections in HUD/outside-table areas are measured and kept low.
3. Unknown-number balls remain obstacles but are never assigned invented numbers.
4. Table/pocket calibration passes geometric sanity checks; reject a frame rather than silently using guessed full-screen bounds.
5. Exported TFLite output and NMS are tested on dense racks.
6. Overlay coordinate mapping is verified against the original captured frame.
7. Shot paths are drawn only when ball and table state confidence pass thresholds.
