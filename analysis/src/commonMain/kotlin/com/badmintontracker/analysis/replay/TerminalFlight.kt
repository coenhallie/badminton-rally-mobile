package com.badmintontracker.analysis.replay

import kotlin.math.abs
import kotlin.math.hypot

/** A shorter player's raised wrist can be below 1.45 m. Require tighter racket
 * alignment in that case, both at the player's depth and at the fitted contact. */
private fun ReplayPoint.overheadReach(hit: ReplayPoint): Double {
    val reach = distance(hit)
    if (y >= 1.45) return reach
    if (y >= 1.30 && hit.y in 1.9..3.5 && abs(x - hit.x) <= .40 && reach < .75) return reach
    return Double.POSITIVE_INFINITY
}

/** Only retry rejected ends of uninterrupted observation runs. Do not relax the flight solver. */
internal fun ReplayCamera.recoverTerminal(samples: List<Observation>): List<Flight> {
    if (samples.size < 16 || samples.last().time - samples.first().time !in .6..3.2) return emptyList()
    for (i in 1 until samples.size) {
        val dt = samples[i].time - samples[i-1].time
        if (dt <= 0 || dt > MAX_GAP) return emptyList()
    }
    val last = samples.lastIndex
    val a = samples[last-2].pixel
    val b = samples[last-1].pixel
    val c = samples[last].pixel
    // A short upward reversal after a sustained descent can be the first
    // observation after floor contact. Keep only the incoming observations.
    if (b.y - a.y > 8 * scale && b.y - c.y > 5 * scale &&
        hypot(c.x-b.x, c.y-b.y) < 40 * scale &&
        (last-4 until last-1).all { samples[it].pixel.y < samples[it+1].pixel.y }) {
        val incoming = fit(samples.dropLast(1))
        if (incoming != null && incoming.path.last().point.y <= .25 && incoming.pixelError <= 5 * scale) {
            val p = project(incoming.path.last().point)
            if (p != null && hypot(p.x-b.x, p.y-b.y) <= 15 * scale) return listOf(incoming)
        }
    }

    // A return towards the camera can leave the image velocity almost
    // unchanged. Contact can occur just before the nearest wrist sample.
    // Bound the work to this instant and its immediately preceding frame.
    fun reach(i: Int): Double {
        val s = samples[i]
        if (s.wrists.isEmpty() || s.time - samples.first().time < .35 ||
            samples.last().time - s.time < .3) return Double.POSITIVE_INFINITY
        var best = Double.POSITIVE_INFINITY
        for ((pixel, foot) in s.wrists) {
            val hit = atDepth(s.pixel, foot.z) ?: continue
            if (hit.y !in 1.9..3.5 || abs(hit.x - foot.x) > 1.25) continue
            val wrist = atDepth(pixel, foot.z) ?: continue
            best = minOf(best, wrist.overheadReach(hit))
        }
        return best
    }
    val cut = (7 until samples.size-7).minByOrNull(::reach) ?: return emptyList()
    if (reach(cut) >= .85) return emptyList()
    val pair = fitReturn(samples, cut)
    if (pair.isNotEmpty() || cut == 7 || samples[cut].time - samples[cut-1].time > .05 ||
        reach(cut-1) >= .85) return pair
    return fitReturn(samples, cut-1)
}

private fun ReplayCamera.fitReturn(samples: List<Observation>, cut: Int): List<Flight> {
    val first = samples.subList(0, cut+1)
    val second = samples.subList(cut, samples.size)
    val incoming = fit(first) ?: return emptyList()
    val outgoing = fit(second) ?: return emptyList()
    val left = incoming.path.last().point
    val right = outgoing.path.first().point
    if (left.z * right.z <= 0 || left.distance(right) > 1.5) return emptyList()
    val hit = samples[cut]
    val contact = atDepth(hit.pixel, (left.z + right.z) / 2) ?: return emptyList()
    val nearby = hit.wrists.any { (pixel, foot) ->
        val wrist = atDepth(pixel, contact.z)
        foot.z * contact.z > 0 && foot.distance(contact.copy(y = 0.0)) <= 1.8 &&
            wrist != null && wrist.overheadReach(contact) < .85
    }
    if (!nearby) return emptyList()
    // The two independent fits agreed on a side and a neighbourhood. Check
    // that both still cross the net after imposing the same contact.
    val constrained = hit.copy(contact = contact)
    val before = fit(first.dropLast(1) + constrained) ?: return emptyList()
    val after = fit(listOf(constrained) + second.drop(1)) ?: return emptyList()
    val end = before.path.last().point
    val start = after.path.first().point
    if (end.distance(start) > .45 || end.distance(contact) > .45 || start.distance(contact) > .45 ||
        before.pixelError > 6 * scale || after.pixelError > 6 * scale) return emptyList()
    return listOf(before, after)
}
