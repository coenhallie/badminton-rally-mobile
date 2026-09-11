# Follow-ups from the on-device rallies branch

**Date:** 2026-09-12
**Branch:** `on-device-rallies-as-matches`
**Design:** `2026-09-11-on-device-rallies-as-matches-design.md`

Everything below was found during the branch's ten task reviews and its final
whole-branch review, judged not to block the merge, and recorded here so the
list outlives the scratch directory it was kept in. Nothing here is a known
broken behaviour; they are gaps, inconsistencies and untested rules.

## Worth doing next

- **`RallyApp.removeLocalVideo` has no direct test.** It is the single method a
  five-call-site refactor exists to create, and it sweeps three stores. Every
  call site's test injects a lambda that imitates it, and four of the five omit
  the title sweep, so the one thing that method exists to guarantee is asserted
  nowhere.
- **The score-row swipe has no device-run gate**, on either platform. A score
  row with a bound local video offers a destructive swipe while a device run is
  in flight. It is the same hazard class the match-row swipe was fixed for; it
  was explicitly out of scope there and is unverified.
- **`applyMoves` has no test for a duplicate note id**, which is the case the
  pre-mutation `check` guards, nor for a move whose `fromKey` no longer holds
  the note or whose `toKey` does not yet exist. All three were hand-traced
  correct during review.
- **A note on a boundless clip can become unreachable.** A note written on a
  run recovered by `scanClips` has a permanently null anchor, so the partition
  omits it by design. If a later re-run yields fewer rallies than that note's
  index, its key names no clip that exists and nothing surfaces it, though it
  is still in storage. This is the sanctioned cost of omit-rather-than-guess
  (design §5.1), not a defect, but it has no recovery path.

## Cross-platform inconsistencies

- **"Remove from app" confirms on Android and commits immediately on iOS**, on
  the match page and in the drawer. Each mirrors its own platform's existing
  convention, so this is deliberate, but it is a difference on a destructive
  action.
- **iOS's `entryIdsWithClips` is a Kotlin getter SwiftUI does not observe**, so
  both the drawer filter and the Analytics exclusion pick up a finished run on
  the next redraw rather than the moment clips land. Android collects the flow
  and does not have this.
- **iOS declares `entryIdsWithClips` with a default where Android's parameter
  is required**, so a future iOS call site can skip the exclusion silently and
  still compile.
- **iOS's "My matches" local-removal swipe** now evicts the thumbnail cache;
  check any future removal path added elsewhere does the same.

## Polish

- The disabled share control says "Add a video to share this match" on a score
  row whose video is present and local. The state is right, the reason is false.
- `CompositeMediaRepository`'s cloud branch is never exercised by a test, and
  `a_rename_routes_on_the_id` does not assert a cloud id stays out of the local
  title store.
- The match page collects the whole device-state map for every match, cloud
  ones included, re-recomposing on every progress tick. Consistent with
  `Route.LocalPlayer`'s existing practice; worth narrowing to the one entry id.
- `LocalClipsRepository`'s `files` and `reads` never drop a removed entry. The
  output filters them, so nothing renders; the cache grows for the process
  lifetime, bounded by lifetime local-video count.
- Two `SyncLock` instances in `LocalClipsRepository.kt` do the same narrow
  read-modify-write guard. Factor if a third appears.
- `MatchView.swift`'s `#if DEBUG` is the only one in `iosApp/Sources`. Route
  through a helper if more follow.
- Kotlin's stable sort against Swift's unstable one now has a new consumer in
  `mergeMatchRows`' fallback. Observable only when two videos share a timestamp.
- `docs/plans/2026-08-31-stage1-device-layer-plan.md` still describes
  `ClipReanchoring` as code to create and wire. The current design doc is
  correct; that older plan lags.

## Defects in the plan document itself

`2026-09-11-on-device-rallies-as-matches-plan.md` still carries three lines the
implementers had to correct, and a reader following it verbatim would hit them
again:

- `localVideos.entries.value.forEach(::load)` does not compile - `entries` are
  `LocalVideoEntry` and `load` takes a `String`.
- `MediaMetadataRetriever(...).use { }` requires API 29; this app's `minSdk` is
  26, so it would crash on API 26-28.
- The `isOwner` test body asserts against a copy of the rule rather than the
  production code, so deleting the rule leaves the tests passing.
