package com.badmintontracker.shared.exercises

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private val practiceFloor = DrillDrawing().apply {
    backdrop()
    val horizon = 0.71f
    fill(0x104844, VisualPoint(-6f, horizon), VisualPoint(7f, horizon), VisualPoint(7f, 3f), VisualPoint(-6f, 3f),
        light = DrillGradient(VisualPoint(0f, horizon), VisualPoint(0f, 1.08f), 0x116354, 0x103934))
    fun stripe(y: Float, alpha: Float) = line(VisualPoint(-6f, y), VisualPoint(7f, y), 0.006f, WHITE, alpha)
    stripe(horizon, 0.16f)
    stripe(0.765f, 0.20f)
    stripe(0.968f, 0.36f)
    for (side in listOf(-1f, 1f)) {
        line(VisualPoint(0.5f + side * 0.27f, horizon), VisualPoint(0.5f + side * 2.6f, 2f),
            0.008f, WHITE, 0.28f)
    }
}.shapes

// A light edge and a soft core model the volume of each moving segment.
// Slightly cooler colours separate the far limbs when the two sides overlap.
private class Fabric(val edge: Int, val body: Int, val shade: Int) {
    fun light(a: VisualPoint, b: VisualPoint) = DrillGradient(a, b, body, shade)
}

private val skin = Fabric(0xffdbab, 0xe7a06c, 0x984d39)
private val farSkin = Fabric(0xe8ae80, 0xb87451, 0x723e34)
private val jersey = Fabric(0xadffcd, 0x35ed92, 0x009266)
private val farSleeve = Fabric(0x4bed99, 0x15ba7c, 0x056953)
private val shorts = Fabric(0x496479, 0x203347, 0x0a1224)
private val sock = Fabric(0xfcffff, 0xdbf4f5, 0x7397aa)
private val farSock = Fabric(0xd5eded, 0x9ebcca, 0x4c7289)

/** Rounded ends keep the elbow and knee continuous throughout rotation. The
 * intermediate radius adds a calf or forearm contour without moving a joint. */
private fun DrillDrawing.segment(
    a: VisualPoint, b: VisualPoint, ra: Float, rb: Float, material: Fabric,
    belly: Float = (ra + rb) / 2, cuff: Boolean = false,
) {
    val axis = (b - a).unit()
    val normal = axis.normal()
    val side = normal * ra
    val end = normal * rb
    val mid = a.towards(b, 0.4f)
    val rad = normal * belly
    val light = material.light(mid - rad, mid + rad)
    // The cuff is cut square; skin and joints have rounded caps.
    if (cuff) {
        fill(material.edge, a - side, a - (side + axis * ra) * 0.71f, a - axis * ra,
            a + (side - axis * ra) * 0.71f, a + side, b + end, b - end, light = light)
    } else {
        fill(material.edge, a - side, a - (side + axis * ra) * 0.71f, a - axis * ra,
            a + (side - axis * ra) * 0.71f, a + side, mid + rad, b + end,
            b + (end + axis * rb) * 0.71f, b + axis * rb, b - (end - axis * rb) * 0.71f,
            b - end, mid - rad, light = light)
    }
}

private fun DrillDrawing.shadows(pose: SampledPose) {
    val f = pose.figure
    val ground = POSE_GROUND_Y + 0.019f
    val air = pose.airborneFactor
    val left = min(f.ankleL.x, min(f.ankleR.x, f.head.x))
    val right = max(f.ankleL.x, max(f.ankleR.x, f.head.x))
    val center = VisualPoint((left + right) / 2, ground)
    val radius = max(0.16f, (right - left) / 2 + 0.08f) * (1f - air * 0.34f)
    oval(center, radius * 1.15f, 0.037f, INK, 0.17f - air * 0.07f)
    oval(center, radius, 0.024f, INK, 0.33f - air * 0.20f)
    fun foot(ankle: VisualPoint, direction: Float, lift: Float) {
        val planted = (1f - (POSE_GROUND_Y - ankle.y - lift) * 16f).coerceIn(0f, 1f)
        if (planted > 0f) oval(VisualPoint(ankle.x + direction * 0.024f, ground),
            0.061f, 0.011f, INK, planted * 0.73f)
    }
    foot(f.ankleL, if (pose.sideOn) pose.facingSign else -pose.facingSign, 0f)
    foot(f.ankleR, pose.facingSign, pose.heelLift)
    pose.floorRipple?.let {
        val r = 0.04f + it.progress01 * 0.14f
        oval(VisualPoint(it.centerX, ground), r, r * 0.23f, MINT, (1f - it.progress01) * 0.8f, width = 0.009f)
    }
}

private fun DrillDrawing.leg(
    hip: VisualPoint, knee: VisualPoint, ankle: VisualPoint, facing: Float, near: Boolean, lift: Float,
) {
    val tone = if (near) skin else farSkin
    val white = if (near) sock else farSock
    segment(hip, knee, 0.037f, 0.022f, tone, belly = 0.034f)
    segment(knee, ankle, 0.021f, 0.012f, tone, belly = 0.025f)
    val hem = hip.towards(knee, 0.51f)
    segment(hip, hem, 0.044f, 0.039f, shorts, cuff = true)
    val seam = (knee - hip).unit().normal() * (0.031f * facing)
    line(hip - seam, hem - seam, 0.006f, MINT, if (near) 0.95f else 0.45f)

    segment(ankle, ankle.towards(knee, 0.33f), 0.014f, 0.019f, white, cuff = true)
    segment(ankle.towards(knee, 0.23f), ankle.towards(knee, 0.27f), 0.017f, 0.018f, shorts, cuff = true)
    // The toe remains planted when the heel comes up.
    val heel = ankle.offset(-0.016f * facing, 0.005f)
    val toe = ankle.offset((0.061f - lift * 0.42f) * facing, lift + 0.008f)
    val sole = (toe - heel).unit().normal() * (0.012f * facing)
    fill(white.edge, heel - sole * 1.4f, ankle.offset(0.016f * facing, -0.013f),
        heel.towards(toe, 0.66f) - sole, toe - sole * 0.65f, toe + sole * 0.44f,
        heel.towards(toe, 0.86f) + sole, heel + sole, light = white.light(heel - sole, heel + sole))
    line(heel + sole, toe + sole * 0.67f, 0.008f, if (near) MINT else 0x5db8a4)
    line(heel.towards(toe, 0.24f) + sole * 0.45f, heel.towards(toe, 0.47f) - sole * 0.67f, 0.008f, INK)
}

private fun DrillDrawing.upperArm(shoulder: VisualPoint, elbow: VisualPoint, near: Boolean) {
    segment(shoulder, elbow, 0.026f, 0.016f, if (near) skin else farSkin, belly = 0.024f)
    segment(shoulder, shoulder.towards(elbow, 0.42f), 0.032f, 0.029f,
        if (near) jersey else farSleeve, cuff = true)
}

private fun DrillDrawing.forearm(elbow: VisualPoint, hand: VisualPoint, near: Boolean) {
    val tone = if (near) skin else farSkin
    segment(elbow, hand, 0.016f, 0.011f, tone, belly = 0.018f)
    segment(hand.towards(elbow, 0.18f), hand.towards(elbow, 0.32f), 0.014f, 0.016f,
        if (near) sock else farSock, cuff = true)
    segment(hand.towards(elbow, 0.05f), hand, 0.014f, 0.017f, tone)
}

private fun DrillDrawing.shirt(f: PoseFigure, facing: Float) {
    val top = f.shoulderL.towards(f.shoulderR, 0.5f)
    val waist = f.hipL.towards(f.hipR, 0.5f)
    val up = (top - waist).unit()
    val across = up.normal() * facing
    // A torso-local frame also gives side-on and horizontal poses a ribcage.
    val shoulder = (f.shoulderR - f.shoulderL) * 0.5f
    val chest = across * 0.054f + shoulder * 0.48f
    val hem = across * 0.042f + (f.hipR - f.hipL) * 0.23f
    val rib = top.towards(waist, 0.35f)
    val collar = top + up * 0.026f
    val base = waist + up * 0.015f
    fill(jersey.edge, top - chest, collar - chest * 0.57f, collar + chest * 0.57f, top + chest,
        rib + chest * 0.88f, base + hem, waist, base - hem, rib - chest * 0.88f,
        light = jersey.light(rib - chest, rib + chest))
    fill(0x04745d, rib + chest * 0.88f, base + hem, base + hem * 0.42f, alpha = 0.70f)
    fill(WHITE, top - chest * 0.76f, rib - chest * 0.84f, base - hem * 0.5f, alpha = 0.28f)
    stroke(0x08614c, 0.012f, listOf(collar - across * 0.032f, top - up * 0.004f, collar + across * 0.032f))
    line(top - chest * 0.58f - up * 0.027f, top - chest * 0.35f - up * 0.027f, 0.009f, WHITE)
}

private fun DrillDrawing.head(f: PoseFigure, facing: Float) {
    val center = f.head
    // Follow the hand up for overhead shots. Keep the head aligned with the
    // spine for planks, hinges and supine work.
    val spine = (center - f.neck).unit()
    val gaze = if (f.racketTip == null) 0.56f else ((f.wristR.x - center.x) * facing * 7f).coerceIn(-1f, 1f)
    val tilt = ((center.y - f.wristR.y + 0.10f) * 3.5f).coerceIn(0f, 0.58f)
    val up = if (f.racketTip == null) spine else VisualPoint(spine.x * 0.45f - tilt * gaze * facing, -1f).unit()
    val right = up.normal() * facing
    fun local(x: Float, y: Float) = center + right * x + up * y
    segment(local(0f, 0.008f), local(0.011f * gaze, -0.027f), 0.043f, 0.031f, skin)
    dot(local(0.038f * gaze, -0.013f), 0.008f, 0xffbe88)
    dot(local(-0.017f * gaze, -0.005f), 0.009f, 0xde885d)
    val hair = local(-0.007f * gaze, 0.023f)
    segment(hair, local(-0.022f * gaze, 0.012f), 0.038f, 0.026f, shorts)
    fill(0x42566a, local(-0.045f, 0.02f), local(-0.027f, 0.053f), local(-0.014f, 0.05f),
        local(0.016f, 0.066f), local(0.012f, 0.055f), local(0.042f, 0.056f), local(0.036f, 0.023f),
        light = DrillGradient(local(-0.015f, 0.058f), local(0f, 0.022f), 0x203347, 0x0c1829))
    // Contrasting headband makes the head tilt readable at phone scale.
    stroke(WHITE, 0.011f, listOf(local(-0.041f, 0.015f), local(0f, 0.009f), local(0.04f, 0.015f)))
}

private fun DrillDrawing.racket(pose: SampledPose, tip: VisualPoint) {
    val hand = pose.figure.wristR
    val shaft = tip - hand
    val center = hand + shaft * 0.77f
    val length = shaft * 0.23f
    val breadth = shaft.normal() * 0.145f
    fun face(x: Float, y: Float) = center + length * x + breadth * y
    line(hand, hand + shaft * 0.55f, 0.009f, WHITE)
    line(hand - shaft * 0.067f, hand + shaft * 0.16f, 0.017f, MINT)
    dot(hand, 0.014f, 0xffbe88)
    val rim = List(21) {
        val angle = it * (kotlin.math.PI.toFloat() / 10f)
        face(cos(angle), sin(angle))
    }
    fill(MINT, *rim.toTypedArray(), alpha = 0.16f)
    for (i in -1..1) {
        val reach = if (i == 0) 1f else 0.86f
        line(face(i * 0.46f, -reach), face(i * 0.46f, reach), 0.004f, WHITE, 0.58f)
        line(face(-reach, i * 0.46f), face(reach, i * 0.46f), 0.004f, WHITE, 0.58f)
    }
    stroke(INK, 0.018f, rim)
    stroke(MINT, 0.010f, rim)
}

private fun DrillDrawing.shuttle(shuttle: PoseShuttle) {
    val p = shuttle.position
    val v = VisualPoint(cos(shuttle.velocityAngleRad), sin(shuttle.velocityAngleRad))
    val tail = p - v * 0.049f
    val wing = v.normal() * 0.023f
    val flash = shuttle.impactFlash
    if (flash > 0.02f) {
        val radius = 0.034f + (1f - flash) * 0.052f
        oval(p, radius, radius, GOLD, flash * 0.9f, width = 0.009f)
    }
    dot(p, 0.039f, GOLD, 0.23f * shuttle.alpha)
    fill(WHITE, p, tail + wing, tail + v * 0.007f, tail - wing, alpha = shuttle.alpha)
    line(p, tail, 0.005f, 0x828985, 0.84f * shuttle.alpha)
    dot(p, 0.020f, INK, 0.9f * shuttle.alpha)
    dot(p, 0.015f, GOLD, shuttle.alpha)
}

/** Paint back-to-front, preserving the authored contact point and equipment attachments. */
fun drillAthlete(pose: SampledPose): List<DrillShape> = DrillDrawing(practiceFloor).apply {
    val f = pose.figure
    val facing = pose.facingSign
    shadows(pose)
    val trail = pose.racketTrail
    for (i in 1 until trail.size) {
        val t = i.toFloat() / trail.lastIndex
        line(trail[i - 1], trail[i], 0.01f + t * 0.027f, MINT, 0.36f * t)
    }
    fun balancingArm() {
        upperArm(f.shoulderL, f.elbowL, near = false)
        forearm(f.elbowL, f.wristL, near = false)
    }
    if (f.racketTip == null) balancingArm()
    leg(f.hipL, f.kneeL, f.ankleL, if (pose.sideOn) facing else -facing, near = false, lift = 0f)
    segment(f.hipL, f.hipR, 0.04f, 0.04f, shorts)
    leg(f.hipR, f.kneeR, f.ankleR, facing, near = true, lift = pose.heelLift)
    val shoulder = f.shoulderL.towards(f.shoulderR, 0.5f)
    segment(shoulder, f.head, 0.026f, 0.02f, farSkin)
    shirt(f, facing)
    head(f, facing)
    // The balancing arm crosses the chest in the ready stance and on serves.
    if (f.racketTip != null) balancingArm()
    upperArm(f.shoulderR, f.elbowR, near = true)
    forearm(f.elbowR, f.wristR, near = true)
    for (s in pose.equipment) {
        if (s.start == s.end) {
            val r = s.width * 0.5f
            oval(s.start, r, r, WHITE, light = DrillGradient(s.start.offset(0f, -r), s.start.offset(0f, r), GOLD, 0xe18526))
        } else {
            line(s.start, s.end, s.width, if (s.accent) GOLD else 0xbdd5df)
        }
    }
    f.racketTip?.let { racket(pose, it) }
    pose.shuttle?.let { shuttle(it) }
}.shapes
