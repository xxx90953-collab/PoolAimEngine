# Google Android Vision Guide — PoolAimEngine

Research verified against official Google documentation on 2026-12-07.

## Decision

Use a custom object-detection model executed with LiteRT on Android. Do not use the standard ML Kit object detector as the primary 8-ball detector.

## Official Google documentation

- ML Kit custom object detection: https://developers.google.com/ml-kit/vision/object-detection/custom-models/android
- ML Kit object detection: https://developers.google.com/ml-kit/vision/object-detection/android
- LiteRT object detection Model Maker: https://developers.google.com/edge/litert/libraries/modify/object_detection
- LiteRT Android runtime: https://developers.google.com/edge/litert/android
- Google Android object detection codelab: https://developers.google.com/codelabs/tflite-object-detection-android

## Important limits verified from Google

1. ML Kit object detection returns at most five objects per image, including when multiple-object detection is enabled. This is not enough for a 16-ball pool table.
2. ML Kit STREAM_MODE can return incomplete boxes/labels on early frames and may need many frames before initial detections stabilize. This explains why a stream detector must not erase its state after one incomplete frame, but does not solve the five-object limit.
3. Google documents LiteRT as an Android runtime for custom models. Model Maker demonstrates transfer learning with labelled bounding boxes and export to a mobile model.
4. Google sample latency/model-size measurements are tied to their sample model and test hardware; they are not performance guarantees for this project's TECNO device.

## Proposed detector

Train a game-specific detector with at least these classes:
- cue_ball
- eight_ball
- solid_ball
- striped_ball

Optional landmarks:
- pocket
- rail/table corner or rail marker

Do not train exact numbers as the main detector classes unless the dataset contains enough clear examples of every number. Read ball numbers in a separate crop classifier/OCR stage. If the number is unclear, keep it unknown. Never infer a number from color.

## Runtime pipeline

1. Capture one latest MediaProjection frame; do not queue stale frames.
2. Crop/rectify the actual game table only after a reliable table-region estimate.
3. Resize and normalize exactly as required by the trained model.
4. Run LiteRT inference.
5. Decode the model's actual output tensors; apply class-aware or class-agnostic NMS according to the exported model's training/export configuration.
6. Filter impossible boxes by radius, aspect ratio, table region and confidence.
7. Associate detections across frames using predicted position, radius and appearance; preserve tracks through short occlusions.
8. Keep unknown balls as collision obstacles. Only identified, legal balls can be shot targets.
9. Run shot planning only when table geometry and ball state pass confidence/stability gates.
10. Transform normalized table coordinates back into captured-frame pixels and then into overlay coordinates.

## Dataset requirements

A model checkpoint must not be integrated until there is a labelled dataset from the actual mobile game. Include:
- full racks and touching/overlapping balls;
- scattered table states;
- cue ball near cushions and pockets;
- different table themes/cloth colors;
- different resolutions and aspect ratios;
- HUD, buttons, power meter and decorative circles as hard negatives.

Split train/validation/test by separate game sessions, not neighboring frames from the same recording. Keep the test split untouched until final evaluation.

## Current repository status

- The app currently has ML Kit Text Recognition, not a trained ball detector.
- The current `BallImageDetector` is a generic geometric candidate detector and is not a semantic game-ball model.
- There is no verified game-specific `.tflite` detector artifact in the app assets yet.
- Therefore no LiteRT inference dependency should be presented as a completed detector until the model artifact, input/output tensor contract, postprocessing and tests are available.

## Acceptance criteria before shipping

- Detect all visible balls in held-out game screenshots, including dense racks.
- Measure precision, recall and center error in units of ball radii.
- Report false positives in HUD and outside-table areas.
- Confirm that a frame with ambiguous cue-ball identity is rejected rather than guessed.
- Confirm all unknown balls remain collision obstacles without fabricated numbers.
- Validate exported model outputs and NMS on real game screenshots.
- Measure latency and memory on the target TECNO Android device.
- Validate the capture-to-overlay coordinate transform with known test points.
- Do not draw a recommended path when the perception state is uncertain.

## Why no model was added in this commit

A model architecture or runtime dependency without game-specific weights cannot detect this game's balls. The next blocking input is a labelled set of actual game screenshots (or permission to use an existing dataset with a verified license and compatible labels), followed by training/export and device validation.
