package com.badmintontracker.android.cliplist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.badmintontracker.android.localanalysis.LocalAnalysisState
import com.badmintontracker.android.localanalysis.isDeviceRunInFlight
import com.badmintontracker.android.localanalysis.toDeviceRun
import com.badmintontracker.android.runSuspendCatching
import com.badmintontracker.shared.exercises.DrillProgressRepository
import com.badmintontracker.shared.invites.LinkedPlayerProfile
import com.badmintontracker.shared.invites.PlayerAccessRepository
import com.badmintontracker.shared.localvideo.AnalyzeCoordinator
import com.badmintontracker.shared.localvideo.AnalyzeProgress
import com.badmintontracker.shared.localvideo.LocalAnnotationsRepository
import com.badmintontracker.shared.localvideo.LocalVideoEntry
import com.badmintontracker.shared.localvideo.LocalVideoRepository
import com.badmintontracker.shared.localvideo.canRemoveLocalVideo
import com.badmintontracker.shared.matchlist.DeviceRun
import com.badmintontracker.shared.matchlist.MatchList
import com.badmintontracker.shared.matchlist.MatchListInput
import com.badmintontracker.shared.matchlist.buildMatchList
import com.badmintontracker.shared.matchlist.localNoteCounts
import com.badmintontracker.shared.matchlist.matchTitle
import com.badmintontracker.shared.model.MatchMetadata
import com.badmintontracker.shared.model.RallyClip
import com.badmintontracker.shared.players.MatchPlayers
import com.badmintontracker.shared.players.Player
import com.badmintontracker.shared.players.PlayersRepository
import com.badmintontracker.shared.players.saveEntryMatchDetailsOrMessage
import com.badmintontracker.shared.players.refreshPlayersAndForgetVanishedOrMessage
import com.badmintontracker.shared.repo.AccountRole
import com.badmintontracker.shared.repo.AuthRepository
import com.badmintontracker.shared.repo.ClipsRepository
import com.badmintontracker.shared.repo.SharesRepository
import com.badmintontracker.shared.repo.VideosRepository
import com.badmintontracker.shared.scoring.MatchFormat
import com.badmintontracker.shared.scoring.ScoreLog
import com.badmintontracker.shared.scoring.ScoreLogsRepository
import com.badmintontracker.shared.scoring.Side
import com.badmintontracker.shared.scoring.entryNamingLog
import com.badmintontracker.shared.scoring.playersLine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.Instant

data class MatchSummary(
    val videoId: String,
    val rallyCount: Int,
    val latestCreatedAt: Instant,
    val coverClip: RallyClip,
    val isOwned: Boolean,
    val sharerEmail: String? = null,
    /** Match name, from videos.title (typed on the phone or in the web app). */
    val title: String? = null,
    /** Match description, from videos.description. Phone-only; the web app has no field. */
    val description: String? = null,
    /**
     * Who played and what kind of match it was, from the videos row: the same
     * optional details a score log carries, kept on the video for a match that
     * was only ever filmed. Edited from the match page.
     */
    val homePlayers: List<String> = emptyList(),
    val awayPlayers: List<String> = emptyList(),
    val format: MatchFormat? = null,
) {
    /** "Coen vs Marco", or null while nobody is named; the same rule as a score card's. */
    val playersLine: String? get() = playersLine(homePlayers, awayPlayers)
}

data class ClipListState(
    val clips: List<RallyClip> = emptyList(),
    val ownedMatches: List<MatchSummary> = emptyList(),
    val sharedMatches: List<MatchSummary> = emptyList(),
    val isRefreshing: Boolean = false,
    val error: String? = null,
    /**
     * The one match list: every match once, whether its video is on this
     * phone, in the cloud or both, with what analysis it has. Built by the
     * shared builder so the list, the match page and iOS cannot disagree about
     * which rows exist.
     */
    val matchList: MatchList = MatchList(emptyList(), emptyList()),
    val storedResults: StoredResults = StoredResults(),
    /**
     * The videos on this phone, for what a row opens rather than what it
     * draws: the details sheet needs the entry's own title and description,
     * and a failed run's result dialog its message.
     */
    val localEntries: List<LocalVideoEntry> = emptyList(),
    /** The coach's players, for the details sheet's pickers. */
    val players: List<Player> = emptyList(),
    /**
     * Counts completed refreshes, failed ones included. A row keys its "the
     * cover failed to load" memory on this as well as on the thumbnail's path:
     * the refreshed clip keeps the same path, so keyed on the path alone a
     * cover that failed once (signing offline) never tried again, though the
     * signed URL cache never stores a failure and the retry would now work.
     */
    val refreshGeneration: Int = 0,
)

/**
 * Label for a single rally row. Every clip of a match carries the match name,
 * so showing it again per row would make the rallies indistinguishable — fall
 * back to the rally number unless the user gave this clip its own title.
 */
internal fun clipRowTitle(clip: RallyClip, matchTitle: String?): String =
    clip.title?.takeIf { it != matchTitle } ?: "Rally #${clip.rallyIndex}"

internal fun List<RallyClip>.toMatches(
    currentUserId: String?,
    sharerByVideoId: Map<String, String>,
    metadataByVideoId: Map<String, MatchMetadata>,
): List<MatchSummary> =
    groupBy { it.videoId }
        .map { (videoId, list) ->
            val cover = list.minByOrNull { it.rallyIndex } ?: list.first()
            val owned = currentUserId != null && cover.ownerId == currentUserId
            MatchSummary(
                videoId = videoId,
                rallyCount = list.size,
                latestCreatedAt = list.maxOf { it.createdAt },
                coverClip = cover,
                isOwned = owned,
                sharerEmail = if (owned) null else sharerByVideoId[videoId],
                // videos.title is authoritative; the clip-stamped copy is the
                // fallback that keeps names on screen when the RPC is unreachable.
                title = metadataByVideoId[videoId]?.title ?: list.matchTitle(),
                description = metadataByVideoId[videoId]?.description,
                homePlayers = metadataByVideoId[videoId]?.homePlayers.orEmpty(),
                awayPlayers = metadataByVideoId[videoId]?.awayPlayers.orEmpty(),
                format = metadataByVideoId[videoId]?.format,
            )
        }
        .sortedByDescending { it.latestCreatedAt }

@OptIn(ExperimentalCoroutinesApi::class)
class ClipListViewModel(
    private val clips: ClipsRepository,
    private val auth: AuthRepository,
    private val shares: SharesRepository,
    private val videos: VideosRepository,
    private val scoreLogs: ScoreLogsRepository,
    private val localVideos: LocalVideoRepository,
    private val coordinator: AnalyzeCoordinator,
    private val localAnnotations: LocalAnnotationsRepository,
    /** The coach's players: a side holding a profile is named from these, and every refresh reloads them. */
    private val players: PlayersRepository,
    /**
     * The device runner's state, as a flow rather than the runner itself:
     * nothing else of it is needed, and depending on the object would drag a
     * Context into a fold over streams. The same call BackgroundWorkMonitor
     * makes, for the same reason.
     */
    private val deviceStates: StateFlow<Map<String, LocalAnalysisState>>,
    private val storedResults: StoredResultsReader,
    private val playerAccess: PlayerAccessRepository? = null,
    private val drillProgress: DrillProgressRepository? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val signOutScope: CoroutineScope? = null,
) : ViewModel() {
    private val refreshing      = MutableStateFlow(true)
    private var refreshJob: Job? = null
    private val errors          = MutableStateFlow<String?>(null)
    /**
     * The same message as [ClipListState.error], on its own, for the root
     * announcements host: it reads this from above the NavHost on every
     * screen, and collecting the whole list state there would keep the list
     * being rebuilt under the scoring board.
     */
    val error: StateFlow<String?> = errors.asStateFlow()
    private val refreshGeneration = MutableStateFlow(0)
    private val storedResultsRefresh = MutableStateFlow(0)
    private val sharerByVideoId = MutableStateFlow<Map<String, String>>(emptyMap())
    // The repository's own cache rather than a map of this view model's: this
    // class is built once per screen that lists matches, and a rename made on
    // the match page has to reach every one of them the moment it lands.
    private val metadataByVideoId = videos.observeMatchMetadata()

    /**
     * Device runs as the list sees them. A run reports progress several times
     * a second, but the list draws only its phase (the percentage lives on
     * the match page's attach banner and the chrome indicator), so equal maps
     * are dropped here rather than rebuilding the list for nothing.
     */
    private val deviceRuns = deviceStates
        .map { states -> buildMap<String, DeviceRun> { states.forEach { (id, s) -> toDeviceRun(s)?.let { put(id, it) } } } }
        .distinctUntilChanged()

    /** Every id a row can be keyed by: the phone's entries and the cloud's videos. */
    private val candidateIds = combine(localVideos.entries, clips.observeClips()) { entries, allClips ->
        buildSet {
            entries.forEach { add(it.id) }
            allClips.forEach { add(it.videoId) }
        }
    }

    /**
     * Changes exactly when what is on disk can have: a device run stopping
     * (Failed counts, since the track is written before the clips are cut and
     * a run that dies in the cut still left one), or an entry's stage moving
     * (a cloud run installs its track as the stage turns ANALYZED). Progress
     * ticks leave it equal.
     */
    private val settledKey = combine(
        deviceStates.map { states ->
            states.filterValues { it is LocalAnalysisState.Done || it is LocalAnalysisState.Failed }.keys
        },
        localVideos.entries.map { entries -> entries.map { it.id to it.stage } },
        storedResultsRefresh,
    ) { settled, stages, tick -> Triple(settled, stages, tick) }

    /**
     * What earlier runs left on disk, read once for the whole list and off the
     * main thread. The key is the ids AND the settled state together: a run
     * that finishes changes the files but not the ids, and dropping repeats on
     * the ids alone would never read its results.
     */
    private val stored = combine(candidateIds, settledKey) { ids, settled -> ids to settled }
        .distinctUntilChanged()
        .mapLatest { (ids, _) -> withContext(ioDispatcher) { storedResults.read(ids) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StoredResults())

    private data class CloudSnapshot(
        val clips: List<RallyClip>,
        val sharerByVideoId: Map<String, String>,
        val metadataByVideoId: Map<String, MatchMetadata>,
        val isRefreshing: Boolean,
        val error: String?,
    )

    private data class PhoneSnapshot(
        val logs: List<ScoreLog>,
        val entries: List<LocalVideoEntry>,
        val progress: Map<String, AnalyzeProgress>,
        val deviceRuns: Map<String, DeviceRun>,
        val stored: StoredResults,
    )

    private data class LinkedSnapshot(
        val linkedProfiles: List<LinkedPlayerProfile>,
        val linkedScoreLogs: List<ScoreLog>,
        val players: List<Player>,
    )

    private val linkedProfilesFlow: StateFlow<List<LinkedPlayerProfile>> =
        playerAccess?.linkedProfiles ?: MutableStateFlow(emptyList())

    private val linked = combine(
        linkedProfilesFlow,
        scoreLogs.linkedLogs,
        players.players,
        ::LinkedSnapshot,
    )

    private val cloud = combine(
        clips.observeClips(),
        sharerByVideoId,
        metadataByVideoId,
        refreshing,
        errors,
        ::CloudSnapshot,
    )

    private val phone = combine(
        scoreLogs.logs,
        localVideos.entries,
        coordinator.progress,
        deviceRuns,
        stored,
        ::PhoneSnapshot,
    )

    // Its own flow rather than a sixth PhoneSnapshot field (combine's typed
    // overloads stop at five), reduced to counts before it meets the list so a
    // note's text changing does not rebuild every row.
    private val localNoteCounts = localAnnotations.byVideoId
        .map { localNoteCounts(it) }
        .distinctUntilChanged()

    val state = combine(cloud, phone, refreshGeneration, localNoteCounts, linked) { c, p, generation, notes, link ->
        val userId = auth.currentUserId()
        val matches = c.clips.toMatches(userId, c.sharerByVideoId, c.metadataByVideoId)
        val (owned, shared) = matches.partition { it.isOwned }
        ClipListState(
            clips = c.clips,
            ownedMatches = owned,
            sharedMatches = shared,
            isRefreshing = c.isRefreshing,
            error = c.error,
            matchList = buildMatchList(
                MatchListInput(
                    clips = c.clips,
                    currentUserId = userId,
                    sharerByVideoId = c.sharerByVideoId,
                    metadataByVideoId = c.metadataByVideoId,
                    scoreLogs = p.logs,
                    localEntries = p.entries,
                    cloudProgress = p.progress,
                    deviceRuns = p.deviceRuns,
                    storedTrackIds = p.stored.trackIds,
                    storedSkeletonIds = p.stored.skeletonIds,
                    deviceClipCounts = p.stored.clipCounts,
                    localNoteCounts = notes,
                    players = link.players,
                    linkedProfiles = link.linkedProfiles,
                    linkedScoreLogs = link.linkedScoreLogs,
                ),
            ),
            storedResults = p.stored,
            localEntries = p.entries,
            players = link.players,
            refreshGeneration = generation,
        )
    }.flowOn(computeDispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ClipListState())

    init { refresh() }

    /** Re-reads on-disk tracks/skeletons (e.g. after on-demand cloud pose download). */
    fun refreshStoredResults() {
        storedResultsRefresh.update { it + 1 }
    }

    /** Fire-and-forget sync for workout drill sessions after recording or deleting a log. */
    fun syncDrills() {
        viewModelScope.launch { drillProgress?.sync() }
    }

    fun refresh() {
        refreshJob?.cancel()
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            refreshing.value = true
            try {
                val isCoach = auth.accountRole() == AccountRole.COACH
                coroutineScope {
                    val clipsJob = async {
                        runSuspendCatching { clips.refresh() }
                            .onFailure { errors.value = "Couldn't refresh matches. Pull to try again." }
                    }
                    val sharesJob = async {
                        runSuspendCatching { shares.listReceived() }
                            .onSuccess { received ->
                                sharerByVideoId.value =
                                    received.mapNotNull { r -> r.sharerEmail?.let { r.videoId to it } }.toMap()
                            }
                            // Soft failure: leave sharerByVideoId untouched, no user-facing error.
                    }
                    val metadataJob = async {
                        // A success lands in the repository's cache on its own. Soft
                        // failure, same contract as the shares lookup: the previous map
                        // stays and nothing is said. A missing title degrades to
                        // "Match · <date>", which is not worth interrupting for, and
                        // emptying the map would visibly wipe every name on a blip.
                        videos.listMatchMetadata()
                    }
                    val scoreLogsJob = async {
                        if (isCoach) {
                            // The players first, so a player deleted on another device is
                            // forgotten in the cached logs (see forgetVanishedPlayers)
                            // before the sync pushes them: a log still naming the deleted
                            // id would be refused and fail the whole batch.
                            refreshPlayersAndForgetVanishedOrMessage(
                                players, scoreLogs, localVideos, drillProgress, auth::currentUserId,
                            )
                            scoreLogs.sync()
                        }
                        scoreLogs.refreshLinkedLogs()
                    }
                    val accessJob = async {
                        if (isCoach) playerAccess?.refreshAccessStates()
                        playerAccess?.refreshLinkedProfiles()
                    }
                    val drillsJob = async {
                        drillProgress?.sync()
                    }
                    clipsJob.await()
                    sharesJob.await()
                    metadataJob.await()
                    scoreLogsJob.await()
                    accessJob.await()
                    drillsJob.await()
                }
                storedResultsRefresh.update { it + 1 }
                refreshGeneration.update { it + 1 }
            } finally {
                if (refreshJob === coroutineContext[Job]) {
                    refreshing.value = false
                }
            }
        }
        refreshJob = job
        job.start()
    }

    fun signOut() = (signOutScope ?: viewModelScope).launch {
        withContext(NonCancellable) {
            auth.signOut()
        }
    }

    /**
     * The row menu's "Match details" sheet: who's playing, and the name and
     * description while the entry is LOCAL, through the one shared sheet save. A
     * sentence it returns goes on the list's error, which the root host shows.
     */
    fun saveEntryDetails(entryId: String, title: String, description: String, players: MatchPlayers, nearSide: Side?) {
        viewModelScope.launch {
            saveEntryMatchDetailsOrMessage(
                scoreLogs, videos, localVideos, entryId, title, description, players, nearSide,
            )?.let { errors.value = it }
        }
    }
    fun dismissError() { errors.value = null }

    private suspend fun deleteMatchVideo(videoId: String, entryId: String? = null) {
        videos.deleteMatch(videoId)
            .onSuccess {
                entryId?.let(::discardEntry)
                clips.pruneVideo(videoId)
                // The database does this too, through ON DELETE SET NULL and the
                // unbind trigger, but the phone would not learn it until the next
                // sync and would go on advertising clips for a deleted video.
                // Idempotent against the trigger, which has already done it.
                //
                // This path deletes the match outright; "remove the video, keep the
                // match" is the match page's own gesture and runs the shared
                // removeMatchVideoOrMessage instead. The call below is here to
                // mirror the trigger above, so that a bound match deleted from
                // the list does not leave a stale binding behind on this phone
                // between the delete and the next sync.
                scoreLogs.logs.value
                    .filter { it.videoId == videoId }
                    .forEach { scoreLogs.detachVideo(it.id) }
                refresh()
            }
            .onFailure { errors.value = "Couldn't delete the match. Please try again." }
    }

    /**
     * Deletes the cloud match, and with it the file on this phone when the row
     * had one ([entryId]). The file has to go too: the entry outlives its
     * analysis at ANALYZED, and a surviving entry would bring the row straight
     * back as a phone-only match the coach just deleted everywhere.
     *
     * Only on success. A failed delete leaves the match in the cloud, and a
     * file thrown away under it would turn "nothing happened" into "half of it
     * happened".
     */
    fun deleteMatch(videoId: String, entryId: String? = null) {
        viewModelScope.launch { deleteMatchVideo(videoId, entryId) }
    }

    /**
     * The entry and its notes, all of it (the tracks and skeleton go with a
     * DISCARDED entry). Guarded by the same rule the row's delete is offered
     * under, re-asked here because a run can start between the confirmation
     * and the server's answer: deleting the file under it would corrupt the
     * run and swallow its outcome. The row's match is gone either way; a guarded
     * entry simply stays as a video on this phone.
     */
    private fun discardEntry(entryId: String) {
        val entry = localVideos.get(entryId) ?: return
        val runHoldsFile = isDeviceRunInFlight(deviceStates.value[entryId] ?: LocalAnalysisState.Idle)
        if (!canRemoveLocalVideo(entry.stage) || runHoldsFile) return
        localVideos.remove(entryId)
        localAnnotations.removeAllFor(entryId)
    }

    /**
     * Returns whether the server accepted the delete, not whether the row left
     * this device: [ScoreLogsRepository.delete] removes it locally either way,
     * win or lose. Callers that chain another mutation after this one - see
     * [deleteBoundMatch] - need that server outcome to decide whether it is
     * safe to go on.
     *
     * [hasVideo] picks the failure wording: a bound match's delete is two things
     * at once (this call, then [deleteMatchVideo]), and a failure here stops
     * before the second half ever runs, so the video and its clips are left
     * completely untouched, not merely undeleted on the server. Saying only
     * "it's gone from this phone" is true of the match and silent about that,
     * which reads as the whole gesture having landed. It fails whenever the
     * phone has no signal, which courtside is often. (The delete itself is not
     * lost: ScoreLogsRepository keeps it pending and sends it again on the next
     * sync.)
     */
    private suspend fun deleteScoreLog(scoreLogId: String, hasVideo: Boolean = false, entryId: String? = null): Boolean {
        val result = scoreLogs.delete(scoreLogId)
        // The log is gone from this device either way - delete() removes it
        // locally unconditionally, win or lose on the server - so an entry
        // pointed at it is orphaned regardless of the server outcome below, and
        // this must not be gated on result.isSuccess. Only when nothing is in
        // flight for it: canRemoveLocalVideo already exists to protect an active
        // upload/pipeline, and cancelling one mid-flight is deliberately out of
        // scope here. Without this a settled entry - most reachably one
        // AnalyzeCoordinator's zero-rally detection left FAILED - would be
        // invisible (the match list hides an entry whose match is not in the
        // list) and unremovable.
        //
        // Only an entry this log orphans goes here, win or lose: one whose own
        // scoreLogId names the log. The match list also joins an entry to its
        // log by the log's video id ([entryId], the row's own entry); such an
        // entry does not point at the log, is not orphaned by its removal, and
        // would come back as an ordinary video on this phone. Discarding it
        // before the server has agreed would lose the file while the match
        // survives in the cloud, so its callers discard it on success instead.
        // The scoreLogId lookup stays for a row with no entry of its own, minus
        // any entry that is another log's video (see entryNamingLog): the list
        // put that one on the other log's row, and it is not this log's to lose.
        (entryId ?: entryNamingLog(scoreLogId, localVideos.entries.value, scoreLogs.logs.value)?.id)
            ?.takeIf { localVideos.get(it)?.scoreLogId == scoreLogId }
            ?.let(::discardEntry)
        result.onFailure {
            errors.value = if (hasVideo) {
                "Couldn't delete the match everywhere. The match is gone from this phone, but its video and clips are still there."
            } else {
                "Couldn't delete the match everywhere. It's gone from this phone."
            }
        }
        return result.isSuccess
    }

    /**
     * There is no leaveShare counterpart: match_shares is keyed on video_id, so a
     * score-only match cannot be shared and therefore cannot be left.
     */
    fun deleteScoreMatch(scoreLogId: String, entryId: String? = null) {
        viewModelScope.launch {
            // The row's entry, if the log did not orphan it (see deleteScoreLog):
            // only once the server has agreed. A no-op when it is already gone.
            if (deleteScoreLog(scoreLogId, entryId = entryId)) entryId?.let(::discardEntry)
        }
    }

    /**
     * A bound row with clips deletes two things at once. Sequenced in one
     * coroutine, score log first: [deleteMatchVideo]'s success path calls
     * [refresh], which syncs score logs, and if that sync landed while the score
     * log's own delete was still on the wire, it would pull the row back from
     * the server and resurrect the match the user just deleted.
     *
     * If the score log's server delete fails, [deleteMatchVideo] does not run
     * at all, rather than running without the refresh that would otherwise
     * resurrect it: the row is already gone from this device (the failure
     * message says so), and the video and its clips are left untouched rather
     * than deleted on a best-effort basis while the coach cannot see whether
     * the rest of the delete actually landed.
     */
    fun deleteBoundMatch(videoId: String, scoreLogId: String, entryId: String? = null) {
        viewModelScope.launch {
            if (deleteScoreLog(scoreLogId, hasVideo = true, entryId = entryId)) {
                // The row's entry goes with the video, on the video's own success:
                // a file discarded before then would be lost under a cloud match
                // that could still survive.
                deleteMatchVideo(videoId, entryId)
            }
        }
    }

    fun leaveShare(videoId: String) {
        viewModelScope.launch {
            shares.leaveShare(videoId)
                .onSuccess { clips.pruneVideo(videoId); refresh() }
                .onFailure { errors.value = "Couldn't remove the shared match. Please try again." }
        }
    }
}
