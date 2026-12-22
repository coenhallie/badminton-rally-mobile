package com.badmintontracker.shared.exercises

import com.badmintontracker.analysis.geometry.Court
import kotlin.math.min

private val courtWidth = Court.WIDTH_DOUBLES.toFloat()
private val courtDepth = (Court.LENGTH / 2).toFloat()

/** Fixed end view. Perspective keeps the near baseline wide without rotating the
 * player's left and right. The markings, feet and routes use the same ground plane. */
internal fun projectCourt(p: VisualPoint, height: Float = 0f): VisualPoint {
    val depth = p.y / courtDepth
    val perspective = 1f / (1f - 0.32f * depth)
    return VisualPoint(
        0.5f + (p.x / courtWidth - 0.5f) * 0.568f * perspective,
        0.236f + (0.414f * depth - height * 0.093f) * perspective,
    )
}

private val courtFloor = DrillDrawing().apply {
    backdrop()
    fun floor(x: Float, z: Float) = projectCourt(VisualPoint(x, z))
    val left = floor(-0.20f, courtDepth + 0.22f)
    val right = floor(courtWidth + 0.20f, courtDepth + 0.22f)
    val far = floor(-0.20f, -0.18f)
    val edge = floor(courtWidth + 0.20f, -0.18f)
    oval(VisualPoint(0.5f, 0.905f), 0.47f, 0.046f, INK, 0.56f)
    fill(0x053531, left, right, right.offset(0f, 0.029f), left.offset(0f, 0.029f))
    fill(0x09514a, far, edge, right, left)
    line(left, right, 0.006f, 0x56c2ac, 0.58f)
    fill(0x0b6659, floor(0f, 0f), floor(courtWidth, 0f), floor(courtWidth, courtDepth), floor(0f, courtDepth),
        light = DrillGradient(far, right, 0x0d8b71, 0x076253))

    val inset = (courtWidth - Court.WIDTH_SINGLES.toFloat()) / 2
    val short = Court.SERVICE_LINE.toFloat()
    val long = courtDepth - 0.76f
    fill(0x67efaf, floor(inset, short), floor(courtWidth - inset, short),
        floor(courtWidth - inset, long), floor(inset, long), alpha = 0.12f)
    for (x in listOf(0f, inset, courtWidth - inset, courtWidth)) {
        line(floor(x, 0f), floor(x, courtDepth), 0.0065f, WHITE, 0.79f)
    }
    for (z in listOf(0f, short, long, courtDepth)) {
        line(floor(0f, z), floor(courtWidth, z), 0.0065f, WHITE, 0.79f)
    }
    line(floor(courtWidth / 2, short), floor(courtWidth / 2, courtDepth), 0.0065f, WHITE, 0.79f)

    // The net is behind the entire playable half. Leave the front targets clear.
    fun net(t: Float, height: Float) = projectCourt(VisualPoint(courtWidth * t, 0f), height)
    fill(INK, net(0f, 1.55f), net(1f, 1.55f), net(1f, 0.78f), net(0f, 0.78f), alpha = 0.76f)
    for (i in 1..23) line(net(i / 24f, 0.78f), net(i / 24f, 1.55f), 0.003f, WHITE, 0.20f)
    for (h in listOf(0.78f, 1.04f, 1.30f)) line(net(0f, h), net(1f, h), 0.003f, WHITE, 0.23f)
    for (t in listOf(0f, 1f)) {
        oval(net(t, 0f), 0.024f, 0.011f, INK, 0.7f)
        line(net(t, 0f), net(t, 1.58f), 0.016f, 0xf19f42)
        line(net(t, 0f).offset(-0.003f, 0f), net(t, 1.58f).offset(-0.003f, 0f), 0.005f, 0xffeb90)
    }
    stroke(WHITE, 0.011f, listOf(net(0f, 1.55f), net(0.5f, 1.524f), net(1f, 1.55f)))
}.shapes

fun drillCourt(path: CourtDrillPath, state: SampledCourtState, mirrorX: Boolean): List<DrillShape> =
    DrillDrawing(courtFloor).apply {
        val base = projectCourt(mirroredCourtPoint(path.baseMarker, mirrorX))
        val leg = state.activeRoute.map { projectCourt(it) }
        val target = leg.last()
        stroke(0xb4ffdc, 0.008f, state.smoothRoute.map { projectCourt(it) }, 0.36f, dashed = true)
        for (stop in path.waypoints.distinct()) {
            if (stop == path.baseMarker) continue
            val p = projectCourt(mirroredCourtPoint(stop, mirrorX))
            oval(p, 0.019f, 0.013f, INK, 0.46f)
            oval(p, 0.013f, 0.009f, WHITE, 0.84f)
        }
        oval(base, 0.041f, 0.028f, INK, 0.40f)
        oval(base, 0.038f, 0.025f, WHITE, 0.96f, width = 0.009f)
        val span = (target - leg.first()).length()
        if (span > 0.02f) {
            stroke(0x00372e, 0.033f, leg, 0.78f)
            stroke(MINT, 0.016f, leg)
            val mid = leg.size / 2
            val direction = (leg[mid + 1] - leg[mid - 1]).unit()
            val arrow = direction * min(0.042f, span * 0.31f)
            val tip = leg[mid] + arrow * 0.6f
            val tail = tip - arrow
            val wing = arrow.normal() * 0.69f
            fill(INK, tip + arrow * 0.3f, tail + wing * 1.4f, tail - wing * 1.4f)
            fill(WHITE, tip, tail + wing, tail - wing)
        }
        oval(target, 0.049f, 0.033f, MINT, 0.28f)
        oval(target, 0.049f, 0.033f, MINT, width = 0.011f)
        fun pulse(p: VisualPoint, intensity: Float) {
            if (intensity < 0.02f) return
            val radius = 0.05f + (1f - intensity) * 0.054f
            oval(p, radius, radius * 0.68f, WHITE, intensity * 0.87f, width = 0.009f)
        }
        pulse(base, state.basePulse01)
        state.cornerPulsePoint?.let { pulse(projectCourt(it), state.cornerPulse01) }

        // Raised mint marker, with its shadow anchored to the exact foot position.
        val foot = projectCourt(state.playerPosition)
        val r = 0.029f + 0.011f * state.playerPosition.y / courtDepth
        val marker = foot.offset(0f, -r * 0.87f)
        state.playerTrail.forEachIndexed { i, p ->
            val strength = (i + 1f) / state.playerTrail.size
            dot(projectCourt(p), r * 0.6f * strength, MINT, strength * 0.65f)
        }
        oval(foot, r * 1.29f, r * 0.57f, INK, 0.75f)
        dot(marker, r * 1.19f, 0x023d30)
        oval(marker, r, r, 0xeefff4, light = DrillGradient(
            marker.offset(-r * 0.4f, -r), marker.offset(r * 0.3f, r), 0x44ff98, 0x009d60))
        dot(marker.offset(-r * 0.27f, -r * 0.38f), r * 0.32f, WHITE)
        state.shuttlePosition?.let { shuttle ->
            val ground = projectCourt(shuttle)
            // A constant display offset separates the feed from the player at contact.
            val p = ground.offset(0f, -0.099f)
            line(ground, p, 0.006f, GOLD, 0.70f)
            dot(p, 0.042f, GOLD, 0.20f)
            dot(p, 0.024f, INK, 0.86f)
            dot(p, 0.019f, GOLD)
            dot(p, 0.009f, 0xffffed)
        }
    }.shapes
