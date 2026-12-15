package com.badmintontracker.android.localanalysis

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.replay.CourtReplay
import com.badmintontracker.analysis.replay.ReplayScene
import java.util.Locale

internal fun PlayerTrackStore.Stored.courtReplay() = CourtReplay.fromTracks(
    near, tracks.firstOrNull { it.side == CourtSide.FAR }?.track, fps, replayData,
)

@Composable
internal fun replayScene(stored: SkeletonStore.Stored?): ReplayScene = remember(stored) {
    ReplayScene(
        stored?.marks, stored?.videoWidth ?: 0, stored?.videoHeight ?: 0, stored?.poses.orEmpty(),
        stored?.tracks?.firstOrNull { it.side == CourtSide.FAR }?.poses.orEmpty(), stored?.fps ?: 30.0,
    )
}

@Composable
internal fun ReplayCourt(scene: ReplayScene, replay: CourtReplay, seconds: Double, modifier: Modifier) {
    var yaw by remember { mutableDoubleStateOf(22.0) }
    var elevation by remember { mutableDoubleStateOf(30.0) }
    val frame = replay.frameAt(seconds)
    Box(modifier.background(Color(0xff101f20))) {
        Canvas(
            Modifier.fillMaxSize().padding(vertical = 28.dp)
                .semantics { contentDescription = "3D court. Drag to rotate." }
                .pointerInput(Unit) {
                    detectDragGestures { change, delta ->
                        change.consume()
                        yaw += delta.x * 180.0 / size.width
                        elevation = (elevation + delta.y * 90.0 / size.height).coerceIn(8.0,90.0)
                    }
                },
        ) {
            val shapes = scene.draw(frame, yaw, elevation, (size.width/density).toDouble(), (size.height/density).toDouble())
            for (shape in shapes) {
                val color = Color(shape.rgb or 0xff000000.toInt()).copy(alpha=shape.alpha.toFloat())
                val weight = shape.width.toFloat()*density
                val start = shape.points.first()
                val origin = Offset(start.x.toFloat()*density,start.y.toFloat()*density)
                if (shape.points.size == 1) {
                    drawCircle(color,weight,origin)
                } else {
                    val path = Path()
                    path.moveTo(origin.x,origin.y)
                    for (i in 1 until shape.points.size) {
                        val p = shape.points[i]
                        path.lineTo(p.x.toFloat()*density,p.y.toFloat()*density)
                    }
                    if (weight == 0f) drawPath(path,color)
                    else drawPath(path,color,style=Stroke(width=weight,cap=StrokeCap.Round))
                }
            }
        }
        Row(Modifier.align(Alignment.TopCenter)) {
            listOf("Orbit","End","Side","Top").forEachIndexed { i,label ->
                TextButton(onClick = {
                    yaw = listOf(22.0,0.0,90.0,0.0)[i]
                    elevation = listOf(30.0,24.0,14.0,90.0)[i]
                }, contentPadding = PaddingValues(horizontal=8.dp)) {
                    Text(label, color=Color.White, style=MaterialTheme.typography.labelMedium)
                }
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom=10.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            if (frame.near != null) Text("● Near", color=Color(0xff45f398),style=MaterialTheme.typography.labelSmall)
            if (frame.far != null) Text("● Far", color=Color(0xff74adff),style=MaterialTheme.typography.labelSmall)
            frame.shuttle?.let {
                Text(String.format(Locale.US,"≈ %.1f m high",it.y),color=Color(0xffffdc66),style=MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
internal fun ReplayStatus(replay: CourtReplay, seconds: Double, seek: (Double) -> Unit) {
    val frame = replay.frameAt(seconds)
    Column(Modifier.fillMaxWidth().padding(horizontal=24.dp,vertical=8.dp)) {
        if (replay.shotCount > 0) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton(onClick={ seek(replay.adjacentShot(seconds,false)) }) { Text("Previous") }
                Text(if (frame.shot>0) "Shot ${frame.shot} / ${replay.shotCount}" else "Between shots",
                    style=MaterialTheme.typography.labelMedium)
                TextButton(onClick={ seek(replay.adjacentShot(seconds,true)) }) { Text("Next") }
            }
        }
        Text(
            when {
                replay.shotCount == 0 -> "Player positions only · No reliable shuttle flight."
                frame.clearance != null -> String.format(Locale.US,"Estimated net clearance %.1f m · Single camera",frame.clearance)
                else -> "Shuttle hidden where tracking is uncertain."
            },
            style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Cloud downloads and movement-only analyses can have no local video. */
@Composable
internal fun StandaloneReplay(replay: CourtReplay, stored: SkeletonStore.Stored? = null) {
    var seconds by remember(replay) { mutableDoubleStateOf(replay.openingTime) }
    var playing by remember(replay) { mutableStateOf(false) }
    var rate by remember { mutableDoubleStateOf(.5) }
    LifecycleStartEffect(replay) { onStopOrDispose { playing = false } }
    LaunchedEffect(playing,replay) {
        if (!playing) return@LaunchedEffect
        var before = withFrameNanos { it }
        while (playing) {
            val now = withFrameNanos { it }
            seconds = (seconds + (now-before)*1e-9*rate).coerceAtMost(replay.end)
            before = now
            if (seconds >= replay.end) playing = false
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ReplayCourt(replayScene(stored),replay,seconds,
            Modifier.padding(horizontal=24.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)))
        Slider(seconds.toFloat(),{ seconds = it.toDouble() },Modifier.padding(horizontal=24.dp),
            valueRange=replay.start.toFloat()..replay.end.toFloat())
        Row(Modifier.fillMaxWidth().padding(horizontal=24.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.SpaceBetween) {
            Text(String.format(Locale.US,"%.2f s",seconds),style=MaterialTheme.typography.labelMedium)
            Button(onClick={
                if (seconds >= replay.end) seconds = replay.openingTime
                playing = !playing
            }) { Text(if (playing) "Pause" else "Play") }
            TextButton(onClick={ rate = if (rate == 1.0) .25 else rate*2 }) { Text("$rate×") }
        }
        ReplayStatus(replay,seconds) { seconds = it }
    }
}
