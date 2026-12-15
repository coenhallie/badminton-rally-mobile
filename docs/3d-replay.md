# 3D replay in match analysis

## What the coach sees

Open **Analysis → Replay → 3D court**. The first fitted flight is cued when available. Drag the court to rotate it, or choose Orbit, End, Side or Top. Previous and Next move between accepted flights. With the original recording and stored poses, Skeleton and Both share the video player's clock. An analysis with positions alone can play on a device without the recording. Missing joints are omitted. A dot marks the player's estimated foot position.

A new on-device analysis preselects movement and skeleton playback when the pose model is present. Coaches can turn those off to save compute and storage. A clips-only run cannot generate new player tracks. An older track can still show player movement, with nominal frame timing when no presentation timestamps were saved. Analysis falls back to the existing panels when no usable track exists.

## Measurement and uncertainty

- The shared Kotlin implementation lives in `analysis/.../replay`. It uses both court-side selections from the pose tracker. The display measures player positions on the court from the ankle midpoint. It draws joints on the estimated player depth plane. It cannot recover the depth of each limb or an unseen racket.
- The flight fit uses raw TrackNet observations above and inside the court. A class 2 YOLO centre with confidence at least 0.65 can fill a missing observation at reduced weight. TrackNet and YOLO use the same source image, so agreement receives no extra weight. InpaintNet output is excluded from replay. The existing rally segmentation path stays independent.
- Court marks constrain a pinhole camera with square pixels and a centred principal point. Available camera motion transforms measurements back to the marking frame. The fit tries both flight directions, applies gravity and quadratic drag, uses player and wrist proximity as soft constraints, and refines compatible neighbouring flights at a shared contact.
- The solver rejects invalid calibration, ambiguous direction, poor image fit and paths without a plausible crossing above the net. It splits on missing camera tracking or observation gaps longer than 120 ms. This intentionally omits some real shots, including net faults. The count refers to **accepted flights**. Height and clearance are estimates. Do not use this for line calls.
- The current identity model follows one player per side. Validate four-player tracking separately before using this for doubles.

## Data and rollout

The companion worker in `badminton-tracker/backend` carries direct, zero-based TrackNet measurements from phase 1 into phase 2. It joins them to one-based pose records and adds pre-filter YOLO candidates in the existing optional RAWI fields. Presentation timestamps are sampled after decoding each image. The cloud's rally clip boundaries and annotation times stay authoritative.

Both mobile clients reconstruct from RAWI during analysis or import. A counted v3 player track can end with one optional `replay1` JSON record holding source timestamps and fitted flights. The track and extension are replaced in the same atomic write within the existing account and source directories. A missing or unreadable extension falls back to player positions.

The worker changes require deployment for new uploads. Older cloud analyses that lack shuttle observations require a new analysis of the source recording for full flight replay. The mobile clients can also compute new analyses locally with the bundled models.

## Validation

The local 1920 × 1080 club singles excerpt covered source frames 287–440 inclusive. The shared solver accepted five flights. Direct image reprojection against TrackNet had a median error of 2.32 pixels across 154 frames. A five-fold check withheld every fifth frame's shuttle detections, rotating the offset. The model returned estimates for 153 of 154 withheld positions, with a median error of 2.54 pixels and a 90th percentile of 6.56 pixels. These compare to detector positions in the same recording. They do not establish real-world height or distance accuracy.

For physical validation, compare against independently calibrated, synchronized multi-camera footage and report height, depth, net clearance and contact timing errors alongside the fraction of flights retained. Include handheld clips, fast drives, short net shots, occlusions and cuts.
