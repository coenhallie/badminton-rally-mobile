package com.badmintontracker.android.localanalysis

import android.view.LayoutInflater
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.badmintontracker.android.R
import com.badmintontracker.android.clipdetail.PlaybackErrorOverlay
import com.badmintontracker.android.clipdetail.rememberPlaybackPosition
import com.badmintontracker.android.ui.components.courtsideWindowSize
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaTheme

/**
 * Plays one locally cut clip, under [title].
 *
 * Loops, because a rally is a few seconds long and judging a boundary usually
 * takes more than one viewing.
 */
@Composable
fun LocalClipPlayerDialog(clip: ClipCutter.Clip, title: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipUri = remember(clip.file.path) { android.net.Uri.fromFile(clip.file) }
    val player = remember(clip.file.path) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(clipUri))
            repeatMode = ExoPlayer.REPEAT_MODE_ONE
            prepare()
            playWhenReady = true
        }
    }
    var measuredRatio by remember(player) { mutableStateOf<Float?>(null) }
    var playbackError by remember(player) { mutableStateOf<String?>(null) }
    var isPlaying by remember(player) { mutableStateOf(player.isPlaying) }

    DisposableEffect(player) {
        fun ratioOf(size: VideoSize): Float? =
            if (size.width > 0 && size.height > 0) {
                (size.width.toFloat() / size.height) * size.pixelWidthHeightRatio
            } else {
                null
            }
        measuredRatio = ratioOf(player.videoSize)
        isPlaying = player.isPlaying
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                ratioOf(videoSize)?.let { measuredRatio = it }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlayerError(error: PlaybackException) {
                playbackError = "Couldn't play this clip. The file may have been removed."
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LifecycleStartEffect(player) {
        onStopOrDispose { player.pause() }
    }

    val positionState = rememberPlaybackPosition(player)
    val aspectRatio = (measuredRatio ?: (16f / 9f)).coerceIn(0.5f, 3f)
    val maxVideoHeight = (courtsideWindowSize().height * 0.48f).coerceIn(140.dp, 420.dp)

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) {
                        Text(
                            "Close",
                            color = VolleyaTheme.extended.accentDark,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxVideoHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .aspectRatio(aspectRatio)
                            .clip(RoundedCornerShape(VolleyaRadius.large))
                            .background(Color.Black),
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                // TextureView-backed layout (same as VideoCard) so dialog
                                // animations never leave a SurfaceView ghost frame behind.
                                (LayoutInflater.from(ctx).inflate(R.layout.clip_player_view, null) as PlayerView).apply {
                                    this.player = player
                                    useController = false
                                }
                            },
                            onRelease = { it.player = null },
                            modifier = Modifier.fillMaxSize(),
                        )
                        playbackError?.let { message ->
                            PlaybackErrorOverlay(
                                message = message,
                                onRetry = {
                                    playbackError = null
                                    player.setMediaItem(MediaItem.fromUri(clipUri))
                                    player.prepare()
                                    player.playWhenReady = true
                                },
                            )
                        }
                    }
                }
                val pos = positionState.value
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                            .clickable(role = Role.Button) {
                                if (player.isPlaying) {
                                    player.pause()
                                } else {
                                    if (pos.durationMs > 0L && pos.positionMs >= pos.durationMs - 50L) {
                                        player.seekTo(0L)
                                    }
                                    player.play()
                                }
                            }
                            .semantics { contentDescription = if (isPlaying) "Pause" else "Play" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isPlaying) VolleyaIcons.Pause else VolleyaIcons.Play,
                            contentDescription = null,
                            tint = VolleyaTheme.extended.onAccent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Slider(
                            value = pos.fraction,
                            onValueChange = { fraction ->
                                val duration = player.duration.takeIf { it > 0L } ?: return@Slider
                                player.seekTo((fraction * duration).toLong().coerceIn(0L, duration))
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = "Playback position" },
                        )
                        CourtsideTimes(
                            currentSeconds = pos.positionMs / 1000.0,
                            totalSeconds = pos.durationMs / 1000.0,
                        )
                    }
                }
            }
        }
    }
}
