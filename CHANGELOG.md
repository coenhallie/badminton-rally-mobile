# Changelog

All notable changes to the Rally mobile app are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

The mobile app is versioned independently from the web app.

## [Unreleased]

### Added
- **Every drill in 3D.** All 61 drills are now shown by a 3D player on a real
  court or gym floor, with the racket, bands and weights the drill needs and a
  shuttle that flies the way a shuttle does. The library shows each drill as a
  large picture of its key moment. Tap one and the player fills the top of the
  screen: drag to walk around, pinch to come closer, pick a side, slow it down
  or step from position to position while the written steps light up along with
  the movement. The same player stays on screen during a guided session, works
  when you work and rests when you rest. Left-handers see a left-hander.
- **Stop an analysis on the phone.** The list behind the progress ring now names
  the video being worked on and has a Stop button. Android asks for permission to
  show notifications the first time an analysis starts on the phone, so it can
  tell you when one is waiting for you.
- **Rallies the clips missed.** An analysis on the phone cut its clips before it
  worked out the 3D replay, so a short rally, or one where the shuttle was often
  lost, could be in the replay and have no clip. The replay's own shots now add
  those rallies. No clip that was already found moves.
- **The last shot of a rally.** The 3D replay stopped at the last shot that came
  back. It can now also draw the one that ends the rally, down to the floor or
  into the net. It only does so when the picture shows that the shuttle was hit
  and came down, so most rallies still end one shot early.
- **A warning before an analysis that would disappoint.** A video smaller than
  720 pixels on its short side says so on the step where you choose what to
  analyze, because players and the shuttle are easily missed at that size. When
  the points do not fit a court, or the analysis could not use them, the marking
  screen says so and names the one that looks furthest off. A court filmed from
  right beside the net gets a note of its own. These are notes: you can always
  go on.
- **Labels and notes without a score.** At 0-0, or in a match nobody is
  scoring, tapping a label on the board logs a moment: the label and the time.
  Note writes a longer one, with as many labels as it needs. "Moment added"
  in the bar at the top offers Undo, and "Remove last moment" in the menu takes
  one back later. Moments are listed with the rallies on the match page, counted
  in the tally and included when the match is shared. A board reopened on a
  match already being scored now points at its last rally, so its labels work
  straight away.
- **The heatmap shows play, not the breaks.** It is now drawn from the rallies
  alone, so walking to fetch the shuttle, the towel and the wait before a serve
  no longer count as where a player plays. "Whole match" under Near and Far
  brings the old map back. The minutes and the share of frames under the court
  follow the choice. A match whose rally times were not kept shows the whole
  match, as before.
- **Both players, not just the near one.** A cloud analysis now finds the
  player at the far end of the court too, and the heatmap, base position and
  skeleton each have a Near and a Far view. The cloud looks closer at a player
  who is small in the frame, which found the far player in a club-hall match
  where he was missed in every frame before, and places him about twice as
  precisely on the others. A video has to be analysed again to benefit.
- **The court is found automatically.** When court mapping opens, the app looks
  for the court's painted lines and places all twelve points itself, then draws
  the court's lines over the frame so a wrong fit is easy to spot. Tap a point to
  select it and tap again where it should go; Undo takes back the last change.
  If the court cannot be found, tap the four corners and the other eight are
  placed and lined up with the lines. "Find court" runs the search again at any
  time. Placing the court this way puts the player within a few centimetres,
  where marking by thumb was often ten or more off.
- **Handheld recordings map onto the court.** A phone that pans or tilts while
  filming no longer moves the heatmap: the analysis follows the camera from the
  frame the court was marked on, on the phone and in the cloud. A video has to
  be analysed again to benefit.
- **Sort the match list** by newest, oldest, most rallies or most notes, from a
  button next to the filters. Notes made on the phone count too.
- **Set the score in one go.** "Edit score" on the scoring board, where Undo
  was, opens both scores side by side: type a number, or use - and + for a
  one-point fix, and choose who serves next. A line under the numbers says what
  saving will do before it is done. Raising a score adds the rallies that went
  unscored and lowering one takes back that side's latest rallies, so the
  rallies still line up with the clips of the video. Undo last rally is in the
  board's menu.
- **iPhone can analyze a match on the phone.** Everything the Android app has
  done on device since the summer now runs on iOS too: the video is decoded
  once, three models run on each frame, the rallies are cut into their own
  clips, and where the near player stood is drawn on a court. Court mapping ends
  in the same two choices Android offers - analyze in the cloud, or on this
  phone - with the same list of what a run should produce and what it will cost
  in time. An analysed match carries the availability dot on the Analytics list
  and opens its heatmap on a tap.

  One thing works differently, and the app says so where it matters: an
  on-device run needs Volleya open and the phone unlocked. iOS has no equivalent
  of the Android foreground service, so a run stops making progress when you
  leave and says so on its row, rather than pretending to continue in the
  background. Come back and it carries on from where it was - unless the phone
  reclaimed the memory in the meantime, which for a long video it may, and then
  the analysis has to be started again.
- Pinch to zoom on every video player, up to five times, and drag to pan once
  zoomed. Double-tap zooms in on the spot, double-tap again zooms out. The
  skeleton scales with the frame, so a joint can be checked up close.
- **iPhone can watch the rallies an on-device analysis cut.** The match's menu
  in the drawer now offers "Clips on this phone", which lists each rally with
  the seconds it was cut between and plays it on a tap, looping so a boundary
  can be judged more than once. Until now those clips were on the phone with
  nothing in the app that could open them. The same menu also reaches the
  player heatmap directly, as the Android one does.
- **The iPhone app says what it is working on, from every screen.** A progress
  ring in the bar while an analysis runs - in the cloud or on the phone - with
  the percentage inside it; tap it for what each run is actually doing, since
  copying a video, building a background image and running the models all look
  the same to a ring. It carries a mark when something has failed while you were
  elsewhere, and it is simply absent when nothing is running.
- **What an on-device run produced now waits for you on Home.** A card with the
  rallies it found, the clips it cut, how many frames the shuttle was visible in
  and how long it took - the numbers worth holding a cloud run of the same video
  against - with a way through to the clips and the heatmap, and a Dismiss.

- **iPhone shows where the player played from, rally by rally.** An analysed
  match with its rally clips kept now offers a Base tab beside the heatmap: the
  median position of each rally on the same court the heatmap draws, numbered,
  with a ring for the whole match, and each one said in words against the two
  lines a near player plays around - "1.17 m behind the service line, 0.15 m left
  of centre", with the share of the rally's frames the number rests on. The
  median is the most trustworthy number the stored track supports: two pose
  models put a rally's median within a centimetre or two of each other. This is
  the last of the three panels Android has.

- **iPhone can watch the skeleton over the video it was measured on.** An
  analysed match with skeleton playback kept now offers a Skeleton tab beside
  its heatmap: the joints drawn on each frame, the transport under them, and a
  strip of everything that frame measures - stance, distance behind the service
  line, both elbows, both arms, both knees, the lean and the shoulder and hip
  tilts. Tapping a measurement draws the angle it came from on the figure and
  plots it over the two seconds either side of the frame, and tapping the plot
  seeks. Say which arm holds the racket and the other arm's tiles go away; the
  choice is remembered per match. A file whose court marks are missing or do
  not fit says which, because the two need different fixes.

### Fixed
- **An analysis the app cannot read no longer blames your connection.** When a
  match was analyzed for a newer version of the app, it now says to update.
- **iPhone no longer deletes a recording of more than 10 GB.** A long recording
  was thrown away before it was saved to Photos, because the app only took
  videos up to 10 GB. So was one that finished while another was still being
  saved. Every recording is now kept, whatever its size, and can be analyzed on
  the phone. The cloud still takes videos up to 10 GB.
- **iPhone no longer deletes an account's videos when its list cannot be read.**
  If the saved list of videos was damaged or could not be opened when the app
  started, the app took it for an empty list and cleaned up every video as left
  over. It now deletes nothing unless it can read which videos belong, and an
  entry it cannot read is kept along with its video.
- **An analysis on the phone is no longer lost without a word.** The slow part
  is saved as soon as it is done, so a run that is cut short after that goes on
  from there: choose Retry with the same points and the same choices. A run that
  ended because the app was closed, or because the phone ran out of memory, now
  says so on the match. Android gives an app six hours of work in the background;
  after that the analysis waits and a notification asks you to open the app,
  where before it was simply gone. A run that is cut short before the slow part
  is done still starts over.
- **A note that could not be saved is still there.** When adding a note to a clip
  failed, the sheet closed and the text was gone. It now stays open with your
  text and label, and says what went wrong.
- **A half-typed note on the board survives leaving the app.** It was lost when
  the phone closed the app in the background. On iPhone, scoring the next rally
  with a note still open also put that note on the wrong rally.
- **Players stand where their shoes are.** Positions were read from the ankles as
  if those touched the floor, which put a player too far from the camera: by a
  quarter of a metre in a high broadcast view and close to a metre for the far
  player in a video from a low phone. Heatmap, base position, skeleton and 3D
  replay now all use the spot under the ankles. A video has to be analysed again
  to benefit; the skeleton's distances change at once.
- **A match scored without a signal stays.** An hour without a signal is enough
  for the sign-in to need a refresh, and the app then lost track of whose phone
  it was. The match list was empty, a match being scored vanished from the board
  with every point after that, and a new match was gone as soon as the signal
  came back or the app was restarted. On Android, unlocking the phone after an
  hour could also close the board for the sign-in screen. Your matches,
  recordings, players and labels now stay where they are. What you scored syncs
  the next time you open or refresh the match list with a signal. Deleting a
  match without a signal also really deletes it.
- **An interrupted upload no longer damages the video.** On Android, leaving the
  app for a moment during an upload could leave a piece out of the copy on the
  server, while the upload still said it was done. It now goes on from what the
  server has. The recording on your phone was never affected.
- **A cloud analysis is followed through a locked phone.** On Android, locking the
  phone for a few minutes could leave a match on "Processing in the cloud" until
  the app was restarted.
- **Each side keeps its own player.** When the near player walked up to the
  net and her feet crossed it, the far side's heatmap could take her for the
  far player for a moment. Each side now follows its player through the video
  rather than taking whoever is most clearly seen in each frame.
- **The far player's base position reads from his own side.** It was measured
  from the near player's service line and the camera's left and right, so a
  far player at the back of his court read as several metres "in front of the
  service line". It now reads from his own service line, left and right his own.
- **Court mapping on iPhone placed every mark in the wrong place, and the near
  half of the court could not be marked at all.** A tap landed roughly 60% of the
  frame's height below your finger, and anything below about the service line was
  ignored without a mark appearing. Every analysis run on an iPhone before this
  was measured against a court that was not the one on screen; a match already
  analysed has to be mapped again to correct it. Android was never affected.
- A match's menu no longer hides its clips and its heatmap while the match is
  mid-upload. The menu was shown only when "Edit details" or "Remove from app"
  applied, so a row that could do neither offered no way back to what its
  analysis produced. Both phones.
- Deleting a match now also deletes what analysing it produced. The cut clips
  alone run to tens of megabytes per match, and until now they stayed on the
  phone for the life of the install with nothing left in the app that could
  reach them.
- **Court mapping opens on the marks the video was analysed with last time.**
  They were saved before every run and read back by nothing, so a second run
  over the same video - in the cloud after one on the phone, at a different set
  of metrics, or after a failure - meant placing all twelve points again by
  hand, on landmarks only as repeatable as the hand placing them. The points
  are still Undo-able and Clear-able from there, so re-marking is a choice
  rather than the only option. Both phones.
- The court legend's Center-Near marker is visible in the light theme. It is
  drawn in desktop's own white, on a white page, which left one of the twelve
  landmarks as blank space; every marker now carries a ring. Both phones.
- The rally numbers on the Base panel no longer fall inside the whole-match
  ring. A rally whose base sat within a ring's width of the overall marker had
  its number drawn inside a ring centred on a different point, which reads as
  that ring's label. Both phones.
- **The "what is running" sheet no longer opens itself.** Leaving it open when
  the last analysis finished left the app holding the intent to show it, so the
  next run - minutes or days later - presented it unasked over whatever screen
  you were on. Both phones.
- **iPhone: the Analytics list, an analysis and the clips list drew their
  content through the navigation title.** A page long enough to scroll ran
  under a transparent bar; the Base panel's rally list is the first page long
  enough for it to show. The labels screen keeps the system's own bar.
- iPhone: a drag on a metric graph that turned into a page scroll left
  scrubbing dead for the rest of the visit to that screen. The graph decided
  once per gesture whether a drag was a scrub, and a gesture the scroller took
  over never told it the drag was over.
- iPhone: opening an analysis, opening the clips list, and the Analytics and
  drawer lists learning what earlier runs left on disk no longer block the main
  thread. Each of those reads a track of a megabyte or so, a clips sidecar and
  a file per clip, and all of it ran where the screen is drawn - which is what
  the underlying reads were made thread-safe for in the first place.
- The court mapping screen now says when the marks on it came from the video's
  last analysis, and that Clear starts over. Twelve dots that appear on opening
  otherwise read as work you just did - and where those marks are wrong, which
  every court marked on an iPhone before this release is, nothing said that
  clearing them was the way out. Both phones.
- Android: opening the Heatmap or Base tab no longer freezes the screen while it
  reads. Parsing the stored track and measuring a rally's median position both
  ran where the frame is drawn, so the tab arrived frozen for as long as that
  took, on a long match noticeably. Both now run off that thread, with the panel
  blank for the frame or two in between rather than flashing a message about a
  run it has not looked for yet.
- iPhone: an analysis screen and the two lists that show run progress no longer
  redraw themselves - and re-measure the panel behind them - on every frame of
  every run in flight. Asking whether one run had finished subscribed the whole
  screen to every progress report of all of them.
- iPhone: the court mapping screen drew through its own title bar, which was
  worst in the one case it mattered - a video whose file has gone paints the top
  of the screen red, "Court mapping" and the status bar included.

### Changed
- **One page per match.** Points, the full video, rallies and analysis
  (heatmap, base position, skeleton) are sections of the match's own page, and
  the Analytics tab is gone. Settings opens from the gear on the match list.
- Sign-in and the splash screen follow the match list's layout, with clearer
  fields and an error that screen readers announce.
- Undo on the scoring board now takes back the whole last rally, with its tags
  and note, in one tap. Before, it took a tagged rally's tags off one at a time
  first and the score did not move, so a wrongly given point looked impossible
  to take back. The button is now easy to spot, with an outline and an undo
  icon. The line at the top says which point went ("Point to Away undone") and
  offers Redo for five seconds, in case Undo itself was the mis-tap. A note
  written about an earlier rally is no longer lost when the rally after it is
  undone.
- The Android app is 2MB smaller. It shipped a fourth model, InpaintNet, whose
  stage neither phone runs; it is still exported and still exercised on a real
  device by the instrumented tests, from those tests' own assets rather than
  from the app's.
- Setting a video up for analysis is now two steps instead of one crowded
  screen. Step one is the court mapping alone: the frame on a rounded card, the
  landmark being asked for named in its own colour, a bar showing how many of
  the twelve are down, the court legend, Undo and Clear, and a Continue pinned
  at the foot that stays disabled until all twelve are placed. Step two asks
  what to analyze: the three options as cards with the accent around a chosen
  one, the estimated time under them, and the cloud and device buttons pinned
  below. The bar names the step and shows how far along it is, and both the
  back arrow and the back gesture return to step one with the points intact.
- The analysis options no longer claim rally clips are free "because the pose
  pass is already running" when no pose option is selected. Only a pose option
  can be free for that reason; anything else too small to measure now says so
  plainly.
- Every video player is now the same player, on both phones. The clip screen and
  the local video player use the rounded video card, with the timecode chip, the
  speed chip and a progress bar that scrubs, and the same centred pill transport
  under it - a skip pill, a frame step either side of the accent play button, and
  a skip pill. The players' own controllers are gone with their play buttons and
  time bars, and the card takes the video's own shape instead of a fixed slab.
  The purple floating "add note" button is now an accent "Add note" pill on the
  line that heads the notes.
  On Android the card also carries a fullscreen chip, pinches to zoom and pans
  once zoomed; the iPhone's card does neither yet.
- Segmented controls are pill switchers: the match page's Points and Rallies and
  a label's Use on both phones, and New match's format, scoring and coin toss on
  Android, where that screen is not built from a system form. The playback sheet
  and the Add note sheet use pill chips, with a chosen label in its own colour.
- The Analytics list lays its matches out as cards under a "Pick a match"
  headline, with the availability dot on the card's right.
- The app says "analyze" everywhere. Half of it already did - the drawer's
  buttons, its progress lines and the iPhone's Analytics buttons - while the
  Analytics screen, the court mapping's options and the on-device notification
  said "analyse", so one video could offer "Analyze" in the drawer and
  "Analyse" one tap later.
- A video being analyzed in the cloud reports the same progress on the
  Analytics list as it does in the drawer: "Uploading 42%…" rather than a bare
  "Uploading" on Android, which had been showing the chrome indicator's wording
  and dropping the number. The iPhone already showed the percentage, so the two
  platforms disagreed as well; both now read one shared line. That one line also
  clamps: a progress report above 100%, or one that is not a number at all, no
  longer reaches the row as "Uploading 140%…" or "Uploading NaN%…".
- The Analytics list is on the redesign's typography, so it reads like the
  drawer it sits one tap from: section labels are "On this phone" and "My
  matches" in plain secondary text rather than tracked capitals, and a row says
  "0:05 · Sep 8, 2026" rather than "0:05 · SEP 8, 2026". The uppercase was left
  over from before the redesign, which carries none anywhere; it had also been
  applied unevenly, so one list drew "0:02 · Sep 4, 2026" directly above
  "2 RALLIES · SEP 1, 2026".
- Screen titles are sentence case throughout: Analytics, Court mapping, Labels,
  Clips on this phone, and the match page's own title. The standalone heatmap
  reached from a finished run heads itself with the video's name, length and
  date, as the Analytics detail does.
- The on-device analysis card and the local clip player dialog sit on the card
  colour instead of Material's fallback tint.
- The Analytics detail now follows the app's design language, from the Rally
  Analysis mock. The bar names the video with its length and date under it;
  the Heatmap, Base and Skeleton tabs are a pill switcher; the court sits on a
  bordered card, with the heatmap's tracking summary as two stat tiles and a
  low-to-high scale under it. The skeleton view puts the video on a rounded
  card with a timecode chip, a speed chip and a progress bar; its transport is
  a centred row of pill and circle buttons with the accent play button; its
  measurements are stat tiles, swiped a page of four at a time (two rows of
  two) or all at once when expanded, with the racket-arm choice as a pill
  switcher; and its graph is a titled card that says the
  range once in its header instead of drawing it on the plot.
- Every empty list now says the same thing the same way: a glyph, a title, one
  line saying how the list gets filled, and the button that fills it where one
  belongs on that screen. The matches drawer and Labels offer their action
  directly, so a first-time user is no longer told to go and find a button on
  another screen. Analytics, the rallies tab and the points tab name where the
  action lives instead, because it is not on that screen or is already on it.
  Labels also says when a load failed, with a Retry, rather than reading as an
  empty account once the error has timed out.

### Added
- Two more tiles under the skeleton video: Shoulders and Hips, the tilt of
  each line from level as the camera sees it, positive when the right-hand end
  is higher. Tap one and the line is drawn on the skeleton with the horizontal
  it is measured from.
- A Play/Pause button between Previous frame and Next frame in the skeleton
  view. Until now the only way to play there was to hold Next frame.
- The Analytics detail has a Base tab: where the near player played from in
  each rally, as a dot per rally on the court and a ring for the whole match,
  with each base said against the service line and the centre line. It is the
  median of the rally's positions from the ankles and the court marks, which
  is the most stable number the track supports. Shown when a pose run and its
  clips are stored for the video (Android, on-device analysis).
- The skeleton view now measures the near player frame by frame: stance width
  and distance behind the service line in metres (from the court marks), and
  elbow, arm, knee and trunk-lean angles as seen by the camera. Tap a tile to
  draw that angle on the skeleton and graph it over the two seconds around the
  playhead; tap the graph to seek. Tell it which arm holds the racket and the
  other arm's tiles step aside. A value the model is not sure of shows as a
  dash rather than a guess. Skeletons analysed before this version show the
  angles but need a re-run for the metres.
- The Analytics detail can now show the near player's skeleton over the video
  it was measured on (Android, on-device analysis). Run an analysis with
  "Skeleton playback" ticked, open the match from Analytics, and switch between
  Heatmap and Skeleton. Step frame by frame to the moment of contact; the
  joints follow the frame exactly, and a frame where the player was not found
  shows no skeleton rather than a guess.
- Labels now carry a scope: Both, Scoreboard, or Clips, chosen on the Labels
  screen. The courtside board draws only the labels scoped to it and wraps them
  onto as many lines as they need instead of scrolling sideways, and the Note
  button has moved down beside Undo where it no longer scrolls away. Existing
  labels are all Both, so nothing moves until you say so.
- A match's video can now be changed or removed from the match itself, on both
  platforms. If the analysis finds no rallies - the likeliest way a first
  attempt disappoints, since it depends on where the camera stood - the match
  page's overflow now offers "Change video" and "Remove video" beside Retry.
  Changing deletes the old video and takes you straight to the picker, and the
  new one is analysed from scratch under the match's own name. Removing takes
  the video, its rallies and any notes on them, and leaves the match, its points
  and its tags exactly where they were; the confirm says so before anything
  happens. Both are offered on any match that has a video, not only a failed
  one, and both wait while an upload or a clipping run is still in flight.
- A match scored on the phone can now take its video afterwards, on both
  platforms. Finish a match and you're asked whether to import or record its
  video; say "not now" and the offer is waiting on the match itself whenever
  you come back to it. Adding the video starts the clipping pipeline right
  away, the match row says how far along it is, and when it finishes the
  rallies land inside that same match rather than a second entry in the list.
  A match and its video become one row and one page from then on, with Points
  and Rallies side by side.
- Matches can now be created on the phone before any video exists, on both
  platforms. Name a match, name its players, pick its scoring rules and who
  serves first, and it appears in your match list alongside the matches cut
  from video, in date order rather than in a section of its own. A match with
  no video is a normal match: it can be opened, renamed and deleted, and it
  keeps working with no signal - everything is stored on the phone first and
  synced when the network comes back. Sharing stays unavailable until a video
  is attached, and says so rather than hiding the button.
- Score a match courtside, on both platforms. Tap the side that won the rally
  and the board keeps a point-by-point record; tap one of your own labels and
  that rally is tagged, with no dialog in the way and nothing to confirm. The
  board reads at arm's length: two full-bleed halves, the score at the largest
  size the screen allows, and the serve, the service court and which player of
  a doubles pair is standing where all shown from the score itself. The halves
  swap when the rules say the players change ends. Undo is one tap and takes
  back the last thing you did; resetting a game leaves finished games alone;
  finishing sits behind a confirm. The screen stays awake while you score, and
  everything is stored on the phone as it happens, so closing the app mid-game
  loses nothing. Afterwards the match page shows a tally of how you tagged it
  and exports the whole thing as text you can paste into a message.
- Label summary on the match rallies page, on both platforms. A strip above the
  rally list shows the match's most-used labels with their counts; tapping it
  opens the full breakdown, with every label's share of the match and a link
  into the rally carrying the most labels. Counts labelled notes only, so it
  can differ from the per-rally note counts, which include notes with no label.
  Labels tally case-insensitively by name, so renaming one does not split it in
  two. Matches with no labelled notes show no strip.
- Matches show the name given to them in the web app at upload time, on both
  platforms. A named match leads with its name and moves the date down beside
  the rally count (`Thu League vs Marco` / `12 RALLIES · JUL 25, 2026`);
  matches without a name keep the previous `Match · <date>` headline. The name
  is read from the clips themselves — the web app stamps it onto every clip of
  a video — and the most common title wins, so retitling a single clip in this
  app cannot relabel the whole match. Rally rows and the clip detail header
  keep showing `Rally #N`, since every clip of a match carries the same name.
- Sort menu on the match rallies page, on both platforms: sort clips by rally
  order (default) or by number of notes (most first, rally order as tie-break).
- Swipe-to-remove on every row of the matches list, on both platforms: local
  videos (full swipe removes immediately; the row menu item remains), owned
  matches (confirmation dialog, then permanently deletes the match, its rally
  clips, annotations, shares, and storage files), and shared-with-me matches
  (leaves the share; the owner's data is untouched).
- Backend: `delete_match` and `leave_shared_match` RPCs plus owner delete
  policies on the `videos`/`clips`/`thumbnails` storage buckets
  (`supabase/migrations/20260718000000_delete_match.sql`).
- iOS: full analyze pipeline — 12-point court mapping, resumable upload with
  progress, live processing status, and failure/retry dialogs. iOS and Android
  are now at full feature parity.
- Shared: analyze orchestration (AnalyzeCoordinator) and court-marking geometry
  promoted to the shared module.
- iOS: frame stepping on remote clips, pull-to-refresh on match rallies, light/dark
  theme toggle (shared preference), app icon.
- iOS: record/import local videos with an "On this phone" library section
  (1 GB cap, recordings also saved to Photos), local playback with
  frame-accurate stepping, and on-device annotations.
- Shared: local video registry and local annotations persistence promoted to
  the shared module (identical storage format; Android data is preserved).
- iOS app (initial release, remote-clips parity): email sign-in, match list with
  thumbnails, rally clips, clip detail with AVPlayer and annotations, match sharing.
- Single shared version source `Config/Version.xcconfig` read by both Android and iOS;
  release tags `vX.Y.Z` are CI-verified against it. Version shown on both sign-in screens.
- Version indicator in the home screen overflow menu.
- Record or import match videos on the phone; they stay on-device under "On this phone".
- Play local videos with the same frame-step controls as rally clips.
- Analyze a local video from the phone: 12-point court mapping (identical to the
  desktop flow), resumable upload with progress, and live pipeline progress until
  the match's rally clips appear.
- Add timestamped annotations (shot-quality chips + notes) to local on-phone videos.
  Annotations are stored on the phone; a video keeps its annotations after analysis
  (marked "Analyzed") and loses them only when removed from the app.

### Changed
- The skeleton view is quieter by default. The measurements sit in one row
  that scrolls sideways, with a chevron that opens the full grid, the
  racket-arm control and the file's details; the grid stays open once opened.
  The transport is one row of five: skip back, a frame back, play or pause, a
  frame forward, skip forward, and the speed has moved to a chip on the frame
  line that opens the same settings. Nothing was removed.
- The metric tiles in the grid are centred in each row instead of hanging off
  the left edge.
- On iOS, labels are now created on the Labels screen only. The "+ New label"
  shortcut inside the Add-note sheet is gone, which matches Android and means a
  label's name, colour and scope are always chosen together in one place.
- All user-facing copy now says "note(s)" instead of "annotation(s)" —
  one consistent term for the text coaches attach to rally moments.
- Android: removing a video from "On this phone" (swipe or row menu) now asks
  for confirmation first, explaining that the video itself stays on the phone.
- Android: the Analyze button in local video rows is more compact so it no
  longer crowds the row.

### Removed
- The "Continue with Google" sign-in button. The OAuth callback was never
  wired up, so the button could not complete a sign-in; email sign-in is the
  supported method.

### Fixed
- VoiceOver now says "button" on the iPhone's video transport. The play, frame
  step and skip controls read a finger directly, so that a tap fires on press
  and a hold can be told apart from it, and that had cost them the trait a
  plain button carries: they were announced as images and could not be found by
  name. Every one of them now carries its own label as well - "Play", "Next
  frame", "Skip back 10 seconds".
- The court heatmap (Android, on-device analysis) no longer takes a broadcast
  close-up for a position on the court. When a video cuts to a camera the court
  marks do not describe, the person filling the frame used to land somewhere on
  the map as though they were standing there. A figure whose torso measures
  longer than 0.9 m on the court's own scale is now left out of the map: no
  player standing where that figure appears to stand could be that size.
  Footage from a phone on a tripod is unaffected, since nothing in it ever
  measures that large.
- The court heatmap (Android, on-device analysis) is drawn from positions that
  are now measured to be right. Three things were wrong: the court map read
  "near" service line as the far end of the frame, so a court marked the
  natural way round was off by more than a metre everywhere; a player whose
  ankles were hidden was placed at their hips, which lands two to three metres
  up the court, on about a fifth of frames; and a player who left the court
  kept banking time at the spot they left from. The map now decides which
  service line is which from where you tapped, uses only frames where both
  ankles are seen, and stops crediting a lost player after half a second.
  Heatmaps analysed before this change are no longer offered; run the analysis
  again to get an accurate one. The summary under the map now reads "player
  found in N% of frames", which is the whole of what it rests on. If the court
  marks cannot be made to fit a badminton court, the map says so instead of
  drawing.
- A match ended early through "Finish match" no longer describes itself as
  still being scored, on its own page and in the match list.
- Matches scored on the phone no longer disappear from the match list after
  restarting the app. They were never lost - they were on the phone the whole
  time - but the list read the stored matches before the app had finished
  working out who was signed in, and so showed none of them until the next
  time one was changed.
- Error dialogs and snackbars no longer show raw technical dumps (request
  URLs, response headers, multi-line server details). Server errors now read
  as a short "HTTP <code> — <reason>" and connection problems as plain
  language, across analysis, upload, clip loading, sign-out, and notes on
  both platforms.
- A short network drop while an analysis was running (e.g. a WiFi-to-cellular
  handoff) no longer fails the whole analysis after ~15 seconds: progress
  checking now rides out up to ~3 minutes of connection loss, and when the
  connection truly can't be re-established it says "Lost connection while
  checking progress" instead of a raw technical error with the request URL.
- Android: the local video row's overflow menu now opens anchored to its
  button instead of at the row's far edge.
- An analyzed video kept for its annotations ("Analyzed" state) no longer
  shows a perpetual loading spinner in the matches list on both platforms;
  the spinner now only appears while uploading or analyzing.
- "Retry" after an analysis failed during processing (including "no rallies
  found") silently failed again without doing anything: it re-read the stale
  failed status instead of re-running the analysis. Retry now re-triggers the
  pipeline, and the video's status row is reset before every trigger.
- The iOS video player screen now reflects analysis state live: the Analyze
  button disappears while an analysis is running, and the screen closes when
  the video completes analysis and moves to the matches list (matching
  Android). Previously the screen froze on its initial state and starting an
  analysis from it gave no feedback at all.
- Removing a local video is now blocked while it is uploading or analyzing,
  on both platforms. Removing mid-upload deleted the video file out from
  under the running upload and swallowed the failure entirely.
- The device no longer goes to sleep mid-upload when two videos upload at
  the same time and the first one finishes.
- An upload interrupted at the very last moment (app killed after the final
  chunk but before bookkeeping) now reports success on retry instead of
  failing with "File already uploaded" for a day.
- Re-analyzing a video whose earlier attempt failed more than a day ago
  errored instantly with "Bad Content-Type format: null" (a supabase-kt bug:
  the resumable-upload cache stored the literal string "null" as the content
  type and choked parsing it back when the expired entry was resumed). Uploads
  now set an explicit video/mp4 content type, retry once past a poisoned cache
  entry from an older build, and upload with upsert so re-analyzing a fully
  uploaded video no longer fails with "path already exists".
- iOS crashed at launch when a match's thumbnail file was missing from storage;
  a failed thumbnail signing now falls back to the placeholder on both platforms.
- iOS: import failures now surface an error; stale thumbnails evicted on remove;
  assorted intake polish. Android: friendlier refresh-error message.
- Signing out (or a revoked session) now returns to the sign-in screen from
  any screen, not just the home list.
- A video no longer gets stuck on an endless spinner if the app is killed
  mid-upload; analysis resumes on next launch.
- A brief network problem while waiting for analysis results no longer
  crashes the app; persistent problems show a retryable failure instead.
- Clip detail no longer covers a playable video with a full-screen error when
  only the annotations failed to load, shows a loading spinner instead of a
  premature "No annotations" message, reports the real cause when clips can't
  be fetched, and its Retry button now also works when the clip never loaded.
- Removing someone's access to a shared match now shows an error when it
  fails instead of doing nothing.
- A shared-match recipient without an email address no longer breaks the
  whole "manage shares" list.
- Local video playback shows an error with Retry when the file is missing or
  access was revoked, instead of a frozen player.
- Resumed uploads are positioned at the exact byte offset, preventing rare
  corrupted uploads after an interrupted transfer.
- Court-marking controls (including "Start Analysis") stayed on screen for
  portrait videos instead of being pushed out of view.
- Analyze failures now show the full error with the HTTP status and a Retry,
  instead of being clipped behind the button.
- Local-video upload waited for the transfer to actually finish before starting
  cloud processing (previously it could trigger against a not-yet-uploaded file).
- Analysis progress now shows a correct 0–100% instead of values like 9245%.
- A finished analysis that detects no rallies now keeps the entry with a clear
  message rather than silently disappearing.

## [0.1.0] - 2026-05-18

Initial pre-release of the Android companion app.

### Added
- Sign in with Supabase auth.
- List of owned matches and matches shared with you, including the sharer's email.
- Match clip list with thumbnails and per-rally playback.
- Clip detail view with frame-step controls.
- Share sheet for sending matches to other users.
- Light/dark theme toggle.
