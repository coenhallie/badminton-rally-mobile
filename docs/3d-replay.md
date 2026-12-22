# 3D replay in match analysis

[Open the offline replay](../output/Volleya-3D-Replay.html) · [See the flight measurements](../output/Volleya-Flight-Continuity-Check.csv) · [Earlier mobile comparison](../output/Volleya-Mobile-Comparison.json)

Open **Club rally → Android**, select **shot 2**, then switch to iOS or Desktop. The video stays at the same moment. The three views use the same recording and court marks, each with its own saved detections and poses. A hollow legend dot and “est.” indicate a brief hold or an interpolated position. “Lost” means the app has no usable position. A camera tracking break clears the marker.

The six numbered stops cover the flights seen across the three runs. A yellow dot marks a recovered path. Android recovers shots 1 and 2. iOS recovers shot 2. The desktop run misses shot 1, so that button is dashed and opens the video without a shuttle path. All flights are estimates from one camera. The offline page includes silent footage, five camera views and heatmaps computed from observed positions within the excerpt. The original analysis used local detection models. Playback needs no model calls or server.

### Slow motion

Try **Club rally → Desktop** at **0.25×**. The video, yellow detection ring and frame counter advance one recorded frame at a time. The 3D view follows the playhead between those frames. Each camera includes eight or ten drawings per video interval from the shared Kotlin renderer, enough for about 60 updates per second at quarter speed on a 60 Hz display. Frame stepping and shot jumps still land on source timestamps.

Android and iOS sample the same renderer at display time. A centred filter reduces ankle jitter and keeps wrist movements sharper than torso movements. The renderer interpolates between the same filtered poses used for frame stepping. A change of direction flattens the curve at the turn so it cannot overshoot. Short gaps use the existing evidence limits. Camera loss still hides the player.

The extra drawings are display estimates. They add no detections, contacts or time to the heatmaps. To check playback, pause at a shot, step one frame in each direction and switch cameras. The player should return to the same pose at the same time. In a tracking gap, expect a ring or a missing player.

[Watch the silent calibration comparison](../output/Volleya-Far-Calibration.mp4) · [Read the calibration results](#court-marks-and-persistent-far-player-offsets)

## What the coach sees

For a fresh replay, mark the court in the original recording and run on-device analysis with **Player movement and heatmap** and **Skeleton playback** enabled. Open **Analysis → Replay → 3D court**. The first fitted flight is cued when available. Drag the court to rotate it, or choose Orbit, End, Side or Top. Previous and Next move between accepted flights. With the original recording and stored poses, Skeleton and Both share the video player's clock. Positions alone can play without the recording. Reanalyse older footage to run the new far-player pass.

The rally arrows move between estimated exchanges. **Review** opens up to 1.75 seconds before the last supported action. When a 3D flight is available, the app looks first for shuttle movement that overlaps the fitted section. It can follow a return beyond the fit. When evidence is sparse, Review falls back to the fitted flight, player motion or the closing seconds. The actual point may end later.

The origin label estimates where a flight began, using the hitter's perspective when facing the net. An uncertain boundary can suppress part or all of the label. A left-side contact alone cannot tell us whether the player hit a backhand.

A new on-device analysis preselects movement and skeleton playback when the pose model is present. Coaches can turn those off to save compute and storage. A clips-only run cannot generate new player tracks. An older track can still show player movement, with nominal frame timing when no presentation timestamps were saved. Analysis falls back to the existing panels when no usable track exists.

In **Analysis → Replay → Court + video**, scrub through a rally to see the yellow ring. **Review** still seeks to the closing moments. The ring can now appear throughout the exchange, including when the 3D court has no reliable flight. It uses original video pixels and needs three consecutive moving observations. A missing measurement or lost camera transform breaks the run.

One clip can include more play than the fitted replay covers. Elsewhere in that clip the ring needs at least 180 ms of motion, 60 pixels of displacement at 1920 pixels wide and three frames where a YOLO shuttle box agrees with TrackNet. The ring extends at most 120 ms before the first agreement or beyond the last. These extra observations affect video playback only.

### Recovered flights in Review

**Recovered flight · Estimated from video** appears on Android and iOS when the shared solver restores a missing path during review. Run a fresh on-device analysis to generate these paths. The app includes them in shot navigation and 3D playback. It hides the origin and clearance labels for these shots and excludes them from pressure, stroke, boundary and scoring decisions. Previously saved review keys and calls remain valid if the underlying analysis and timing are unchanged.

The recovery pass runs after the app has estimated contacts and endings. It uses the existing camera, player tracks and direct shuttle detections.

- **Between contacts.** Two consecutive fitted paths end and begin at supported contacts on opposite sides. If no other swing window intervenes, the app retries the observations between them using both contacts as constraints. The fit must agree with each contact within 20 cm. It keeps the existing 3D coordinates at both ends.
- **After a video contact window.** When an exchange has no fitted path, the app starts at the first reacquired shuttle position. It checks for a clear rise and fall, a net crossing in the expected direction and a plausible wrist and foot position on each side. Two consecutive missing detections stop the search. The original possible contact stays a video window.

Those two cases require at least 12 observations, at least 75% of the source frames and no interval over 120 ms between retained observations. A missing camera transform in a moving-camera track disqualifies the candidate. Implausible jumps can be discarded only if enough observations remain. Every fitted point must project within 15 pixels of its observation at 1080p, and the shared contact coordinates retained from the original fits must be within 18 pixels. Short intervals inside an accepted path can contain interpolated positions. The fit never creates a yellow video marker.

Two additional checks cover the start of a rally. Each requires a separate shuttle detection inside the interruption. The solver assigns that detection zero weight, then checks the projected path against it within 15 pixels at 1920 pixels wide. Both mobile engines store the centre in both corners of the detection box.

- **Opening lift.** The solver looks for a visible turn, a steep ascent with a short gap, then a measured rise and fall across the net. It checks the launch against the player's foot and wrist and stops before the next shot. The arc supplies no receiver contact.
- **Neighbouring court.** Before the first supported contact, the tracker can briefly follow a different shuttle. The solver checks for a sustained sideways switch at least 400 pixels beyond both endpoints at 1920 pixels wide. The interruption can span at most 210 ms, with the separate detection no more than 140 ms from either side. At least 16 direct observations and 70% of the frames must remain. Both players must be in reach, and the fitted endpoint must agree with the existing hit within 20 cm. A conflicting swing window, missing camera or ambiguous detection prevents recovery.

### Fast returns behind a player

When a lift ends near an elevated wrist, the app can check for a fast shot along the camera's line of sight and a return from the opposite side. It uses the original observations and the tracked feet. The display path of the lift supplies no contact coordinates.

The check requires a short interruption at the overhead swing and a clear sideways turn. It uses the source timestamps and scales all pixel distances to a 1920-pixel-wide image.

- **Reacquisition.** Above 450 px/s across the gap, the next three source intervals must keep moving forward within 30 degrees of the initial direction. They must span 45–130 ms and average between one quarter and 1.25 times the initial speed. The 3,000 px/s limit still applies.
- **One false detection.** Two uninterrupted measurements on each side must follow a common line in the stabilized image. Both inner neighbours must be within 6 px of that line. The candidate must miss the line by more than 30 px and miss the preceding trend by more than 15 px. The solver can omit one such point per exchange. Ordinary short-gap interpolation can display an estimate there. The raw detections stay intact.
- **Turn.** Require the measured turn and at least two consecutive source detections spanning at least 45 ms on each side. At 60 fps this requires three on each side. When two outgoing intervals fit within 42 ms, the solver checks for a local vertical turning point and can use their joint sideways speed. An omitted detection cannot count towards this evidence.

The solver fits three launch times from the final visible observation through the last missing frame. Each hidden launch must stay within 20 cm of the launch anchor and within the hitter's reach. The solver excludes those hypothetical launch points from pixel error statistics. All actual measurements still have the 15 px limit. Only the continuous section leading into the turn where all three estimates agree on the side and fall within 45 cm of each other appears in 3D. The missing launch stays hidden. The reply must cross the net, start near the end of each incoming fit and finish within reach of the other player.

At 24 fps, two missed frames put the next detection 125 ms after the launch. The usual 120 ms gap limit would exclude every such return. For this initial gap only, the solver allows up to 126 ms if all three source intervals last 39–43 ms. Camera interruptions still disqualify the shot. Playback never draws across this gap.

The observed contact still supplies the time, pixel and reach check. To keep one noisy pixel from dominating both flights, the solver can estimate a second contact constraint from four to eight consecutive detections immediately before the turn. It fits a line in source time and checks that the approach is continuous, the residuals are small and the estimate is close to the observed pixel and within reach. Otherwise it keeps the measured contact. When the receiver is hidden, a supported contact depth can also initialise the fit for that side of the court.

Both Android and iOS call the same Kotlin reconstruction through `LocalAnalysisCoordinator`. This step uses the existing local detections. It adds no model, cloud request or extra flight fit per candidate. Reanalyse a recording to refresh its saved replay.

If the receiver disappears behind the opponent, a floor ring can show the estimated position through the shared turn. The bounding positions must be on the correct side, within one metre of each other, no more than 450 ms apart and each within 300 ms of the turn. The app draws no skeleton or racket for the ring. It leaves the recorded player track, heatmap, contact list and error estimates unchanged.

### How hits and flights are found

`FlightChain.kt` solves the hits and the flights of one stretch of play together. A turn in the picture only proposes a hit. So do the edges of a gap and a shuttle falling within a player's reach, because a smash straight at the camera hardly turns at all. Every span between two proposals is tried as one flight from each side of the net. The sequence that explains the most detections with the fewest hits wins.

- **Missing far player.** Only the player on the hitting side constrains a contact. If that player was not tracked, the fit relies on the shuttle and the net alone. It no longer turns the flight around to reach the opponent.
- **Hidden stretches.** A flight continues above the picture for up to 2.4 s and through other gaps for up to 360 ms. The path is drawn there as an estimate. The yellow video marker still needs a real detection.
- **Contact.** The two flights around a hit settle its frame. A contact above 3.1 m counts against them. Consecutive flights must meet on the same side of the net, within 2.2 m.
- **Doubtful direction.** A few frames in mid-air can fit both ways round. Such a flight is shown only when a clear neighbour settles who hit it. Otherwise it is left out.
- **Serve.** A server letting go of the shuttle is recognised as free fall and is not shown as a flight.

### The last shot of a rally

The chain above only finds shots that cross the net to the other player. The shot that ends a rally usually does not. `LastShot.kt` looks for it where no flight follows within 3.1 s of a settled one, so it cannot take the place of a return the chain found. The player the shuttle came to is the one who hits it.

The shot can end in two ways. It comes down on the floor on either side of the net, or the net stops it and it falls from there. The stop has to be at least 15 cm below the tape. Closer to the tape a stopped shuttle and one that tumbled over look the same. The app draws a net shot and its fall as one shot. `Flight.end` stores which of the two it was.

A shot is only shown when all of this holds:

- The shuttle turns within 300 ms of arriving. Over the next 100 ms its velocity across the view differs by at least 1.5 m/s from that of a shuttle nobody touches. Such a shuttle flies on, or lies where its path meets the floor. The smaller difference counts. If it is less, the settled flight was cut short and the shuttle only fell on. A shot straight at or away from the camera hardly turns in the picture or even seems to lie still, so it can be missed.
- It is hit in the air: above 25 cm, and not where the shuttle has come to a stop. The settled flight itself has to end above 25 cm as well.
- The shot starts within 2.2 m of where that flight ended. When the player's wrist is in view, it also starts within a racket's reach of it. Without a wrist only the turn says that somebody hit it.
- It lands no later than the shuttle is seen to lie. A shuttle that has not moved in the picture for 100 ms counts as down. In the air it would have moved on, except along the camera's line of sight: there it can seem to lie still.
- After it lands it stays below half a metre and slides less than three metres. It comes no closer than 30 cm to any wrist, because then somebody caught it or picked it up.
- The path explains more of what was seen than a flight that reaches the other player above 25 cm, and more than a fall from the net without a hit. When the shuttle was seen for less than 100 ms after it landed, it has to be clearly more than the flight, because the shot may have been returned. That flight then counts at any height. A return that was lost on its way ends where it was last seen, and that can be low.

The 1.5 m/s comes from the reference clips. There, 440 of 451 returns read more. We also cut 15 different landings short, 274 cuts in all. While the shuttle was in the air those read at most 1.2 m/s. Where it comes down, a hop or a slide can read up to 3.3 m/s, so there the rules for the landing have to tell.

A last shot counts in the shot list. The rally runs until it is down, and the next flight starts a new one. Nobody received it, so it gives no racket contact, receiver, shot type or ending check. The net clearance is only shown for a shot that passed over the net.

Review timing keeps its own rules. An exit and reappearance in the top 2% of the image can extend the review window across a gap of up to 180 ms if the vertical turn, horizontal movement and available camera tracking support it. Review can also follow a rising or falling shuttle through a gap of up to 180 ms. Three observations on each side must agree with the direction and speed across the gap after camera compensation.

### Recordings with repeated pictures

A 25 fps recording saved at 30 fps shows every fifth picture twice. The shuttle then seems to stop and jump, which looks like a hit. The cloud worker finds these repeats, runs TrackNet on distinct pictures only, and stores when each picture was really taken as `contentTimes` in RAWI version 3. The solver works on that clock and `RepeatedFrames.kt` puts the result back on the video's own frames. The on-device pass does not look for repeats yet.

### Keeping an exchange together

When several seconds of 3D flight are missing, the app checks for continued play. Both players must be moving on their own sides with usable positions in at least 75% of the frames each. The interval needs sustained shuttle movement, a downward-to-upward turn and valid camera tracking when camera compensation is in use. Joining adjacent reviews also requires the original detector intervals to touch or overlap before clip padding. A stationary player, a camera cut or a prolonged tracking gap can still split an exchange.

## Review a rally ending on the phone

1. In **3D court** or **Both**, tap **Rally ending** to pause at the review cue and open the details. **Jump to ending** closes the sheet and seeks to the estimated finish. When the last 3D flight falls mostly before this window, **Last 3D flight** takes you to the start of that flight in the same exchange.
2. Check the original video. Near and Far refer to the two sides of the camera view. Each player's left and right assume they face the net. The card shows estimated foot positions at the last tracked action. A position can differ from where the player contacted the shuttle or where it landed.
3. When signed in, use **Add your call** to record the outcome. For **Net** or **Out**, identify the player who made the error. Choose **Playable** for an unforced error, **Pressured** for a forced error or **Unclear** to leave pressure undecided. Stroke and possible contributing factor are optional. A missed return alone does not establish pressure.
4. Save, edit or clear the call on the same phone. A call belongs to the account, match, analysis source (device or cloud) and rally start, end and seek times rounded to milliseconds. Calls stay local and leave the score, clips and annotations unchanged.

Reanalyse older recordings to get the revised review windows. If a start, end or seek time changes, saved calls stay associated with the previous times. Open **Analysis → Heatmap → Review play times and calls** to see unmatched calls for this account, recording and analysis source. A viewer sees **Review saved calls**. The queue shows the old interval and nearby unlabelled replay rallies that overlap it or lie within two seconds. Check the replay, choose the intended rally and confirm the move. The old call stays saved if no rally fits. Moving a call cannot overwrite a current call.

Android Compose and iOS SwiftUI use the same Kotlin Multiplatform code. The `:analysis` module supplies timing and court estimates. For a clip with no fitted flight, separating two exchanges requires more than 3.1 seconds between sustained runs. A run can qualify through one second of play with ten moving intervals and a downward-to-upward reversal, or through three consecutive flat passes in alternating directions over at least 700 ms. Each flat pass needs at least four intervals, 160 ms and 110 pixels of lateral travel at a video width of 1,920 pixels. A missing detection interrupts the sequence. Fresh local analyses also look for these flat exchanges outside existing review windows. A single toss or a stationary detection cannot establish a rally this way.

Foot zones require a track sample on the correct side within 85 ms of the last supported action. The app suppresses uncertain depth or lateral labels near boundaries. The `:shared` module uses the coach's answers to classify the error and store the call. No additional model runs for this workflow.

### Check the net or a boundary

On a newly analysed recording, tap **Show ending estimate** in **Rally ending**. Save a call first if you want to judge the point independently. The estimate appears automatically when opening a saved call or when reviewing without a notebook. **Check frame** closes the sheet and seeks to the observed frame. When that frame differs from the tracked finish, **Jump to ending** remains available. Both timestamps use the source clock. Older replays can still show their original possible-wide hint.

- **Check the singles sideline** or **Check the back line** is a neutral prompt. A descending fitted path ending within 12 cm of the floor can trigger a check within 20 cm of a line. The fit must end within 80 ms of the last action and match a measured shuttle pixel. A miss beyond the 20 cm band can suggest **Possibly wide in singles** or **Possibly long**. These are provisional tolerances. The last fitted sample may precede the landing.
- If the fit does not reach the floor, the camera can still show a descending shuttle outside singles at both ends of the court. The final run must contain at least four consecutive detections. A wide suggestion requires more than 16 cm of margin at both baselines with outward movement or sustained descent outside the line. A fast outward trace with a smaller margin can prompt a neutral check. The app never projects an airborne shuttle straight onto the floor to decide a line call.
- **Possible net fault** requires a fitted incoming flight followed by a visible reversal, sideways travel, an abrupt lateral stop at or below tape height and a drop of at least 55 cm in a narrow strip along the projected mesh. This uses camera-stabilized observations on one continuous run. A shuttle in front of or behind the net can look similar. Straight-on net faults, missing detections and events away from the camera's view may go unflagged. The check itself never creates a 3D flight. When the solver finds the last shot going into the net, that shot is drawn but does not count as evidence for this check.
- **Possible unforced error** or **Possible forced error** requires a net or out suggestion and a supported approach by the same player. For a net return this uses the incoming flight before the reversal. For a fitted boundary shot, the incoming end and outgoing start must share a timestamp and agree within 45 cm. A wide trace alone cannot establish the hitter. When the coach saves a Net or Out call with a player and leaves pressure unclear, the receiver card can also suggest a classification for that player. These prompts never set the outcome, player, opportunity, stroke, cause or score.

### Review racket contacts

Open **Rally ending** and expand **Review possible contacts**. Each time jumps to the original video clock. A single time can include an estimated shuttle position at contact. A range marked **Video only** jumps to the most likely frame inside a brief tracking gap. The ending section describes the players' feet. Contact times can precede the last tracked action by several shots. The last candidate is never automatically treated as the final stroke. Old replays without contact metadata still load. Reanalyse locally to compute the new checks.

The two racket hand controls start with the linked player profiles when available. Confirm which player is at each end, especially after a change of ends. Choosing Left, Right or Unsure affects the current rally view only. The controls appear for reaches that could support a forehand or backhand estimate. The app leaves the stroke undecided when the hand is unknown, the wrist labels disagree with that hand, or the pose is ambiguous. The shot list leaves saved calls and profiles alone.

The shared Kotlin analysis tests the endpoints of accepted 3D flights, with a single candidate where incoming and outgoing fits agree. It checks the projected endpoint against a measured shuttle pixel and compares stabilized motion before and after the candidate. A less distinct turn requires two joined flights, a high contact and a raised wrist. Foot position limits reach. A single measured wrist can support timing only with a clear turn and two joined flights. A stroke estimate requires corroborating poses. No animated joints or drawn rackets enter the calculation.

The left or right reach must agree with the shoulder centre, hips, elbow and wrist in the player's frame of reference. A reach to the racket side suggests a forehand. A reach across the body suggests a backhand. For an overhead forehand estimate, the observed wrist must match the supplied hand. The contact frame and at least one adjacent pose must show shoulders facing the expected way, a raised elbow and wrist on the playing side, a lower free hand and the shuttle above the wrist. Actual grip remains unobserved. Ambiguous overheads, crossed wrists and body shots can remain unclassified.

**Video only** requires a missing shuttle or an implausible jump on the stabilized image. The observations bracketing the interruption must be at most 180 ms apart. At least three observations on either side must support two distinct directions that approach the same image location at the same time. Both players need tracked feet. Only one player may be within reach at the candidate frame, with wrist support across poses. The app withholds the window during camera loss, near a measured hit or when a continuous fit extends beyond both sides of the gap. The inferred image position is discarded after the reach check. The window adds no marker, 3D point, zone, stroke, fault or score.

Both mobile screens share the same chronological list and eligibility rules for showing the hand controls. Existing tracking models supply the measurements. Contact review adds no model call or upload.

The contact list can suggest a clear, lift, drop, smash, drive or net shot from the shape of an outgoing flight. A measured launch and an uninterrupted path across the net are required. Most suggestions also require a receiving contact or a descent close to the floor. A fast, steep smash can qualify with a partial path. Flights recovered for display and video-only contact windows cannot supply this evidence. Changing racket hand updates the forehand or backhand estimate independently of flight shape.

### Receiver pressure

Use **Show receiver estimate** in **Rally ending** to inspect the approach to the last fitted incoming flight. To make an independent judgment, save your call before revealing the estimate. Reopen the ending to see both. **See approach** seeks to the last fitted shuttle position. **Jump to ending** goes to the end of the tracked action, which can be later. Neither time confirms racket contact.

The shared Kotlin code uses the existing player track, fitted path and source timestamps, so a stored replay with all three and a supported rally action needs no new inference. Without a linked return, it examines the final flight only and requires the arrival to be within 450 ms of the last action. High or rising endpoints, implausible reach, tracking gaps and large position jumps suppress the estimate. The approach zone is the player's estimated foot position at arrival. Recovery steps can put the player in a different zone by the end of the action.

When the final estimated racket contact coincides with the incoming flight's endpoint, a single observed rise and fall of the outgoing shuttle can link that contact to a later ending. The approach then stays anchored to the return. A later possible hit or a conflicting ending cue prevents that link.

For a supported flight the app normally compares median foot positions near 600 ms, 400 ms and 200 ms before arrival and at arrival. It uses the actual time between these measurements. For flights from 400 ms to under 600 ms, the window starts at launch. These short flights need two measured contacts, uninterrupted observations and at least a metre of movement to suggest pressure. They cannot establish time to prepare. A later possible hit prevents attributing the ending to the earlier receiver. The following provisional rules apply to singles.

- **Possible pressure** requires average movement of at least 2.5 m/s over the full approach and the last 200 ms. The player must close the horizontal gap to the fitted endpoint by at least 1 m/s in the first 200 ms, 2.1 m/s overall and 1.75 m/s in the final interval. A late sprint alone leaves pressure unclear.
- **Time to prepare** requires at least 850 ms of fitted flight, a reachable height of at least 60 cm, horizontal reach within 1.25 m, no measured foot location more than 45 cm from the final median and final movement of at most 1 m/s.
- **Pressure unclear** means the approach could be measured but neither pattern is reliable enough to suggest a label. The absence of a card means the evidence failed the initial checks.

The approach card can flag a late approach, a stretched reach, a low contact, a short flight or continued movement on arrival. These observations are possible contributing factors. Only the coach can confirm a cause. When the receiver matches a measured contact, the card also connects the arrival zone with the available stroke and shot estimates.

**Compare saved calls** reports outcome and pressure agreement separately. The outcome count includes Net, Out, Winner and Missed return, so a Net suggestion on a saved Winner counts as a disagreement. Neutral line checks and missing predictions reduce coverage. Unclear outcomes are excluded. Pressure comparison counts current reviews of Net and Out errors with an explicit player and opportunity. It compares only the same receiver with a definite estimate. A different player, an unclear estimate or missing evidence reduces coverage. The count updates after edits and removals, and excludes calls from old timing keys. The estimate never fills in the coach's answers. Coaches may see the suggestion before saving, so agreement is a local review aid and cannot establish independent accuracy.

## Measurement and uncertainty

- Android and iOS run TrackNetV3, a badminton YOLO detector and optional YOLO26n-pose at 960 pixels locally. Replay requires no Astra call. When court marks and pose are available, `FarCourtRecovery` finds gaps in the initial far-side track. A second decode runs the same pose model only on eligible far-court crops. It checks presentation times and camera motion, maps joints back to source pixels and rejects candidates outside the far-player gates. Shared tracking then selects one path per side.
- Before choosing each path, the tracker looks for a stationary observer more than a metre outside a sideline near the net. It requires repeated observations spanning at least three seconds, counts duplicate timestamps once and leaves brief visits eligible. This also lets recovery request a crop when an observer was the only far-side candidate. A player lingering at the same spot can still be excluded.
- The shared Kotlin implementation in `analysis/.../replay` estimates the player's base from the ankles. An ankle is 9 cm above the sole, so the ray through it reaches the floor behind the shoe: 0.9 m behind at the far baseline and 0.4 m at near mid court for a phone 1.8 m up and 10 m from the net. The base is therefore where the ray passes 9 cm above the court, straight down. `NearPlayerSelector` does this once, with one court fit for ankles, so the heatmap, base position, movement, zones, contacts and replay share it. The Skeleton panel measures stance and distance behind the service line with the same fit. Where the shoes are, not the ankles, decides which side of the net somebody is on. Marks that give no camera leave only the floor projection. For display, `ReplayBody` compensates for camera motion, checks brief knee and ankle label reversals against both adjacent runs, and smooths reliable observations. It estimates depth from camera rays, the court surface and approximate limb lengths. A visible racket is illustrative. The display pose never feeds back into measured tracks or flight fitting.
- A floor marker can bridge plausible positions at most 280 ms apart. Interpolation of a joint requires observations on both sides within roughly three frame intervals, capped at 105 ms. Unsupported joints disappear. A floor marker without a body can therefore be expected during overlap.
- The flight fit uses raw TrackNet observations above and inside the court. A class 2 YOLO centre with confidence at least 0.65 can fill a missing observation at reduced weight. TrackNet and YOLO use the same source image, so agreement receives no extra weight. InpaintNet output is excluded from replay. The existing rally segmentation path stays independent.
- Court marks constrain a pinhole camera with square pixels and a centred principal point. Available camera motion transforms measurements back to the marking frame. The fit tries both flight directions, applies gravity and quadratic drag, uses player and wrist proximity as soft constraints, and refines compatible neighbouring flights at a shared contact.
- The solver rejects invalid calibration, ambiguous direction, poor image fit and paths without a plausible crossing above the net, except for the last shot of a rally. No flight continues through a frame where camera tracking was lost, or through more than 360 ms without an observation. When the shuttle was near the top of the picture before and after, that limit is 2.4 s. This intentionally omits some real shots. The count refers to **accepted flights**. Height and clearance are estimates. Do not use this for line calls.
- The current identity model follows one player per side. Validate four-player tracking separately before using this for doubles.

## Data and rollout

The companion worker in `badminton-tracker/backend` carries direct, zero-based TrackNet measurements from phase 1 into phase 2. It joins them to one-based pose records and adds pre-filter YOLO candidates in the existing optional RAWI fields. Presentation timestamps are sampled after decoding each image. The cloud's rally clip boundaries and annotation times stay authoritative.

Both mobile clients reconstruct from RAWI during analysis or import. A counted v3 player track can end with one optional `replay1` JSON record holding source timestamps, fitted flights and optional rally review cues. Local review uses the unpadded rally windows and flight groups. With only fitted flights available it derives the cues from those flights. This does not recut existing clips or move annotations. The track and extension are replaced in the same atomic write within the existing account and source directories. A missing or unreadable extension falls back to player positions.

RAWI version 3 adds `contentTimes`. Apps built before it reject version 3 files, so ship the app before deploying the worker that writes them. The new app still reads versions 1 and 2. The new worker runs three to four times as many TrackNet passes per video. Saved replays keep their old flights until the recording is analysed again.

The updated worker was deployed on 21 December 2026. At download, both clients fetch the existing clip times for that video and locate the corresponding frames by presentation time. If the lookup fails, player tracks and the unsegmented replay remain available. For an older cached cloud replay, choose **Refresh cloud replay** in **Analysis → Replay** to fetch an updated file. If the server still has only poses, the source recording needs processing again. Refreshing the download does not start another GPU job.

For 3D fitting a YOLO candidate can supply a missing observation. When TrackNet saw the shuttle within 120 ms, the candidate must be reachable from the nearest such point on each available side. This uses camera-stabilized pixels, the existing 3,000 px/s movement limit at 1920 pixels wide, and a 16 px tolerance between detectors. A lower confidence candidate that passes the same confidence floor can still win if the strongest one fails this check.

## Validation

### Joint solver check on 22 December 2026

Five clips of two to three minutes or less: an arena recording, a second clip of it that was not used for tuning, a broadcast match and two phone recordings. The reference positions and hits were marked by AI annotators who did not see the tracker's output. They are not human labels. A position counts when the 3D path, projected into the video, is within 30 pixels of the mark.

"Before" is the solver of 21 December on the deployed worker's shuttle track. "After" adds the joint solver, players who stand under their ankles, the last shot of each rally and the new worker track.

| Clip | 3D positions before | after | Hits before | after | Shots the right way before | after |
|---|---|---|---|---|---|---|
| Arena, used for tuning | 24/85 | 78/85 | 21/60 | 53/60 | 15/50 | 46/50 |
| Arena, not used for tuning | 19/49 | 36/49 | - | - | - | - |
| Broadcast | 27/76 | 70/76 | 47/85 | 82/85 | 29/77 | 72/77 |
| Phone 1 | 0/19 | 16/19 | 0/8 | 7/8 | 0/7 | 7/7 |
| Phone 2 | 12/37 | 25/37 | 8/20 | 14/20 | 4/15 | 13/15 |
| **Total** | **82/266** | **225/266** | **76/173** | **156/173** | **48/149** | **138/149** |

With the far player removed from the same recordings, positions went from 2/266 to 208/266. No position was wrong after the change; the rest are missing. One of the 149 shots runs the wrong way. Reconstruction takes one to six seconds per clip on a laptop. It has not been timed on a phone.

**Clips from the flights.** The same clips hold 29 rallies, also marked by AI. With the shuttle as the phone tracks it, the clips covered at least half of 26 of them. With the rallies the flights add it is 28, and every added clip holds a rally. The one still missed is already under way when its video starts, and only one of its flights is solved. With a shuttle track from overlapping windows and without repeated pictures the count goes from 21 to 27. There one added clip holds no rally: a player knocks the shuttle back and the other tosses it up with the racket, which the solver takes for a flight across the net.

**Last shots.** With both players tracked, the solver finds one last shot in the five clips. It falls beside the court on the side of the player who hit it. The check above only compares pictures, so a shot with the wrong hitter could still score there. That is why we looked at every last shot, also with three other sets of detections for the same clips. Together the four sets give five different ones, and all five match the video.

We also tested how easily something else is taken for a last shot, on all four sets. In each test the right answer is that there is none.

| What the solver was given | Taken for a last shot |
|---|---:|
| One of 15 flights that land, settled up to 0.1-0.5 s before it does | 0 of 274 |
| The same, with the flight fitted again to only what was seen before that | 2 of 250 |
| A flight that was returned, with the return missed by the solver | 5 of 301 |
| The same, and tracking lost at the end of the return | 0 of 301 |
| The same, and tracking lost three quarters of the way | 2 of 301 |
| The same, and tracking lost halfway | 1 of 301 |

The two are one landing, and the five are two returns, each seen in two or three of the sets. A fast flight that is settled long before it lands can be metres off in depth. The rest of its fall then does not follow it and can be taken for a shot. In a simulation this happens in 35 of 4424 cuts when the shuttle hardly moves after it lands, nearly all of them 0.3 s before the end of a smash. When it slides on at up to 2 m/s it is 215. A shot that clips the tape and drops just behind it can be drawn as one the net stopped, because one camera cannot tell the two sides of the net apart there.

### Feet at ankle height on 22 December 2026

The same five clips and labels, solved on the same worker output, without the last shots. The only difference is where the players stand: under the ankles as described in [Measurement and uncertainty](#measurement-and-uncertainty), or where the rays through the ankles reach the floor.

| | On the floor | Under the ankles |
|---|---:|---:|
| 3D positions | 218/266 | 224/266 |
| Hits | 158/173 | 156/173 |
| Shots the right way | 135/149 | 138/149 |
| 3D positions, far player removed | 208/266 | 207/266 |
| Hits, far player removed | 152/173 | 149/173 |
| Shots the right way, far player removed | 129/149 | 129/149 |

No position is wrong either way, and one shot still runs the wrong way.

| Clip | Camera above the court | Near player moved | Far player moved |
|---|---:|---:|---:|
| Phone 1 | 1.8 m | 0.37 m | not tracked |
| Phone 2 | 2.3 m | 0.61 m | 0.92 m |
| Arena, both clips | 3.2 m | 0.38 m | 0.61 m |
| Broadcast | 9.7 m | 0.23 m | 0.30 m |

The moves are medians, towards the camera. No player position was lost except 36 on one arena clip, where the near player at the net had been taken for the far player. Before, a near player at the net could appear on the net itself. Now nobody comes within 10 cm of it. The depth between the drawn shoes and the player's marker fell from a mean of 0.2-0.8 m to 1 cm. The check for airborne far ankles still finds the same dips on these clips. In an older pose pass over phone 2 it finds one more: a jump whose two deepest frames used to fall outside the court. This rests on geometry and on pictures of planted feet. No court survey was available. Saved recordings keep their old positions until they are analysed again. The Skeleton panel reads the saved joints, so it shows the new distances at once.

### Cloud replay check on 21 December 2026

The 72.7 s recording contained 2,182 frames and three saved clips. The old download contained no shuttle positions and two zero timestamps. The replacement had 773 direct TrackNet observations and a strictly increasing clock. We checked the bytes downloaded after publication with the shared mobile replay code. The clips retained their original timestamps.

| Playback check | Measured frames with a video ring | Estimated 3D segments |
|---|---:|---:|
| Original cloud download | 0 | 0 |
| Replacement with clip timing and markers limited to review endings | 197 | 4 |
| Markers throughout the measured action | 321 | 4 |
| Additional corroborated runs and a distance check for fallback detections | 434 | 6 |

The six fits span about 4.1 seconds. The longest continuous sequence of fits runs from 19.97 s to 23.07 s. The ring appeared on 44, 121 and 269 frames in the three clips. Each displayed coordinate matched a TrackNet observation. Ten source-frame spot checks included one from each of the five additional runs.

We also hid each TrackNet point in turn. Of 773 frames, 274 had a YOLO fallback above the confidence floor. The distance check reduced selections over 100 stabilized pixels from the withheld point from 92 to 4. It also reduced matches within 16 pixels from 180 to 175. Among the remaining candidates, one had an intermediate error and the rest were rejected. This measures agreement with withheld detections on one recording. It cannot establish true detection accuracy, shuttle height or performance at other venues.

The 1920 × 1080 club singles recording contained 603 frames. The comparison uses the same 154 source frames (zero-based 287 through 440, 9.560 to 14.661667 s). The desktop rerun used the mobile ONNX models, recorded court marks and camera motion, source presentation times, shared player selection, flight solver and drawing code. There was no manual joint cleanup in the automated preview.

| Measure in the excerpt | Earlier presentation | Mobile models, full frame | With moving far-court crop |
| --- | ---: | ---: | ---: |
| Near-player position samples | 153 | 151 | 151 |
| Far-player position samples | 145 | 1 | 143 |
| Accepted flights | 5 | 1 | 5 |
| Frames with a shuttle estimate | 154 | 31 | 154 |

The crop pass requested 516 additional pose evaluations across the full recording. On the excerpt the five flight boundaries matched the presentation, and the median distance between the two fitted shuttle paths was 2.8 cm in the virtual court. A five-fold check withheld every fifth frame's shuttle observations and fallback boxes, rotating the offset. It recovered 153 of 154 withheld positions, with a median difference of 2.53 pixels and a 90th percentile of 6.64 pixels against TrackNet. These are agreement checks with shared inputs. They cannot establish physical accuracy, identity correctness, or forced versus unforced errors. The preview is a desktop export of the shared scene. Measure device processing time, battery use and heat on complete matches before rollout.

For physical validation, compare against independently calibrated, synchronized multi-camera footage and report height, depth, net clearance and contact timing errors alongside the fraction of flights retained. Include handheld clips, fast drives, short net shots, occlusions and cuts.

## Run a comparison without trained models

The desktop experiment in `tools/corpus` requires Python 3.9+, NumPy, OpenCV and the JVM build. It reads the original recording and a JSON file with the twelve source-pixel court marks, either at the root or in `manual_court_keypoints`. Include `marked_at_s` for a court marked after the first frame. Run from the project root using paths for the same recording.

```sh
work=$(mktemp -d)
python3 tools/corpus/motion_review.py /path/to/source.mov /path/to/video.json "$work/motion.json"
./gradlew :analysis:motionReplay --args="$work/motion.json $work/replay.json"
python3 tools/corpus/score_motion.py "$work/motion.json" "$work/replay.json"
python3 -W error -m unittest discover -s tools/corpus
```

Pass `--players-reference /path/to/players_reference.json` to the scoring command for an optional comparison with the existing two-player reference. Use the identical video and zero-based frame numbering. Scoring counts a missing position as a miss and excludes frames without reference positions. Matching frame counts alone cannot establish that two recordings are the same.

1. Optical flow estimates camera motion from the marking frame. A median background and changed silhouettes supply a floor location per side. Small bright objects with consistent velocities supply possible shuttle observations. A height check suppresses reflections and can lose low serves. Camera cuts, stationary players, crossing bodies and shoe reflections remain failure cases.
2. The Python export includes source pixels, stabilized pixels, court positions and independent review suggestions from gaps in motion. The JVM task feeds stabilized observations and empty pose lists into the same 3D solver as the app. The task has no detector or cached camera input. Its flight-derived cues are separate from the motion suggestions evaluated in the experiment.
3. Count frames inside the union of accepted flight intervals. A fitted path can include short interpolations. This measures how much of a replay shows a shuttle. Physical accuracy requires separate measurements.

Keep these files outside app storage. The mobile replay still uses its local detectors. The test adds no inference dependency to either phone platform.

## Far-player depth calibration

The far-side recovery pass can compare a full-frame pose with a tighter crop of the same player. It uses the existing on-device YOLO26n-pose session. It runs only when the video already needs recovery and at least six eligible sampling positions exist. Full tracks and clips too short for calibration incur no extra crop inference. Each check is spaced about two seconds apart at the nominal frame rate. Missing frames continue to use the wider recovery crop.

`FarAnkleCalibration` compares shoulder and ankle centres in source pixels. A crop must have a single plausible match. It measures how far the detected ankle midpoint moved down relative to the player's shoulder-to-ankle height. Within 16 seconds on each side it requires six distinct timestamps, at least 75% support for lowering the ankles and an interquartile range no greater than 5% of body span. The median correction is capped at 4% of span. It applies only to eligible original full-frame far-player ankles. Camera tracking loss and timestamp discontinuities split the calibration. It skips anybody within 50 cm of the net. The raw input remains unchanged. The returned local analysis frames contain the refined observations, so the final path selection, skeleton, court position and flight fit can use them together.

### Desktop comparison on development recordings

Both versions use the same player, shuttle and bystander tracking. Only the sparse checks and their derived correction differ. The reference is an existing high-resolution YOLO26x-pose track. Each reference frame with a missing prediction counts as a miss for the 0.5 m threshold. Median distances use frames with predictions.

| Far-side result | Before calibration | With calibration |
| --- | ---: | ---: |
| Arena within 0.5 m | 875 / 1,712 (51.1%) | 1,342 / 1,712 (78.4%) |
| Arena excluding calibration frames | 862 / 1,688 (51.1%) | 1,321 / 1,688 (78.3%) |
| Arena median distance | 0.491 m | 0.234 m |
| Arena 90th percentile distance | 0.837 m | 0.748 m |
| Arena median signed depth offset | −0.484 m | −0.161 m |
| Arena missing reference positions | 17 | 18 |
| Arena differences above 2 m | 3 | 3 |
| Club within 0.5 m | 373 / 407 (91.6%) | 373 / 407 (91.6%) |
| Both recordings within 0.5 m | 1,248 / 2,119 (58.9%) | 1,715 / 2,119 (80.9%) |

There were 30 extra crops in 2,182 arena frames. Of these, 24 had a reference position. The club clip needed recovery on every frame and supplied no full-frame far-side pairs. Its output stayed identical. Near tracks and review timestamps stayed identical on both recordings. Both kept the same flight intervals. The arena's fitted 3D shuttle positions changed by up to 0.40 m. This comparison gives no independent evidence that the shuttle path is more accurate. Test new angles, camera changes, phone processing time and battery use before a wider rollout.

### Local agreement and 3D foot placement

The shared Kotlin code uses the same crops and the same pose session on both phones. Reanalysing a recording applies the revised ankle calibration. Existing saved tracks already get the playback changes when opened in the updated app.

1. **Calibration.** Prefer the 16-second window on either side described above. If it lacks consensus, require at least six consecutive checks inside that window, all showing a downward shift greater than 1% of body span. A missed check, a gap over 2.5 seconds or a change of view ends a run. Apply the same spread test and 4% cap, and only between the supporting checks. A forward and backward pass limits the change in correction to 4% of body span per half-second. It can only reduce a correction. A singular camera transform also breaks the view.
2. **Far-player replay.** The usual depth correction uses the two neighbouring source frames, each within 50 ms. It moves depth halfway towards the line between them, by at most 25 cm. For unusually large steps, the display checks up to five consecutive observations. At an edge, it requires two additional plausible steps on the tracked side before damping the endpoint by at most 25 cm. A step between consecutive frames can animate only when the raw or corrected positions meet the movement bound. Interpolation across missing frames still requires plausible raw endpoints. Receiver pressure, contacts, heatmaps and flight fitting use the recorded evidence.
3. **Shoes.** Each ankle is placed where its ray passes 9 cm above the court, the height the player's position is read at, and at most 62 cm from that position in depth. A missing ankle stays hidden. No pose is inferred for the temporary occlusion marker.

The comparison below starts from the previous **with calibration** version. It uses the same cached detections and recorded timestamps. The YOLO26x-pose reference runs only in evaluation. These are development clips. Shared detector and perspective errors can affect both tracks. No manual court survey or independent player labels were available.

| Far-player agreement within 0.5 m | Previous | New calibration | New calibration and replay |
| --- | ---: | ---: | ---: |
| Arena | 1,342 / 1,712 | 1,516 / 1,712 | 1,539 / 1,712 |
| Club | 373 / 407 | 373 / 407 | 374 / 407 |
| Combined | 80.9% | 89.1% | 90.3% |
| Excluding calibration frames | 1,694 / 2,095 | 1,866 / 2,095 | 1,889 / 2,095 |
| Inside review windows | 458 / 491 | 458 / 491 | 461 / 491 |
| During fitted flights | 320 / 340 | 320 / 340 | 324 / 340 |

For each reference frame, compare the two court coordinates in metres. Count all 36 missing tracked positions as misses even if the viewer can interpolate a marker. The combined median distance on matched frames fell from 0.208 m to 0.182 m and the 90th percentile from 0.699 m to 0.466 m. The new replay moved 206 frames inside the threshold and 8 outside it. Three arena differences above 2 m remain. Most gains came between reviews. The screen recording has no comparable position reference.

To count abrupt depth changes, compare the middle of three consecutive tracked source frames with the time-weighted line between the outer two. Require both intervals to be 1–50 ms. A deviation above 20 cm occurred 286 times before and 112 times after, over the same 5,516 triples. This measures visual stability and can include genuine sudden movements. Across 5,677 poses with both shoes visible, 2,492 previously had a shoe midpoint over 40 cm ahead of or behind the displayed base in depth. Those versions read the position on the floor and the shoes above it. Both are now read at ankle height. Physical foot placement remains an estimate.

Across 8,757 source frames, the near-player tracks and all 28 fitted flights, 646 frames with a 3D shuttle, 13 review windows, contacts and ending cues stayed unchanged. No additional model calls were made. These checks do not establish shuttle accuracy or the cause of a rally ending.

The silent [before-and-after video](../output/Volleya-Far-Depth-Replay.mp4) shows the Kotlin renderer at one-third speed alongside frames 28–94 and 450–539 of the arena recording. The [frame comparison](../output/Volleya-Far-Depth-Replay.csv) uses zero-based indices. The court origin is the far left corner, with depth increasing towards the near player. The playback filter changes depth only, so replay uses the calibrated X coordinate. Blank values indicate missing observations. The [three-clip checks](../output/Volleya-Far-Depth-Checks.csv) include display stability and shoe alignment.

## Mobile review coverage

The first three checks describe earlier stages of development. The [rally continuity checks](#rally-continuity-checks) use the revised timing. The [flight recovery checks](#flight-recovery-checks) use that timing and measure the additional 3D paths.

We ran the shared Kotlin replay on saved local detector outputs from both development recordings. Each review has two possible player positions. Blank labels indicate insufficient evidence.

| Recording | Suggested exchanges | Depth shown | Left, centre or right shown | Wide hints |
| --- | ---: | ---: | ---: | ---: |
| Club, 603 frames | 2 | 4 / 4 | 3 / 4 | 0 |
| Arena, 2,182 frames | 5 | 9 / 10 | 7 / 10 | 1 |

The fourth arena review now ends at 57.402 s instead of 56.402 s. One lateral estimate falls near a zone boundary at the new timestamp. For each of five roughly marked arena actions, we measured the fraction covered by the best 2.5-second window starting at a review cue. The mean rose from 93.8% to 98.5%. Extra cues incur no penalty in this check. The result measures how easily the coach can get to the action. It cannot establish boundary accuracy, line-call accuracy or the cause of an error.

We compared both versions on the same 371 source frames from the seven updated review windows. A frame counts toward 3D coverage when its presentation time falls inside an accepted path, including interpolated positions. The last column counts the union of 3D positions and markers on the video.

| Recording | Review frames | Previous 3D | Updated 3D | Video marker | Either view |
| --- | ---: | ---: | ---: | ---: | ---: |
| Club | 106 | 81 | 81 | 102 | 104 |
| Arena | 265 | 76 | 163 | 243 | 246 |
| Total | 371 | 157 | 244 | 345 | 350 |

The arena replay gained three flights, one on the first exchange and two on the second. The twelve previously accepted flights across both recordings stayed identical. These recordings informed the recovery rules, so the results describe development coverage only. A marked object can still be a false detection. Validating physical accuracy needs independent labels and calibrated cameras.

The receiver check still produced a definite pressure estimate on two of the seven suggestions. In club rally 1 the near player's estimated shift was 0.02 m in 0.53 s. In club rally 2 the far player moved 2.02 m in 0.53 s and continued closing on the shuttle. Arena rally 5 had measurable movement with unclear pressure. The first arena path now ends near the floor, the second reply is shorter than the movement window, the third exchange has no fit and the fourth loses the 3D path above the court. None supports a reliable new pressure estimate.

We repeated the check on copies of the three measurable exchanges. Removing the incoming flight, omitting 300 ms of player positions during the approach, swapping the two tracks or removing action timing suppressed the estimate in each case. Removing positions in the second after arrival left all three results unchanged.

### Ending checks on the two development recordings

The seven review keys, receiver results, 15 accepted flights, rendered replay values and video markers stayed unchanged across 603 club and 2,182 arena frames. Replaying the same detector outputs produced these checks.

| Recording | Review | Check frame | Suggestion |
| --- | ---: | ---: | --- |
| Arena | 1 | 3.133 s | Check the singles sideline |
| Arena | 2 | 23.433 s | Check the singles sideline |
| Arena | 4 | 57.402 s | Possibly wide in singles |

The two club reviews and arena reviews 3 and 5 had no net or boundary suggestion. No suggested fault could be linked to a measured approach on these seven reviews. The positive net example and the linked pressure cases in the unit tests use constructed tracks. Independent accuracy for these cases remains unknown.

### Contact checks on the same recordings

We checked 20 selected moments against video during development. Tracking results were visible during selection. The reference times are approximate and the set omits other hits and non-hits. Both players were assumed right-handed in each clip when checking stroke estimates.

| Recording | Selected moments | Fitted contacts | Extra video windows | Suggested strokes |
| --- | ---: | ---: | ---: | ---: |
| Club | 8 | 6 | 1 | 4 |
| Arena | 12 | 7 | 2 | 3 |
| Total | 20 | 13 | 3 | 7 |

All 13 fitted contacts and three window seek times matched the observed side within one source frame. Each window contained the visual reference time. Two of the four selected returns in arena review 3 had a video window. At this stage that review had no fitted flight. The seven stroke estimates, including two new overhead forehands, agreed with the visual readings. Nine of 16 visually labelled strokes remained unclassified.

For these two inputs, all 2,785 replay frames, video markers, 15 fitted flights, seven ending keys, receiver results and line checks stayed unchanged. Removing the wrists, losing camera tracking, removing the entire shuttle track or swapping the player sides suppressed both types of suggestion. Removing all fits suppressed the 13 fitted contacts and retained the three video windows.

We also replayed a 5,972-frame screen recording with archived player poses, camera transforms, existing shuttle positions and the source video timestamps. Three fitted suggestions and three video windows aligned with visible swings on the indicated side. Other swings went unmarked. That check only inspected the proposed moments and used archived detections. Independent full-match accuracy remains unknown.

### Rally continuity checks

We replayed the saved detector outputs with the same source timestamps before and after the change. All 8,757 replay frames retained the same player and 3D shuttle positions. All 24 fitted flights stayed identical. The table counts review windows and frames with a video marker in the final 1.75 seconds of each window.

| Recording | Earlier reviews | Revised reviews | Earlier marker frames | Revised marker frames | Shortcuts to an earlier flight |
| --- | ---: | ---: | ---: | ---: | ---: |
| Club | 2 | 2 | 102 | 95 | 1 |
| Arena | 5 | 5 | 243 | 243 | 0 |
| Screen recording | 10 | 6 | 118 | 92 | 4 |

In the second club exchange, Review now follows the return from the previous cutoff at 15.062 s to the last tracked position at 16.295 s. The receiver estimate still describes the approach to the return at 14.662 s. The ring disappears during the missing observations. The app leaves the landing and cause undecided.

On the screen recording, seven fragments now appear as three exchanges. The six resulting windows across that recording cover 61.68 seconds in total, up from 21.88 seconds. Some boundaries are still incomplete. The later windows expose fewer markers and can miss the fitted part of an exchange entirely. All five shortcuts across the recordings led to a frame with a 3D shuttle in the intended review. All prior fitted contacts and video windows survived, with one additional video window on the screen recording.

We also removed observations from one track at a time on the screen recording. For each of the four gaps between fragments that now appear together, we centred a dropout at 25%, 50% and 75% of the gap. We held the fitted flights and detector windows fixed to isolate the review logic. Each cell counts how often a single review still covered both sides of the gap.

| Duration removed | Shuttle missing | Near player missing | Far player missing |
| --- | ---: | ---: | ---: |
| 100 ms | 12 / 12 | 12 / 12 | 12 / 12 |
| 200 ms | 12 / 12 | 12 / 12 | 12 / 12 |
| 600 ms | 4 / 12 | 0 / 12 | 0 / 12 |
| 1,200 ms | 0 / 12 | 0 / 12 | 0 / 12 |

These are development checks on existing tracking outputs. The timing rules require no additional model or cloud request. No review on these three recordings produced an automatic forced or unforced error suggestion. The two club pressure estimates are provisional. Independent reviewers have yet to establish the true rally boundaries and error labels.

### Flight recovery checks

We reran all 8,757 source frames from the same three development recordings. All 24 existing paths, 563 existing shuttle positions, player positions, video markers, 13 review windows and their contact and ending estimates stayed unchanged. The two new paths bring the totals to 26 flights and 615 frames with a 3D shuttle. Each row below counts the full review interval.

| Arena review | Source interval recovered | Frames in review | 3D frames before | 3D frames after |
| --- | --- | ---: | ---: | ---: |
| 2 | 20.667–21.533 s | 105 | 69 | 94 |
| 3 | 39.302–40.168 s | 109 | 0 | 27 |

Each recovered interval spans 27 source frames with 24 retained detections and three interpolations. In review 2 both contacts already had 3D positions. The net gain across the two reviews was 52 frames. The extended club return still lacks a reliable 3D fit.

We held the original camera, player positions, review windows and contacts fixed. We then removed each of the 44 interior detections separately and reran recovery. In 41 cases, the interpolated shuttle position projected a median of 2.04 pixels from the withheld detection at 1080p. The largest difference was 6.09 pixels. Three omissions created intervals longer than 120 ms and the app withheld the path. This measures agreement with the detector. Independent camera measurements would be needed to quantify physical 3D error.

We also removed different inputs from the arena data while keeping the original fits fixed. Removing the shuttle detections, one player or usable camera transforms suppressed both recoveries. Masking four consecutive frames in each flight also suppressed both. Removing the fitted contacts suppressed only the first recovery. Removing the video contact windows suppressed only the second.

Rescaling the same input coordinates and camera transforms from 540p through 2160p retained both fits. This check bypassed the detectors. In 30 trials per setting with independent, uniformly distributed horizontal and vertical offsets of up to two pixels per shuttle observation, the first fit survived 24 times and the second 30 times. At four pixels those counts fell to 8 and 27. The first shot is particularly sensitive to noisy tracking.

### Fast return checks

On the same three development recordings, the fast return pass added two paths in arena review 3. One is partial. All 26 previous paths and 615 previously visible shuttle positions stayed unchanged. All 8,757 source timestamps, player tracks, video markers, 13 review windows, contact suggestions, pressure estimates and boundary checks also stayed unchanged.

| Arena review 3 | Before | After |
| --- | ---: | ---: |
| Frames with a 3D shuttle in the 109-frame review | 27 | 58 |
| Frames with a 3D shuttle in the 51-frame preview | 11 | 42 |
| Frames with a temporary receiver ring | 0 | 10 |

Using zero-based source frames, the app leaves frames 1206–1214 blank in 3D. It shows the end of the fast shot at 1215–1220 and the reply at 1220–1245. The two paths share one turn. Together they add 31 distinct frames. The full three-recording total is 646 frames with a 3D shuttle.

We held the original detector output, player tracks and review windows fixed and omitted each shuttle detection from frames 1208–1245 separately. The app displayed an estimate in 24 of the 38 trials. Among those estimates the median difference from the withheld detection was 1.19 pixels at 1080p and the maximum was 4.12 pixels. Four fewer estimates survived after requiring consecutive detections around the turn. Before that check, the largest difference was 14.99 pixels. The test includes the seven frames that already lacked reliable depth, plus the shared turn and the endpoints.

Adding independent horizontal and vertical offsets to the shuttle detections retained the pair in 20 of 20 trials at up to one pixel, 18 of 20 at two pixels and 3 of 20 at four pixels. Removing either side of the receiver's foot track around the gap, the wrist evidence or the camera transforms suppressed the pair. Moving the far player's estimated depth by 50 cm moved the estimated turn by about 49 cm. The pixel comparison cannot establish physical depth, contact type, a fault or which player won the rally.

### Fast return depth when the hitter is hidden

When a contact already has a depth constraint at least 40 cm from the net, `FlightFit` checks for a tracked player on that side. If the hitter is missing, the opposite player's feet and wrists cannot supply the starting depth, reach constraint or minimum player count for that endpoint. If only the hitter's wrist is missing, the solver retains the feet and drops the opponent-only wrist evidence. The solver still tries both directions when the hitter is visible. Contacts close to the net and flights without a contact constraint keep their existing behaviour. No model or extra inference is required.

In arena review 3, the receiver is hidden at frame 1220 (40.668 s). Removing only the opponent's tracking data at that frame previously changed the fitted shuttle depth by 22.1 cm. After the fix, removing that data or substituting 13 other opponent positions gave the same estimated contact. The new estimate is 5.49 m from the net on the far side. Its depth still depends on where the receiver is estimated to be. Moving both supporting receiver positions 25 cm in either direction moved the fitted depth by about 25 cm. The single camera supplies no independent measurement of the actual contact depth.

The same 28 flights and 646 visible shuttle frames survived across 8,757 source frames. Only the two paths covering frames 1215–1245 changed. The other 26 paths, player positions, all 13 reviews, contact suggestions, pressure estimates and ending cues stayed identical. Reanalyse the recording to regenerate saved paths.

| Arena stress test | Before | After |
| --- | ---: | ---: |
| Withheld detections with a usable estimate | 24 / 38 | 24 / 38 |
| Median projection difference for those estimates | 1.19 px | 1.18 px |
| Maximum projection difference | 4.12 px | 4.01 px |
| Pair retained with up to 1 px of added noise | 20 / 20 | 20 / 20 |
| Pair retained with up to 2 px of added noise | 18 / 20 | 17 / 20 |
| Pair retained with up to 4 px of added noise | 3 / 20 | 1 / 20 |

The noise test uses the same seeded horizontal and vertical perturbations before and after. The revised solver drops more noisy paths. This comparison measures sensitivity on one exchange. It cannot distinguish a justified rejection from a missed return. The video test removes tracking data only, so the opponent remains visible in the footage.

[Silent replay](../output/Volleya-Return-Depth.mp4) · [Position changes](../output/Volleya-Return-Depth-Checks.csv) · [Frame and omission checks](../output/Volleya-Return-Depth-Frames.csv)

The CSV files use metres. Shuttle depth is signed from the net, negative on the far side. The opponent's court coordinate is measured from the far baseline. Empty values indicate that no estimate was available.

### Fast return stability across phone frame rates

The baseline here includes the hidden-hitter depth fix above. All 28 flights, 646 visible shuttle frames, 13 review windows and 8,757 timestamps survived the new pass over the three development recordings. Only the two flights at arena frames 1215–1245 changed, by at most 3.56 cm. The median projection errors for those flights fell from 1.58 to 1.24 px and from 1.24 to 1.18 px. The player tracks, contact suggestions and ending cues stayed identical.

We removed one detection at a time from arena frames 1208–1245. Both versions estimated the same 24 of 38 missing positions. The median difference from the withheld pixel fell from 1.18 to 1.13 px. The largest difference rose from 4.01 to 4.66 px. In 300 further trials with uniform noise up to ±1, ±2 or ±4 px on each axis, the solver retained the return 215 times, up from 201. All accepted turns remained at frame 1220. These tests measure agreement with the original detections. A single camera provides no independent 3D reference here.

| Added noise per axis | Retained before | Retained after |
| --- | ---: | ---: |
| ±1 px | 94 / 100 | 95 / 100 |
| ±2 px | 80 / 100 | 87 / 100 |
| ±4 px | 27 / 100 | 33 / 100 |

The simulation used a separate numerical integration of gravity and quadratic drag. Each exchange had a return at 0.5 s, a hidden receiver at contact, a brief loss after launch and a calibrated 1920 × 1080 camera. For each trial that both solvers accepted, we averaged the 3D distances to the simulated positions at identical displayed timestamps. Each trial then had equal weight. Rejected flights contribute to the recovery counts only.

Four development trajectories at 24, 30 and 60 fps produced 3,612 trials including clean inputs and 100 noise samples per level. Recoveries rose from 937 to 1,585. Seven previous recoveries dropped out. On the 930 common recoveries, mean error fell from 7.47 to 7.05 cm. On the four common clean trials it rose from 1.56 to 1.68 cm.

We then tested 100 additional simulated trajectories with both lateral directions, varying launch and return positions, drag of 0.17–0.22 per metre and at least 3 cm of net clearance. Each had one clean trial and one at each noise level per frame rate. With accurate receiver positions, the results were as follows.

| Source rate | Recovered before | Recovered after | Mean 3D error on shared recoveries, before → after |
| --- | ---: | ---: | ---: |
| 24 fps | 0 / 400 | 112 / 400 | No shared recoveries |
| 30 fps | 97 / 400 | 97 / 400 | 7.11 → 6.55 cm |
| 60 fps | 36 / 400 | 36 / 400 | 4.80 → 4.79 cm |
| All rates | 133 / 1,200 | 245 / 1,200 | 6.48 → 6.07 cm |

The 112 newly recovered 24 fps trials averaged 7.18 cm of error. Across all 245 new-version recoveries the mean was 6.59 cm and the worst individual frame missed by 70 cm. The solver declined 955 trials. The tests start at the fast-return recovery step with known shot timing and synthetic player tracks. They do not measure whole-match detection rates, real-world depth accuracy or unforced-error classification.

Moving the supporting receiver positions 15 cm toward or away from the net left roughly 15 cm of contact error in either direction. With a 15 cm shift away from the net, the paired 60 fps mean rose from 6.75 to 6.84 cm. Better receiver localisation remains important. All trials use the same camera geometry.

The [summary](../output/Volleya-Fast-Return-Stability.csv), [arena noise trials](../output/Volleya-Fast-Return-Arena.csv), [withheld detections](../output/Volleya-Fast-Return-Omissions.csv) and [development trials](../output/Volleya-Fast-Return-Trials.csv) cover the first two checks. Arena noise uses Kotlin seed 661799. Development noise uses 326927 plus the frame rate and trajectory index.

The [additional trajectory results](../output/Volleya-Fast-Return-Validation.csv), [individual trials](../output/Volleya-Fast-Return-Validation-Trials.csv) and [trajectory parameters](../output/Volleya-Fast-Return-Trajectories.csv) cover the broader check. The trial rows use each version's full displayed path. The paired summary uses their common timestamps. The parameter file gives court positions and net clearances in metres. Flights last 0.5 s and 5/6 s. Noise uses Kotlin seed 436992 plus the frame rate plus 100 times the trajectory index. Blank values indicate an unavailable estimate or comparison.

### Receiver depth during a fast return

The shared Kotlin solver now uses the same depth estimate as the replay in two situations. Neither changes the stored player track, heatmaps or rally scoring.

* **Near player hidden.** For an accepted gap of 100–450 ms, use the frame immediately outside each edge to estimate depth velocity from the source timestamps. Move halfway from straight-line interpolation towards cubic Hermite interpolation, capped at 10 cm. This lets a player slow down or reverse. Missing neighbours, an unsuitable interval, movement across court sides or a depth speed above 8 m/s leave the straight line in place. Ordinary playback still stops interpolating at 280 ms. A longer gap needs a shared turn between recovered flights and gets a floor marker only.
* **Far player visible.** Check the raw position against both sides of the contact first. A mismatch of 45 cm or more still rejects it. With three consecutive, plausible samples, the solver now uses the replay's existing ankle correction for the contact constraint. Far-player gaps keep linear interpolation. Velocity estimates from the more distant ankles increased error on two of the three development clips.

Reanalysis refreshes saved flights. Existing replays with source timestamps get the near-player display change when opened. The two extra positions come from the existing track. Neither phone needs another inference pass, network call or model.

#### Checks on recorded tracks

We hid intervals around known near-player positions. After choosing the method, we tested five additional gap patterns. Each pair gives the number of source frames from the target to its left and right supports. The pairs were (2, 3), (4, 3), (6, 4), (5, 7) and (7, 2). The 26,244 eligible comparisons used 5,726 distinct target frames from the same three development clips. The checks measure recovery of the recorded depth. The separate YOLO26x-pose comparison covers the two clips with reference tracks. Both detectors can share errors.

| Mean absolute depth difference | Cases | Before | After |
| --- | ---: | ---: | ---: |
| Near player against withheld track | 26,244 | 9.33 cm | 8.61 cm |
| Near player against reference | 11,920 | 12.26 cm | 12.04 cm |
| Visible far player against reference | 2,020 | 22.50 cm | 21.86 cm |

The far-player check treats every eligible visible frame as a potential contact. Within the near-player holdouts, 14,042 estimates improved and 10,940 worsened. The 90th percentile fell from 22.63 to 21.01 cm. On unmodified recordings, exactly 24 interpolated near-player positions changed, by up to 4.05 cm. Only eight of these had reference positions. All 28 shuttle flights, 13 review windows, ending cues, source timestamps and measured player tracks stayed identical.

#### Simulated contact errors

Using the [100 simulated trajectories](../output/Volleya-Fast-Return-Trajectories.csv) above, we kept the far player visible and shifted the tracked depth at contact. Each shift had 1,200 trials at 24, 30 and 60 fps. Errors below are mean distances to the true simulated contact on trials both versions recovered. Positive shifts move the far player toward the net.

| Shift on contact frame | Recovered before | Recovered after | Shared trials | Mean contact error before → after |
| --- | ---: | ---: | ---: | ---: |
| None | 245 | 245 | 245 | 0.73 → 0.73 cm |
| −15 cm | 249 | 249 | 248 | 15.01 → 7.54 cm |
| +15 cm | 239 | 243 | 239 | 15.07 → 7.60 cm |
| −30 cm | 253 | 249 | 249 | 30.00 → 15.01 cm |
| +30 cm | 236 | 238 | 235 | 30.05 → 15.07 cm |

When **every** supporting position was off by 15 cm, both versions still missed the contact by about 15 cm. Correcting that bias needs independent depth information. These results do not establish real-world contact accuracy.

[Track checks](../output/Volleya-Receiver-Depth-Checks.csv) · [Changes in playback](../output/Volleya-Receiver-Depth-Playback.csv) · [Simulation by frame rate](../output/Volleya-Receiver-Depth-Simulation.csv)

### Court marks and persistent far-player offsets

Reanalyse the recording to regenerate the player tracks and flights. Both changes run in shared Kotlin on Android and iOS. They use the court points and existing local pose detections. Neither adds a model or sends video off the phone.

#### One misplaced court mark

One bad baseline corner can move an entire player track. The player selector, far-side crop and 3D camera now use the same check when the court is calibrated. The saved taps and original court-quality gate stay intact.

1. Skip exact automatic fits, unusable nets, out-of-frame marks and original maximum residuals outside 0.01–0.90 m.
2. Predict each mark from the other eleven. Consider a correction only if the discrepancy is 1–5% of the projected net span and 0.08–0.90 m on the floor. Every other mark must fit within both 0.8% of the span and a quarter of the discrepancy.
3. Check each remaining mark against a fit using the other ten. Each must be predictable to within 1% of the span. Keep the original court if the candidate would change the service-line interpretation, leave the image or give multiple possible corrections.

The solver reuses its buffers within a calibration. A consistent shift of the whole court or an incorrect camera model can still pass these checks.

**Camera simulations.** We tested 54 camera setups during development and 54 more using new resolutions, poses, focal lengths and random draws. The table uses the second set. Each condition had 648 trials, one per mark per camera. Each trial measured depth at 18 known floor positions and projection at 54 airborne positions. Projection errors are scaled to a 1,920 px image width.

| Input | Mean player depth error before → after | Mean airborne projection error before → after | Depth improved / worsened |
| --- | ---: | ---: | ---: |
| Accurate marks | 0 → 0 cm | 0 → 0 px | 0 / 0 |
| Small random errors on all marks | 0.84 → 0.84 cm | 0.58 → 0.58 px | 0 / 0 |
| One displaced mark | 2.94 → 0.28 cm | 2.31 → 0.19 px | 612 / 0 |
| One displaced mark plus small errors | 3.32 → 1.46 cm | 2.50 → 0.96 px | 526 / 37 |
| Two displaced marks | 4.90 → 4.90 cm | 3.47 → 3.47 px | 0 / 0 |
| Two displaced marks plus small errors | 4.77 → 4.75 cm | 3.37 → 3.35 px | 3 / 1 |

Displacements were 1.5–3.2% of the projected net span in a random direction. Small errors were uniform within ±0.2% of the span on each axis. The second set used widths of 960, 1,440 and 2,560 px, a 16:9 aspect ratio, focal length of 0.68 times the width and Kotlin seed 980733. These tests isolate the geometry and assume the feet are on the ground. [Court results](../output/Volleya-Court-Calibration.csv) · [Individual camera trials](../output/Volleya-Court-Calibration-Trials.csv)

#### Far-player calibration on recordings

Two new fallback rules use the existing crop comparisons described above. The original whole-window decision and uninterrupted runs take priority. If neither covers a frame, shifts within 1% of the shoulder-to-ankle span are neutral in the directional vote. They still count toward the median and spread. The fallback needs at least six clear downward shifts, at least three times as many as opposing shifts, a median of at least 2% and an interpolated interquartile range at most 5%. At the start or end of a recording, a truncated window with exactly five checks may use one more within 20 seconds. The closer endpoint must be within four seconds, with no opposing check or change of view. The 4% cap and rate limiter still apply.

The [silent portrait comparison](../output/Volleya-Far-Calibration.mp4) shows arena frames 180–258 and 2110–2181 at one-third speed. The green pointer identifies the far player. The lower views use the Kotlin replay renderer at the original timestamps. The gold trace is an evaluation-only YOLO26x-pose estimate. Gaps in that trace indicate missing reference data.

| Far-player replay measure on two recordings | Before | After |
| --- | ---: | ---: |
| Within 50 cm of the reference | 1,913 / 2,119 (90.3%) | 1,951 / 2,119 (92.1%) |
| Within 50 cm, excluding paired calibration frames | 1,889 / 2,095 | 1,928 / 2,095 |
| Median position difference | 18.2 cm | 17.3 cm |
| 90th percentile position difference | 46.6 cm | 43.9 cm |
| Mean absolute depth difference | 22.9 cm | 21.4 cm |

Of the reference frames, 42 moved inside the 50 cm threshold and four moved outside. All 36 missing track positions count as misses. The changes came from 198 far-player measurements in the arena recording. The club recording stayed unchanged. The third recording has no comparable reference. The court-mark check left the original three calibrations intact. Player identities, crop requests, all 28 fitted flights, the 13 review windows and ending cues were unchanged across 8,757 source frames.

The comparison measures agreement with a second detector on two development recordings. Both detectors can make similar mistakes. It cannot establish absolute player accuracy or classify the cause of a lost point. [Reference checks](../output/Volleya-Far-Calibration-Checks.csv) · [Changed measurements](../output/Volleya-Far-Calibration-Changes.csv)

### Fast return coverage and timing checks

The baseline includes the court and receiver corrections above. The updated solver uses the same local detector outputs. It can send more candidates to the existing physics checks. The tests below start with a supported overhead shot. They measure replay recovery, without establishing whole-match detection rates, error attribution or scoring accuracy.

#### Existing recordings

All 8,757 playback frames, 28 flights, 646 displayed shuttle positions and 13 review windows stayed the same across the arena, club and third recordings. The only serialized change was the median pixel error on one arena flight, from 1.24 to 1.10 px after excluding the hidden launch. Its coordinates stayed identical.

In arena review 3 we changed one source detection at a time across frames 1208–1245. Replacing it with a fixed background point, shifting it 55 px left or shifting it 55 px right gave the same result in each case. The solver retained 29 of 38 exchanges, up from zero. The turn stayed at frame 1220 in all recoveries. The omitted frame was inside the displayed portion in 23 cases. Interpolation differed from the original detection by a median 1.11 px and a maximum 4.66 px. Two consecutive false points or a false point followed by a blank suppressed the exchange in all 76 tests. Independent jitter of up to 1, 2 and 4 px per axis retained 219 of 300 exchanges, up from 215. These are repeated perturbations of one recorded exchange.

#### Simulated exchanges

We used 100 trajectories with a fixed impact and 120 with variable timing during development. We then generated 200 fresh trajectories with a separate gravity and quadratic drag integration, launch delays of 0–45 ms, impact times within 8.25 ms of 0.5 s and drag of 0.16–0.23 per metre. Each trajectory ran at 24, 30 and 60 fps with clean detections and uniform noise up to 1, 2 and 4 px on each axis. All used the same camera geometry, synthetic player tracks and a hidden receiver at impact. The first comparison uses the true receiver depth.

| Fresh trials | Before | After | Mean 3D error before | Mean 3D error after |
| --- | ---: | ---: | ---: | ---: |
| 24 fps | 204 / 800 | 322 / 800 | 9.32 cm | 9.36 cm |
| 30 fps | 161 / 800 | 328 / 800 | 9.43 cm | 9.26 cm |
| 60 fps | 33 / 800 | 246 / 800 | 6.40 cm | 6.89 cm |
| All | 398 / 2,400 | 896 / 2,400 | 9.12 cm | 8.65 cm |

We average distances to the simulated positions over the retained path samples in each recovered trial, then weight each recovered trial equally. The solver recovered 501 additional trials and declined three previously accepted ones. All 11,748 shared positions stayed identical. The change in average error reflects which trials were accepted. The 501 new recoveries averaged 8.27 cm. The worst single position across all recoveries missed by 91.41 cm.

Nine recovered turns at 60 fps were one frame away from the nearest source frame, up from zero. The largest time difference from continuous simulated impact was 10.95 ms. Mean contact error went from 2.38 to 2.47 cm. Repeating the same trials with a constant receiver depth offset drawn uniformly within ±30 cm per trajectory raised mean contact error from 14.47 cm in the baseline to 15.88 cm after this change. Receiver depth remains a major source of uncertainty.

Both versions rejected all 43,200 fresh negative controls across 18 variations. They include missing or false points around the turn, repeated false points, long losses, frozen targets and replies with no vertical or lateral motion. These controls cannot estimate the false-positive rate on unseen matches.

[Validation by frame rate and noise](../output/Volleya-Fast-Replay-Validation.csv) · [Individual fresh trials](../output/Volleya-Fast-Replay-Trials.csv) · [Recording checks and negative controls](../output/Volleya-Fast-Replay-Controls.csv)

### Mobile replay validation, December 2026

The fast return solver can now bridge an early missing observation at low frame rates and recognize some steep turns with less lateral movement. The contact still needs observations on both sides. The additional paths are for display only.

We generated 180 trajectories with a separate gravity and drag simulation, then sampled each at 24, 30 and 60 fps with up to 0, 1, 2 and 4 pixels of noise per axis. We repeated the same trials with one more detection removed. Mean error averages each accepted trial's mean 3D position error with equal weight.

| Simulated returns | Previously displayed | Now displayed | Previous mean error | Current mean error |
| --- | ---: | ---: | ---: | ---: |
| Standard | 731 / 2,160 | 1,139 / 2,160 | 9.70 cm | 10.64 cm |
| One extra missing detection | 470 / 2,160 | 1,007 / 2,160 | 8.37 cm | 10.45 cm |

All previously accepted trials remained supported. The 408 additional standard recoveries averaged 12.32 cm error. The worst single position across standard trials missed by 85.84 cm. Both versions rejected all 38,880 unsupported controls. These simulations measure coverage and position error under specific conditions. They cannot establish accuracy on unseen matches.

Across three development recordings, 8,757 frames yielded the same 13 review windows, 28 fitted flights and 646 displayed shuttle positions. Of 16 measured contacts, four received shot suggestions. Two approaches received pressure estimates. No ending had sufficient evidence to suggest a forced or unforced error automatically.

Far-player depth now uses four surrounding positions to check isolated 14–40 cm deviations. Both legs of the reversal must exceed 8 m/s and the outer samples must be within 4.5 cm of the motion predicted from the inner pair. The correction changes playback and the depth constraint for fast returns. It leaves raw tracks intact. Only two frames changed in the original recordings. One moved closer to a second detector's estimate and one moved farther away. That detector is an imperfect reference.

In a separate stress test we injected a single 30 cm depth error into 10,786 five-frame windows. Both versions supplied an estimate in 10,131 trials. All 1,447 estimates that changed moved closer to the original track. This check does not address a persistent camera or depth bias.

[Return coverage](../output/Volleya-Return-Coverage.csv) · [Recording checks](../output/Volleya-Recording-Checks.csv) · [Changed depth samples](../output/Volleya-Receiver-Depth-Audit.csv) · [Injected depth errors](../output/Volleya-Depth-Stress.csv)

#### Native pipeline checks

During development the iOS simulator processed the 2,182-frame handheld recording with the supplied court marks in 1,282 seconds in Debug. The near player had 2,162 positions (99.08% coverage). Against the existing reference track the median distance was 1.8 cm, the 95th percentile was 5.3 cm and the maximum was 11.6 cm. These figures apply only to near-player positions in that recording. The Android emulator passed both the local analysis and heatmap integration tests on a 320-frame excerpt. The analysis found a visible shuttle in 94 frames and produced one rally clip.

These end-to-end checks ran before the final tuning. The final Kotlin suites ran on JVM, Android unit tests and iOS Simulator. The final iOS app suite ran with the two opt-in recording and throughput tests disabled. Physical-device speed, sustained memory use, heat and battery consumption over a full match remain unmeasured.

### Split rallies in edited footage

When two fitted flights are more than 3.1 seconds apart, the replay checks the shuttle and both players across the whole gap before extending the individual windows. It can join the flights within the same detector segment or when both lack a segment and none intervenes. Joining two flights without a segment gives the user one video review and adds no ending prediction.

The new rule needs a measured return, moving shuttle observations in at least 75% of the frame intervals and no motion loss longer than 250 ms. The near player must meet the existing movement and tracking checks. With this dense shuttle evidence the far player may be visible in as few as 40% of frames, with at most one second between accepted positions. Conflicting foot positions, a stationary player or a camera tracking failure prevent this fallback. The check runs on stored detections in shared Kotlin. Reanalyse a recording locally to update the review windows. Existing calls remain keyed to their original timing.

#### Timing check

We marked 24 stretches of visible play in an edited 481.28-second highlights recording before inspecting the new replay output. The manual visual pass sampled frames every 200 ms around changes in play. Many camera cuts occur after the serve. Starts are the first visible main-angle play and stops are approximate. They cannot establish exact rally boundaries or fault labels.

For each marked stretch, take the single review window with the most overlap. Sum the seconds covered inside the marked stretches and divide by all marked playing time. A missing window contributes zero. Extra windows are listed separately. This measure rewards keeping a rally together. The per-window table also shows intersection over union so oversized windows are visible.

| Input | Visible stretches | Best-window time before | Best-window time after | Split stretches before → after |
| --- | ---: | ---: | ---: | ---: |
| First 80 s, used for tuning | 4 | 31.20 / 45.80 s (68.1%) | 43.12 / 45.80 s (94.1%) | 2 → 0 |
| Next 72 s, fresh detections after tuning | 4 | 23.52 / 37.80 s (62.2%) | 23.52 / 37.80 s (62.2%) | 0 → 0 |
| Entire recording, archived tracks | 24 | 21.64 / 247.00 s (8.8%) | 21.64 / 247.00 s (8.8%) | 1 → 1 |

The first two passes used local TrackNet, badminton detector and 960-pixel pose weights in ONNX Runtime on a desktop. Each excerpt had its own background estimate. The Kotlin coordinator used fixed court marks from the main angle. Both versions saw the same captured detections for each comparison. The sources yielded 13 and two fitted flights respectively, unchanged. The archived pass reused already filtered shuttle positions and historical poses from the same recording, without fresh detector boxes. It overlaps the two excerpts and is unsuitable for estimating mobile detection performance.

One extra 0.52-second opening window remained in the first pass. In the second pass the 102.0–111.8 s exchange only covered 103.68–106.20 s, and 123.6–130.2 s had no review window. Only three of the four second-pass stretches overlapped any review. No forced or unforced call emerged. An unseen, unedited match and independent reviewers are still needed. Replaying the earlier three development recordings left the serialized replays, positions and ending estimates unchanged.

[Visible play](../output/Volleya-Wide-View-Anchors.csv) · [Every review window](../output/Volleya-Review-Windows.csv) · [Timing comparisons](../output/Volleya-Timing-Check.csv)

### Recovering missed exchanges and endings

The Android and iOS coordinator checks for play in the gaps between unpadded clips. A new clip needs a calibrated court, both players moving on their own sides and at least 1.5 seconds of sustained shuttle motion. The shuttle must descend and turn upwards within reach of a tracked player. The check uses the measured pixels before and after the turn, adjusted for camera motion. It makes no attribution to either player. A toss, camera pan or hidden reversal alone cannot start a clip.

The 3D flights can add a clip as well. The coordinator solves them once, before the clips are final, and the replay uses the same flights. Two or more flights make a rally when each starts within 2 s of the end of the one before. That leaves room for one flight the solver missed. A last shot to the floor or into the net counts as a flight and ends the rally. The clip runs from the first launch to the end of the last flight, with the usual padding. It is only added when it lies more than 3.1 s from every rally that already had a clip, so no clip moves. Two rallies found this way can lie closer together. They get a clip each: a last shot ended the first one, or the pause after it is longer than a missed flight. The padding of those two clips can overlap. The code is in `FlightRallies.kt`. A cloud video keeps the clips the cloud cut.

Within one review, a brief loss of up to 750 ms can separate two measured returns. A fitted flight outside the detector windows can also continue into a clip supported by a return, or follow it. Both sides need motion up to the gap and the player and camera tracks must support continuity. Separate detector windows keep their boundaries. A descent followed by at least 650 ms of stationary jitter can shorten the tail, preserving any fitted flight. These decisions change which part of the video is reviewed. They add no shuttle positions inside a gap and use no extra inference or Astra calls.

Reanalyse with player tracking enabled to refresh saved reviews. A saved call remains associated with its original start, end and seek times if those change.

#### Timing comparison

The baseline includes the split-rally fix above. We used the same 25 fps main-angle markings, local desktop inference and shared Kotlin coordinator for both versions. Each row below uses the best single review per marked stretch, with misses counting as zero. The clip measurements in the CSV use unpadded detector boundaries. Their endpoints can differ from the last observed action in a replay.

| Video time | Marked stretches | Coverage before | Coverage after | Stops within 1 s before → after |
| --- | ---: | ---: | ---: | ---: |
| 0–80 s | 4 | 94.1% | 97.7% | 3 → 3 |
| 80–152 s | 4 | 62.2% | 67.3% | 2 → 2 |
| 152–218 s | 3 | 60.4% | 84.5% | 0 → 2 |
| 218–300 s | 5 | 71.9% | 72.4% | 2 → 2 |
| 300–370 s | 4 | 53.0% | 60.2% | 1 → 2 |
| 370–450 s, held out | 4 | 87.0% | 87.0% | 4 → 4 |
| All six excerpts | 24 | 72.7% | 79.0% | 12 → 15 |

The first 20 stretches are development and regression data. The first attempt at 218–300 s split one continuous review because it compared each new return to the first return in a group. Comparing adjacent runs kept the 280.16–295.20 s review together. At 300–370 s the initial version recovered 2.52 s as a separate review. That left coverage at 53.0% and increased the split count from two to three. Pairing the unassigned flight and supported return produced one 314.24–321.08 s review and restored the split count to two.

Across those 20 stretches, the best single review covered 136.68 → 152.24 of 197.60 visible seconds. One extra opening window remained. The 123.6–130.2 s stretch now has a 125.40–127.32 s review. The 102.0–111.8 s review still ends 5.60 s early. The 1.2 s stretch at a camera change remains missing. The 51 fitted flights were identical. Replaying the three earlier development recordings and the archived whole-match tracks also preserved their full serialized replays.

The final 80 seconds were evaluated after the last change. Both versions covered 42.96 of 49.40 visible seconds and produced identical replays. The 424.6–442.6 s stretch still has two reviews. This check showed no gain on new footage.

Across the six excerpts, 22 → 23 stretches had some overlap. Three remained split, one extra window fell outside marked play and no review spanned multiple stretches. The 74 fitted 3D flights were unchanged. Coverage describes visible playing time in this one edited match. It cannot establish positional accuracy, phone performance or a forced versus unforced error rate. Neither version made any pressure calls here.

[Coverage by excerpt](../output/Volleya-Rally-Coverage.csv) · [Every marked stretch](../output/Volleya-Rally-Coverage-Details.csv) · [Every review and clip](../output/Volleya-Rally-Coverage-Windows.csv) · [Run the scorer](../tools/corpus/README.md#visible-play-in-edited-footage)

### Keeping fitted flights together during short tracking losses

Android and iOS use the shared Kotlin replay logic. For two flights in the same unpadded clip, the replay checks the entire interval between the fits. It still needs both players moving, a continuous camera and video clock, a return and moving shuttle observations in at least 75% of the frame intervals. With that evidence, the replay can now retain two kinds of interruption longer than 250 ms.

- A slow, visible high clear must rise, turn and fall within 400 ms while travelling consistently across the image. A stationary detection fails this check.
- A loss of up to 750 ms needs a measured return on each side. One return may be cut short by the edge of a fitted flight. Only there, one missing pose frame can be checked against both adjacent frames. The same player must be within reach in both. This check creates no player position, hit, wrist or shuttle sample.

When a return falls between frames, the speed can appear briefly low. Between fitted flights the check evaluates both legs of the turn on the video clock. If an observed step crosses the 240 ms limit, only the fraction up to that limit contributes to displacement. No point is added to the replay. A common Kotlin test covers 96 combinations of 24, 25, 30 and 60 fps, 720p through 4K, a fixed or moving camera and four motion or tracking conditions.

The review also keeps measured motion overlapping the first and last fitted frames when the strongest run is in the middle. A toss touching only one boundary cannot displace an overlapping run. Reanalyse locally to refresh the review times. Calls saved against old times remain attached to them.

#### Results on the six development excerpts

The baseline is the version described immediately above. We used the same local detector outputs and the same approximate visual marks for both versions. The previously held-out 370–450 s excerpt was used to diagnose a split in this pass. All six excerpts now count as development footage from a single edited match.

| Replay measure | Baseline | Updated |
| --- | ---: | ---: |
| Visible time covered by one review per stretch | 195.20 / 247.00 s (79.0%) | 215.72 / 247.00 s (87.3%) |
| Stretches with any review | 23 / 24 | 23 / 24 |
| Stretches split between reviews | 3 | 0 |
| Reviews spanning more than one stretch | 0 | 0 |
| Reviews outside marked play | 1 | 1 |
| Intersection over union of at least 0.5 | 18 / 24 | 19 / 24 |
| Both boundaries within 1 s | 11 / 24 | 14 / 24 |
| Stop within 1 s | 15 / 24 | 16 / 24 |
| Mean absolute stop error on the 23 overlapping stretches | 1.61 s | 1.17 s |

The 346.8–364.4 s exchange previously had two reviews separated by 5.04 s. Its single review now covers 347.08–364.76 s. The 274.6–275.8 s camera change still has no review. Six exchanges end more than a second early, including the 102.0–111.8 s exchange that still stops at 106.20 s. One review starts 1.68 s before the 410.6 s mark, 0.32 s earlier than before.

The same 74 fitted paths, frame times and unpadded clips survived the comparison. Video markers follow the final review lead-in, so an intermediate ending loses its old set of markers when reviews join. The three other development recordings retained identical serialized replays. The separate archived pass over the same broadcast extended one review by 0.20 s. Neither version made a forced or unforced call on the six excerpts. The replay changes add no inference calls. The measurements used a desktop and cannot establish phone speed, 3D position error or cause of a lost point.

#### Simulated loss of shuttle observations

After freezing the changes, we reran the Kotlin coordinator with one artificial TrackNet outage per marked stretch. At 25 fps we cleared 8, 14 or 20 consecutive shuttle observations centred at 25%, 50% or 75% of each stretch. We kept the video clock, player poses and detector boxes intact. The unmodified control reproduced all review times in both builds.

Across the nine repeat conditions, mean coverage increased from 61.4% to 66.4%. Splits dropped from 58 to 45 across 216 repeated stretches, with zero merged windows in either version. The same exchanges appear in every condition. Testing another continuous match and independent coaching labels remains necessary.

[Coverage by excerpt](../output/Volleya-Continuity-Coverage.csv) · [Boundary errors](../output/Volleya-Continuity-Coverage-Details.csv) · [Review windows](../output/Volleya-Continuity-Coverage-Windows.csv) · [Simulated tracking loss](../output/Volleya-Continuity-Stress.csv)

### Recovering fast returns and late rally endings

Both mobile apps use the same Kotlin checks. A fast return can escape the usual speed filter for one frame. The new check needs at least 300 ms of measured motion on each side of the turn, two matching YOLO shuttle boxes on each leg and a reachable turn. This recovered the short exchange around 275 s. The detector now includes a 274.24–276.24 s clip. The visual marks cover 274.6–275.8 s.

After fitting flights and checking contacts, the replay can keep the source video running through a measured descent or slide. It looks for nearby motion, a plausible court location and at least 480 ms of visible rest. A new review, a broken source clock or an invalid camera transform stops the search. The search normally allows up to 3.1 s. For one high clear, the shuttle can disappear for up to 2.5 s and restart the search on reentry. Both observations must be in the top 5% of the source image. The rise and descent need compatible directions and detector support on each side. No positions are drawn across the gap.

Existing line, net and supported return evidence takes precedence. The new checks never establish the point winner or the cause of an error. Reanalyse with player tracking enabled to refresh saved reviews. Earlier manual calls stay tied to their original review times. The change reuses the existing detections with no extra inference or Astra calls.

#### Timing on the development match

The comparison uses the same 11,250 frames from six excerpts, with the preceding continuity changes already in the baseline. A reviewer marked visible play in one edited match at roughly 200 ms intervals. Every excerpt has now been used in development. Coverage counts the overlap with the best single review per stretch, including zero for a miss.

| Measure | Before | After |
| --- | ---: | ---: |
| Visible seconds covered | 215.72 / 247.00 (87.3%) | 230.60 / 247.00 (93.4%) |
| Stretches with any overlap | 23 / 24 | 24 / 24 |
| Intersection over union of at least 0.5 | 19 / 24 | 23 / 24 |
| Both boundaries within 1 s | 14 / 24 | 18 / 24 |
| Stop within 1 s | 16 / 24 | 22 / 24 |
| Mean absolute stop error on overlapping stretches | 1.17 s | 0.60 s |
| Split stretches or merged reviews | 0 | 0 |
| Reviews outside marked play | 1 | 1 |

Five of the six early stops moved within one second of the visual marks. The high clear now ends at 112.08 s, up from 106.20 s, against a mark of 111.8 s. The 123.6–130.2 s exchange remains incomplete at 125.40–127.32 s. Several observations are missing before an abrupt jump without detector agreement. One other review runs 1.20 s late, and an extra 0.52 s review remains at the start.

All 74 fitted flights, 42 contacts, four video contact windows and source timestamps stayed identical. Three other development recordings and a separate archived pass over the broadcast produced byte-identical replay data. No pressure decisions were made on the six excerpts. The desktop results measure timing only. They do not establish 3D position accuracy, forced or unforced error accuracy, or runtime on a physical phone.

#### Which shuttle detections matter

We removed each shuttle input in turn and reran the shared Kotlin coordinator. The player poses, timestamps, court marks and camera data were held fixed. These are results for the updated build on the same edited match.

| Shuttle input retained | Visible time covered | Stops within 1 s | Fitted 3D flights | Racket contacts |
| --- | ---: | ---: | ---: | ---: |
| TrackNet and YOLO | 93.4% | 22 / 24 | 74 | 42 |
| TrackNet only | 84.9% | 15 / 24 | 74 | 42 |
| YOLO shuttle boxes only | 78.1% | 8 / 24 | 1 | 0 |
| Neither | 0% | 0 / 24 | 0 | 0 |

TrackNet supplied the observations needed for most of the 3D fits here. YOLO helped validate fast movements and endings. The YOLO-only run merged three review windows across multiple stretches, so coverage alone overstates its usefulness. No timing gain from the new checks survived when either input was removed. Keep both local shuttle inputs enabled. Removing saved detections does not measure the energy or latency of running a model on a phone.

[Results for both builds with each input combination](../output/Volleya-Endings-Inputs.csv)

#### Checks with missing observations and uneven timestamps

Repeating the nine artificial TrackNet outages described above raised mean coverage from 66.4% to 68.9%. Stops within one second rose from 111 to 133 across the same 216 repeated stretches. Both versions had 45 splits, 11 reviews outside marked play and zero merges. In the hardest condition, removing 20 frames in the middle, coverage stayed at 56.3%.

We also simulated a high clear at 24, 25, 30 and 60 fps with uneven timestamps, three resolutions from 960 × 540 to 1920 × 1080, and a fixed or panning camera. All 24 valid examples ended within 34 ms of the simulated stop. The 96 controls kept the original ending when reentry was too far sideways or low, detector support was missing on the rise, or the players stayed still. These checks use synthetic observations.

[Coverage by excerpt](../output/Volleya-Endings-Coverage.csv) · [Boundary errors](../output/Volleya-Endings-Coverage-Details.csv) · [All review windows](../output/Volleya-Endings-Coverage-Windows.csv) · [Tracking losses](../output/Volleya-Endings-Stress.csv) · [Frame rates](../output/Volleya-Endings-Frame-Rates.csv)

### Court analytics on Android and iOS

Heatmap, Base and Drills use the same Kotlin `CourtAnalysis`. A fresh local run saves a run ID, detector bounds, playback bounds and camera gaps alongside the replay reviews and original frame timestamps in the track. Exporting a clip is optional. Playback keeps its extra footage and coach notes keep their existing keys. New device runs with valid timing ignore the separate clip index, including when the new run finds no rallies. Older tracks can still use the saved clips. A track without a usable presentation clock uses nominal fps. Cloud analysis keeps its own rally list.

An exchange with at least a second of measured action can refine a detector interval when it matches that interval alone and covers at least half of it. Ambiguous matches retain the padded timing and get a confidence warning. Isolated supported exchanges outside the clips receive new IDs after the original IDs. As a result the numbers can appear out of order in time. Use the replay for exchanges that lack enough evidence for movement summaries.

- **Heatmap** uses the same colour maximum for both players in the selected scope. Zone percentages describe mapped time. Optional estimates fill only short gaps between plausible observations on the same half, at most 240 ms apart and within 8 m/s. Rally views also require a common rally. A camera loss excludes the position from measurements. A confirmed change of ends keeps the measured frame but stops interpolation across the switch. The blur reflects at the outer grid edges to preserve total time. Each match snapshot reuses the two grids for each requested scope and estimate setting.
- **Coverage** counts observed frames. A recording can be missing seconds between two available frames. The app also warns if observations account for less than half of known elapsed time. Frame time includes the last selected frame. When the recording length is known, padding beyond the last frame adds no missing time. Older whole-match tracks without a clock use frames with a pose as the denominator.
- **Base** shows a coordinate-wise median of measured positions, with at least one second of observations per rally. Overlaps count once toward the overall median. Hollow dots flag uncertain timing, a switch inside a window, coverage below half by frames or elapsed time, or missing support in the first or last third. With source timestamps, the thirds follow elapsed time. Use the rally menu to isolate a dot in a crowded cluster.
- **Movement** measures path length every 250 ms on the source clock. Each continuous run that reaches 250 ms includes its last partial step. Peak speed measures displacement across exactly 500 ms. The calculation checks windows starting or ending at each observation and interpolates the other endpoint within its tracked segment. Both measures restart after a camera loss, a change of ends or a rejected tracking jump.
- **Receiving and recovery** links open the replay at the hit. A receiving position requires five nearby observations centred on estimated opponent contact. A recovery starts with a hit more than 0.75 m from the median of supported positions. Time to return is measured to the first entry within that radius sustained for 0.12 s. A new hit, a tracking gap, the end of play or a three-second limit ends the search. Reported recoveries are completed examples. They cannot measure the proportion of unsuccessful returns or identify the cause of a lost point.
- **Drills** use only well-supported rallies. Missing or rejected intervals still count toward the coverage requirement. The typical marker and the recovery target use the same median from reliable rallies. Hollow dots stay visible for review. Positions within 20 cm of centre count as neutral. This band is provisional and needs validation against independent human labels. Advice assumes one player per end. Doubles and mixed doubles retain the general drill library. Link a profile to see personal progress or choose **All players** for the account history. The app flags cached history because it may omit older sessions.
- **Change ends** in Base marks or undoes a switch before a selected rally. Mark every switch. The app saves the selected times for the account, recording and analysis source. Statistics rotate into the player's starting orientation. Replay keeps the camera orientation and resolves the names and racket hands at the corresponding time. These changes are manual and require both tracks.

#### Correcting play times

In **Analysis → Heatmap → Review play times and calls**, choose a rally or **Add missed play**. Use seconds on the source recording. Before applying a change, check how much observed time each player gains or loses. The preview excludes interpolated positions and camera gaps. Keep intervals inside the recording, clear of neighbouring rallies and on one side of each change of ends.

The app saves edits separately for each account, video and analysis source on the current device. A time edit affects rally-only maps, Base and Drills. Playback clips, whole-match maps, replay reviews and notes keep their original times. Use **Restore original times** to undo a boundary edit or **Remove added play** to undo an addition. If reanalysis changes a rally's original bounds, the app leaves its old override unapplied.

The [timing and tracking regression checks](../tools/corpus/README.md#timing-and-tracking-regression-checks) compare the current source-clock run with the earlier measurements below. They include missed play and camera outages.

#### Movement and heatmap checks

The [before-and-after comparison](../output/Volleya-Court-Analytics-Check.csv) covers both players in seven desktop recordings and two mobile runs of the club recording. It uses each run's original detections. The three club runs have different fitted flights and rally windows. Compare each row with its own earlier values.

For each player, the last two columns report the largest absolute difference between the seconds in the smoothed grid and the observed plus estimated seconds. The check covers rally-only and whole-match maps, each with gap estimates on and off. Of 72 grids, 36 previously differed by more than 1 ms, with a maximum of 0.125 s. All 72 updated grids agree within 0.000001 s. Shot and rally counts and the locations of the overall bases stayed the same. Changes to measured path and peak speed reflect the revised time sampling. Physical speed accuracy still needs independent position measurements.

To separate differences in tracking from differences in rally timing, I also measured the same 154 frames of Club rally on both saved mobile tracks. The window uses zero-based frames 287 through 440, the excerpt in the offline replay.

| Player | Android path | iOS path | Android peak | iOS peak | Distance between base estimates |
| --- | ---: | ---: | ---: | ---: | ---: |
| Near | 8.94 m | 8.99 m | 3.902 m/s | 3.924 m/s | 1.62 cm |
| Far | 14.22 m | 14.58 m | 4.953 m/s | 4.938 m/s | 0.48 cm |

These figures measure agreement on one excerpt. The original Android run identified two exchanges and the iOS run identified one. See the [opening review check](#opening-review-check) for the updated full-recording comparison.

#### Recorded excerpt check

Running the shared coordinator from saved detections on ten inputs produced the same replay data after removing the added timing metadata. The six development excerpts with rough visual timing marks cover 450 s from one edited match. The timings below use the union of intervals before checking for a player.

| Intervals | Marked stretches touched | Visible play retained out of 247 s | Seconds outside marks |
| --- | ---: | ---: | ---: |
| Saved playback clips | 21/24 | 222.10 s (89.9%) | 89.20 |
| New analytics | 23/24 | 227.44 s (92.1%) | 13.48 |
| Full replay | 24/24 | 230.60 s (93.4%) | 14.00 |

Stretch 13 is available for video review but lacked measured action for analytics. Across the six excerpts, 239.16 s were observed for the near player and 139.08 s for the far player. With estimates on, the far player had 32.52 s estimated and 70.24 s unknown. The code found 13 near and 11 far receiving moments, with nine near and one far completed recovery. These are counts on saved tracks. The timing comparison does not establish player-position accuracy on unseen matches.

[Intervals by clip](../output/Volleya-Court-Intervals.csv) · [Time, coverage and supported examples](../output/Volleya-Court-Implemented.csv) · [Earlier comparison and visual marks](../output/Volleya-Court-Analytics.md)

A separate [handheld comparison](../output/Volleya-Court-Handheld.csv) used all 2,182 frames of IMG_5892. The archived detections repeat the opening timestamp. In this case the app saves the current run's detector bounds and frame count, labels timing as estimated from fps, and keeps frame indexing relative to the first source frame. It withholds frame-exact contacts and flights. This archive had no detected rallies, so only whole-recording position was evaluated.

With short-gap estimates enabled, the near player's front, middle and rear shares were 21.1%, 58.0% and 20.9% on the saved pose detections. The same calculation on the supplied per-frame ORB reference track gave 20.4%, 56.5% and 23.0%. The largest difference was 2.11 percentage points using unrounded data. Both tracks use computer vision. This measures consistency with another pipeline, with no independent ground truth for foot positions.

The following iPhone simulator captures show the native panels with the first 80 seconds of the development recording.

[Near heatmap](../output/Volleya-Heatmap-Near.png) · [Far heatmap](../output/Volleya-Heatmap-Far.png) · [Base overview](../output/Volleya-Base-Overview.png) · [Recovery details](../output/Volleya-Base-Detail.png)

#### Far-player recovery and ground support

The first six-excerpt benchmark above used full-frame pose detections. Android and iOS already zoom in on the far court when the full-frame pass misses a player. To check this path, the desktop evaluation ran the existing on-device YOLO26n-pose graph on the original recording at the exact rectangles requested by Kotlin. All 11,250 frames went through the recovery decision. There were 6,144 missing-frame crops and 92 calibration checks. The test used the local ONNX CPU runtime and OpenCV decoding. A phone decoder can return different pixels.

**Effect of the existing recovery pass.** With the original 23 analysis intervals fixed, cropping recovered 2,503 of 2,569 missing far-player positions. Far-player time changed from 139.08 s observed, 32.52 s estimated and 70.24 s unknown to 239.20 s observed, 1.24 s estimated and 1.40 s unknown. The old 70.24 s figure describes the full-frame input. Measuring the effect of the new code requires the same recovered detections on both runs.

**New checks in shared Kotlin**

- When two fitted reviews in one detector interval end and begin on consecutive source frames, check the two players and six tracked shuttle positions. Join only when the shuttle motion agrees across the boundary and both players stay on their respective halves within a plausible step. A missing shuttle, a camera break or a separate detector interval prevents this join.
- A short cutaway at the start of a review can move a player by several metres in a fraction of a second. Reject that opening only after sustained implausible movement followed by both players disappearing and reappearing elsewhere. Keep the source video and review available and preserve the original switch key. The whole-match map leaves the rejected time unknown.
- A far-side ankle midpoint can briefly project behind the baseline while a player is in the air. A sufficiently rapid reversal with continuous surrounding positions and a plausible path between them can invalidate the interior floor positions. The original poses stay intact. The heatmap may estimate the short gap, and disabling estimates leaves that time unknown. Base, speed and contact observations exclude those positions. This check makes no jump or stroke classification.
- Movement calculations break a path when the next measured position exceeds the existing 8 m/s limit plus 45 cm for changes in stance and tracking noise.

**Effect of the new checks on the same recovered inputs**

| Six excerpts from one edited recording | Previous | Updated |
| --- | ---: | ---: |
| Marked stretches touched | 23/24 | 23/24 |
| Time inside 247 s of rough play marks | 227.24 s | 226.84 s |
| Time outside the marks | 17.92 s | 11.96 s |
| Selected time inside the marks | 92.7% | 95.0% |
| Far-player observed / estimated / unknown | 241.64 / 1.20 / 3.24 s | 237.16 / 1.80 / 0.76 s |
| Far-player bases meeting confidence checks | 22/23 | 23/23 |

The updated intervals retain 91.8% of visually marked play. Removing the fallback to a padded clip lost 0.40 s of marked play and removed 4.36 s outside the marks. The cutaway check removed a further 1.60 s outside the marks. The remaining unknown time is excluded from zone percentages. Improved timing can decrease observed seconds by excluding non-play. The measured frames include both endpoint frames, while the timing comparison uses continuous intervals.

Three short far-side reversals were excluded from the measured positions in the six excerpts. The largest frame-to-frame movements in these sequences changed from 0.90, 1.15 and 0.90 m to 0.19, 0.14 and 0.32 m. This measures smoothness. The estimated player locations during the jumps have no independent labels. The 128 accepted flight paths stayed identical. The review count changed only in the third excerpt, where one 40 ms split disappeared.

The [drill comparison](../output/Volleya-Court-Mobile-Advice.csv) uses unknown racket hands and evaluates the excerpts separately. One finding changed across 20 player and source combinations. The opening far-player spread moved from 0.861 m to 0.840 m, just under the 0.85 m threshold, removing the inconsistent-base suggestion. No coach labelled which recommendation was better.

Separate reference tracks from a larger pose model showed unchanged overall replay agreement within 0.5 m in the arena (1,577/1,712) and club (374/407) clips. Missing predictions count as misses. Neither those model comparisons nor the manual timing marks establish absolute foot-position accuracy on unseen matches. The new checks add no inference pass or external request.

[Fixed and recomputed time comparisons](../output/Volleya-Court-Recovery.csv) · [Rally intervals](../output/Volleya-Court-Mobile-Intervals.csv) · [Analytics per player](../output/Volleya-Court-Mobile-Metrics.csv) · [Replay movement](../output/Volleya-Court-Mobile-Motion.csv)

### Mobile comparison on the club recording

The Pixel 9a emulator and iPhone simulator each processed the original 603-frame HEVC recording. Maximum source timestamp disagreement was under 1 µs. The Android hardware decoder stalled before its first frame. The app retried with the system software decoder, then reused that decoder for the far-court pass. Both passes returned all frames in order on the same clock. A stall after any delivered frame still stops the run to prevent duplicate data.

| Comparison over the whole recording | Near player | Far player |
| --- | ---: | ---: |
| Both mobile runs have a position / either has a position | 589 / 590 | 496 / 497 |
| Median distance between mobile positions | 0.24 cm | 2.31 cm |
| 95th percentile distance between mobile positions | 1.99 cm | 6.31 cm |
| Android within 50 cm / all reference frames | 588 / 602 | 369 / 407 |
| iOS within 50 cm / all reference frames | 589 / 602 | 369 / 407 |

Distances compare saved samples before display interpolation. Missing positions stay in the reference denominators. The reference comes from another pose detector. Agreement does not establish absolute accuracy, flight height or fault type. Simulator runtimes do not predict phone performance.

Originally Android found two exchanges inside one padded clip. iOS found one. The first split reduced the Android rally heatmap from all 20.16 s to 11.24 s across the two candidates, including the last frame of each. The iOS selection remained 9.64 s. The ten previous development excerpts retained all their original analysis intervals.

For a local clip with multiple candidate exchanges, split the analytics window only when the exchanges have exclusive detector support, cover at least half the detector interval together, and remain separated after normal clip padding. Each exchange must contain a complete fitted flight. Any measured flight outside the selected exchanges in that clip vetoes the split. Display-only recoveries cannot justify a split. The original clip stays available, and an existing change of ends follows its first exchange.

#### Opening review check

Frame inspection of the club recording shows a likely shuttle handoff before the serve. The far player sends the shuttle from beyond the back line. The near player stays in place, lifts it a short distance and waits several seconds before starting play. Counting that pass as a rally also gave each player an extra base estimate.

The shared Kotlin code checks for this pattern only at the start of a recording. It requires a supported sender and receiver, a measured pickup in the video, a clear pause, a later exchange with a return and at least two measured flights, and separate resolved windows for both candidates. A camera break, missing evidence, a confirmed racket contact in the opening, or a possible fault keeps the candidate in review. So does a last shot after the pass: the receiver played it into the net or to the floor, which is how a point ends. The original flight and video remain seekable. Whole-match maps, cloud windows and clip identifiers remain intact. An existing change of ends on the first retained rally can still be undone.

In the same clip, Android lost three observations during a fast rising serve. When the observed steps on both sides of a short gap follow the same rising line and slow consistently, the review includes the launch. This timing check alone adds no position, contact, height or outcome. The separate playback recovery described above can display an estimated path.

| Input to shared Kotlin | Reviews before → after | Retained review in seconds | Time in rally heatmap |
| --- | ---: | ---: | ---: |
| Android saved replay | 2 → 1 | 7.458–16.295 | 8.87 s |
| Android local detections | 2 → 1 | 6.692–16.295 | 9.64 s |
| iOS saved replay and local detections | 1 → 1 | 6.692–16.295 | 9.64 s |

The heatmap includes the last source frame. Saved replays contain only selected video observations, so recovering the earlier Android start requires the original detections. The fresh mobile windows include preparation before the visible launch around 7.225 s. The near player was observed for 9.54 s on both runs, the far player for 8.40 s on Android and 8.37 s on iOS. The four stored flights in each original recording differed in timing. Both CSV exports leave the fault, actor and pressure fields empty.

The six comparison excerpts retained their reviews, windows, tracks, bases and heatmaps. The [per-player comparison](../output/Volleya-Opening-Review-Check.csv) reports the window duration including the final frame, observed time without gap estimates, reliable base counts and overall base coordinates. Whole-match comparisons include grids with and without estimates. This is agreement on one development recording with a regression check on six excerpts. The check cannot establish general segmentation accuracy or the cause of a lost point. Use the [local replay procedure](../tools/corpus/README.md#recheck-the-shared-review-logic-without-rerunning-the-models) to repeat the comparison.

#### Masked shuttle checks

The [gap check](../output/Volleya-Lift-Gap-Check.csv) hides the interior of every 120–180 ms interval with uninterrupted visible, camera-stabilized shuttle observations from three frames before the left endpoint through two frames after the right. These 8,750 overlapping trials come from the six comparison excerpts. They are not independent rallies.

The continuity check accepted 2,381 gaps, up from 2,296. For all 85 additions the hidden observations moved forward along the line between the endpoints. The maximum perpendicular distance per gap had a median of 0.95 px and a worst value of 3.42 px at 1920 px width. This tests consistency with withheld detections. A real shuttle can deviate from a straight line.

Three further trials per gap shifted the last three observations horizontally by 80 px in either direction at the same normalized width or reversed their motion around the right endpoint. Both versions accepted the same 44 of 26,250 altered cases. The new rule introduced no additional joins on these perturbations. Some altered paths can still look plausible.

#### Android memory

TrackNet now reads each heatmap directly from the eight-frame output and reuses two flood-fill arrays throughout the recording. This removes three 512 × 288 arrays per frame, about 1.69 MiB of allocations per frame before accounting for the two reused buffers.

For Android devices flagged as low RAM or reporting at most 3 GiB of physical memory, the pipeline disables the ONNX Runtime CPU memory arena and memory-pattern reuse for the three sessions. The execution provider, model weights, input resolution, sampling rate and far-player pass stay the same. Other Android devices keep the standard CPU settings. The memory cutoff is an engineering choice based on emulator measurements. Physical devices still need sustained tests with longer recordings.

An experimental XNNPACK run on the 2 GiB Pixel emulator finished the clip with a smaller memory footprint. However, the shuttle visibility flag changed on 69 of 603 frames compared with CPU inference. It produced an extra review even though the timestamps, pose detections and camera data matched. The app keeps the CPU provider for local analysis.

On the 2 GiB emulator Android terminated both the original run and a trial with only the CPU arena disabled. With both memory options disabled and the reusable buffers in place, the 603-frame run finished. Its raw file matched the standard 5 GiB CPU run byte for byte, including the 413 visible shuttle detections. The recorded peak resident memory through the first pass was about 930 MiB. The 2 GiB test took 474 s versus 421 s for the standard run. These timings include different emulator memory conditions. They do not isolate the cost of either option. The final two rows of the comparison CSV use the standard Android run as the baseline for the 2 GiB run.

#### Mobile shuttle continuity

The [flight comparison](../output/Volleya-Flight-Continuity-Check.csv) reprocesses the same raw detections with the shared Kotlin solver before and after these changes. The mobile inputs came from the Pixel emulator and iPhone simulator. No new inference ran for this comparison. The preview uses source frames 201–489 of the club recording (zero-based, inclusive). This interval includes the serve and excludes the opening handoff. Flight time sums the duration of each accepted path, including any short interruptions within it.

| Club excerpt | Flights before | Direct fits now | Recovered now | Flight time before | Flight time now |
| --- | ---: | ---: | ---: | ---: | ---: |
| Android | 3 | 4 | 2 | 3.335 s | 6.235 s |
| iOS | 4 | 5 | 1 | 4.435 s | 6.202 s |
| Desktop | 5 | 5 | 0 | 5.102 s | 5.102 s |

The main solver now rejects a pair of large sideways jumps when three measured positions on each side continue along the same line and direction within 120 ms. This restored the 10.393–11.327 s flight and supported a contact at 10.393 s in both mobile runs. Separate playback estimates restored the Android opening lift and the 9.560–10.393 s approach on both platforms. Those estimates add no contacts, clearance readings or scoring decisions. Older saved replays benefit from smoother contacts. Restoring missing flights requires processing the original detections again.

On frames 291–295 the mobile tracker switched to a shuttle on the neighbouring court. The desktop detections stayed on the near court and were withheld from the mobile calculations. After projecting the recovered 3D paths into the stabilised 1080p image, the median distance from those five desktop pixels was 2.20 px on Android and 2.58 px on iOS. The largest differences were 5.45 and 5.80 px respectively. The comparison measures agreement on a development example. It cannot establish true shuttle height, general tracking accuracy or who won the point.

During playback, the renderer eases a correction over at most 120 ms on either side of a supported racket contact. Both adjacent fits must contribute to the same hit and have endpoints within 45 cm of each other. The correction preserves the sharp change in direction. The recorded measurements remain intact. The renderer reuses the path for the trail when scrubbing or animating between frames.

Across the three club runs and six other captures, 43 eligible transitions had a median endpoint separation of 11.31 cm and a maximum of 23.59 cm before alignment. All 43 met within 0.001 mm after alignment. The check extrapolated the last linear interval from samples 4 ms and 2 ms before contact and compared it with the outgoing position at contact. Nineteen transitions without confirmed contacts retained their original separations. Review windows, near and far tracks, heatmap grids with and without estimates, observed times, coverage and base summaries matched the baseline in all nine runs.

### Independent labels

Use the [blinded review instructions](../tools/corpus/README.md#blinded-singles-review) to export the mobile pipeline's frozen predictions, compare two coach files and score the independently resolved labels. The audit retains unpaired rallies and flags disagreements for review.

Open `tools/corpus/coach_review.html` in a browser with a silent `arena.mp4` beside it or choose a local video. Have each reviewer label a fresh copy with the same match and player IDs and a distinct coach ID. The page hides all predictions and exports the rally pilot's CSV schema. Its rows live in the open tab until exported. The current development recordings lack independently adjudicated point ends and forced versus unforced labels. Use an unseen match and two coaches before drawing conclusions about those metrics.
