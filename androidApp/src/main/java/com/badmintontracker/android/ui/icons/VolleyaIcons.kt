package com.badmintontracker.android.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Lucide-style outlined icons inlined as [ImageVector]s so the app doesn't
 * pull in `androidx.compose.material:material-icons-extended` (~2-3 MB APK
 * cost). The sun, moon and info glyphs are taken verbatim from the web app
 * reference `badminton-tracker/src/views/LoginView.vue`; the match list's six
 * glyphs come from lucide-static 0.460.0, not the web app, which has none of
 * them.
 *
 * Stroke is a solid color so Icon's ColorFilter.tint can recolor it via
 * SrcIn — Color.Unspecified renders transparent and would not be tinted.
 */
object VolleyaIcons {
    val Sun: ImageVector by lazy { buildSun() }
    val Moon: ImageVector by lazy { buildMoon() }
    val Info: ImageVector by lazy { buildInfo() }
    // The empty-state glyphs, one per list that can have nothing in it. All
    // Lucide, all at Lucide's stock 2-unit stroke rather than the 2.5 the sun
    // and moon carry over from the web app: these are only ever drawn at 28dp
    // inside VolleyaEmptyState's disc, where the heavier line reads as a blob.
    val Trophy: ImageVector by lazy { buildLucide("VolleyaTrophy") { trophy() } }
    val Video: ImageVector by lazy { buildLucide("VolleyaVideo") { video() } }
    val ListOrdered: ImageVector by lazy { buildLucide("VolleyaListOrdered") { listOrdered() } }
    val Tag: ImageVector by lazy { buildLucide("VolleyaTag") { tag() } }
    // The scoring board's Edit score, drawn at 18dp beside the label like
    // VolleyaButton's leading icon, and the score editor's steppers. Lucide
    // 0.460.0's pencil, minus and plus at their stock stroke.
    val Pencil: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaPencil",
            "M21.174 6.812a1 1 0 0 0-3.986-3.987L3.842 16.174a2 2 0 0 0-.5.83l-1.321 4.352a.5.5 0 0 0 .623.622l4.353-1.32a2 2 0 0 0 .83-.497z",
            "m15 5 4 4",
        )
    }
    val Minus: ImageVector by lazy { buildLucideSvg("VolleyaMinus", "M5 12h14") }
    val Plus: ImageVector by lazy { buildLucideSvg("VolleyaPlus", "M5 12h14", "M12 5v14") }

    /** Lucide circle-plus: the Add match sheet's "New match", iOS's `plus.circle`. */
    val CirclePlus: ImageVector by lazy {
        buildLucideSvg("VolleyaCirclePlus", "M22 12a10 10 0 1 1-20 0a10 10 0 1 1 20 0", "M8 12h8", "M12 8v8")
    }

    /** Lucide download: the Add match sheet's "Import video", iOS's `square.and.arrow.down`. */
    val Download: ImageVector by lazy {
        buildLucideSvg("VolleyaDownload", "M12 15V3", "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4", "m7 10 5 5 5-5")
    }

    // The match list's status line: where a match's video is, then what
    // analysis it has. Lucide 0.460.0's own path strings (rects, lines and
    // circles rewritten as paths), parsed by Compose rather than hand-traced:
    // the flame and the cloud are arcs a transcription would get subtly wrong.
    /** On this phone. */
    val Smartphone: ImageVector by lazy {
        buildLucideSvg("VolleyaSmartphone", "M7 2h10a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2z", "M12 18h.01")
    }
    /** In the cloud. */
    val Cloud: ImageVector by lazy {
        buildLucideSvg("VolleyaCloud", "M17.5 19H9a7 7 0 1 1 6.71-9h1.79a4.5 4.5 0 1 1 0 9Z")
    }
    /** Rallies. */
    val Film: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaFilm",
            "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z",
            "M7 3v18", "M3 7.5h4", "M3 12h18", "M3 16.5h4", "M17 3v18", "M17 7.5h4", "M17 16.5h4",
        )
    }
    /** Heatmap. */
    val Flame: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaFlame",
            "M8.5 14.5A2.5 2.5 0 0 0 11 12c0-1.38-.5-2-1-3-1.072-2.143-.224-4.054 2-6 .5 2.5 2 4.9 4 6.5 " +
                "2 1.6 3 3.5 3 5.5a7 7 0 1 1-14 0c0-1.153.433-2.294 1-3a2.5 2.5 0 0 0 2.5 2.5z",
        )
    }
    /** Skeleton. */
    val PersonStanding: ImageVector by lazy {
        buildLucideSvg("VolleyaPersonStanding", "M13 5a1 1 0 1 1-2 0a1 1 0 1 1 2 0z", "m9 20 3-6 3 6", "m6 8 6 2 6-2", "M12 10v4")
    }
    /**
     * The match list's legend button: Lucide's info, a circle with an "i". Not
     * [Info], which despite its name is the alert "!" ErrorBanner draws.
     */
    val InfoCircle: ImageVector by lazy {
        buildLucideSvg("VolleyaInfoCircle", "M22 12a10 10 0 1 1-20 0a10 10 0 1 1 20 0z", "M12 16v-4", "M12 8h.01")
    }
    /** Score. */
    val Hash: ImageVector by lazy {
        buildLucideSvg("VolleyaHash", "M4 9h16", "M4 15h16", "M10 3 8 21", "M16 3l-2 18")
    }

    // Courtside icons (Lucide 24-unit viewport, 2-unit stroke).
    /** Orbit / 3D camera angle on ReplayCourt (`rotate.3d`). */
    val Rotate3D: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaRotate3D",
            "M16.466 7.5C15.643 4.237 13.952 2 12 2 9.239 2 7 6.477 7 12s2.239 10 5 10c.342 0 .677-.069 1-.2",
            "m15.194 13.707 3.814 1.86-1.86 3.814",
            "M19 15.57c-1.804.885-4.274 1.43-7 1.43-5.523 0-10-2.239-10-5s4.477-5 10-5c4.838 0 8.873 1.718 9.8 4",
        )
    }
    /** Playback settings & review controls (`slider.horizontal.3`). */
    val Sliders: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaSliders",
            "M21 4h-7", "M10 4H3",
            "M21 12h-9", "M8 12H3",
            "M21 20h-5", "M12 20H3",
            "M14 2v4", "M8 10v4", "M16 18v4",
        )
    }
    /** Base position heading (`scope` / Lucide `crosshair`). */
    val Target: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaTarget",
            "M22 12a10 10 0 1 1-20 0a10 10 0 1 1 20 0z",
            "M22 12h-4", "M6 12H2", "M12 6V2", "M12 22v-4",
            "M12 12h.01",
        )
    }
    /** Session plan heading (`timer`). */
    val Timer: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaTimer",
            "M10 2h4",
            "M12 14l3-3",
            "M20 14a8 8 0 1 1-16 0a8 8 0 1 1 16 0z",
        )
    }
    /** A drill session's beeps, on and off (Lucide `volume-2`, `volume-x`). */
    val VolumeOn: ImageVector by lazy {
        buildLucideSvg("VolleyaVolumeOn", SPEAKER, "M16 9a5 5 0 0 1 0 6", "M19.364 18.364a9 9 0 0 0 0-12.728")
    }
    val VolumeOff: ImageVector by lazy { buildLucideSvg("VolleyaVolumeOff", SPEAKER, "M22 9l-6 6", "M16 9l6 6") }

    /** All matches & Matches tab (`rectangle.stack` / Lucide `layers`). */
    val Stack: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaStack",
            "m12.83 2.18a2 2 0 0 0-1.66 0L2.6 6.08a1 1 0 0 0 0 1.83l8.58 3.91a2 2 0 0 0 1.66 0l8.58-3.9a1 1 0 0 0 0-1.83Z",
            "m22 17.65-9.17 4.16a2 2 0 0 1-1.66 0L2 17.65",
            "m22 12.65-9.17 4.16a2 2 0 0 1-1.66 0L2 12.65",
        )
    }
    /** Profile tab, player dialogs, account row (`person.crop.circle`). */
    val PersonCircle: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaPersonCircle",
            "M22 12a10 10 0 1 1-20 0a10 10 0 1 1 20 0z",
            "M18 20a6 6 0 0 0-12 0",
            "M16 10a4 4 0 1 1-8 0a4 4 0 1 1 8 0z",
        )
    }
    /** Join coach / Add player (`person.badge.plus`). */
    val PersonPlus: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaPersonPlus",
            "M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2",
            "M13 7a4 4 0 1 1-8 0a4 4 0 1 1 8 0z",
            "M19 8v6", "M22 11h-6",
        )
    }
    /** Movement summary / tracking pulse (`activity`). */
    val Activity: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaActivity",
            "M22 12h-2.48a2 2 0 0 0-1.93 1.46l-2.35 8.36a.25.25 0 0 1-.48 0L9.24 2.18a.25.25 0 0 0-.48 0l-2.35 8.36A2 2 0 0 1 4.49 12H2",
        )
    }
    /** Drills tab, player tracking, movement summary (`figure.badminton` shuttlecock). */
    val Badminton: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaBadminton",
            "M9 18a3 3 0 0 0 6 0",
            "M9 18h6",
            "M9 18 5 5",
            "M15 18 19 5",
            "M12 18V5",
            "M7.2 12h9.6",
            "M5 5c2.3-1.4 4.7-1.4 7 0 2.3-1.4 4.7-1.4 7 0",
        )
    }
    /** Points match glyph (`list.number`), sharing [ListOrdered]'s Lucide path. */
    val ListNumber: ImageVector get() = ListOrdered
    /** Video match glyph & ClipDetail heading (`play.rectangle`). */
    val PlayRect: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaPlayRect",
            "M4 4h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z",
            "m10 8.5 6 3.5-6 3.5Z",
        )
    }
    /** Analysis match glyph (`chart.bar`). */
    val ChartBar: ImageVector by lazy {
        buildLucideSvg("VolleyaChartBar", "M18 20V10", "M12 20V4", "M6 20v-6")
    }
    /** Coach notes & Add note heading (`square.and.pencil`). */
    val PencilSquare: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaPencilSquare",
            "M12 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7",
            "M18.375 2.625a2.121 2.121 0 0 1 3 3l-9.013 9.014a2 2 0 0 1-.853.505l-2.873.84a.5.5 0 0 1-.62-.62l.84-2.873a2 2 0 0 1 .506-.852z",
        )
    }
    /** Sign out in Settings (`rectangle.portrait.and.arrow.right`). */
    val Logout: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaLogout",
            "M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4",
            "m16 17 5-5-5-5",
            "M21 12H9",
        )
    }
    /** StandaloneReplay previous frame (`backward.frame.fill`). */
    val BackwardFrame: ImageVector by lazy {
        buildLucideSvg("VolleyaBackwardFrame", "M19 20 9 12l10-8v16z", "M5 19V5")
    }
    /** StandaloneReplay next frame (`forward.frame.fill`). */
    val ForwardFrame: ImageVector by lazy {
        buildLucideSvg("VolleyaForwardFrame", "M5 4l10 8-10 8V4z", "M19 5v14")
    }
    /** StandaloneReplay restart (`arrow.counterclockwise`). */
    val Restart: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaRestart",
            "M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8",
            "M3 3v5h5",
        )
    }
    /** Search field glyph (`magnifyingglass`). */
    val Search: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaSearch",
            "M19 11a8 8 0 1 1-16 0a8 8 0 1 1 16 0z",
            "m21 21-4.3-4.3",
        )
    }
    /** Clear / dismiss cross (`xmark`). */
    val Close: ImageVector by lazy {
        buildLucideSvg("VolleyaClose", "M18 6 6 18", "m6 6 12 12")
    }
    /** Share match heading (`square.and.arrow.up`). */
    val Share: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaShare",
            "M4 12v8a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-8",
            "m16 6-4-4-4 4",
            "M12 2v13",
        )
    }
    /** Playing hand dialog heading (`hand.raised`). */
    val Hand: ImageVector by lazy {
        buildLucideSvg(
            "VolleyaHand",
            "M18 11V6a2 2 0 0 0-2-2a2 2 0 0 0-2 2",
            "M14 10V4a2 2 0 0 0-2-2a2 2 0 0 0-2 2v2",
            "M10 10.5V6a2 2 0 0 0-2-2a2 2 0 0 0-2 2v8",
            "M18 8a2 2 0 1 1 4 0v6a8 8 0 0 1-8 8h-2c-2.8 0-4.5-.86-5.99-2.34l-3.6-3.6a2 2 0 0 1 2.83-2.82L7 15",
        )
    }

    // The transport glyphs, traced from the Rally Analysis mock's own SVGs:
    // 14-unit chevrons and steps at a 1.4 stroke, an 18-unit filled play and
    // pause. Kept as one family so the five buttons of the skeleton view's
    // transport row share a stroke weight.
    val ChevronsLeft: ImageVector by lazy { buildStroked("VolleyaChevronsLeft") { moveTo(8f, 3f); lineTo(3.5f, 7f); lineTo(8f, 11f); moveTo(12f, 3f); lineTo(7.5f, 7f); lineTo(12f, 11f) } }
    val ChevronsRight: ImageVector by lazy { buildStroked("VolleyaChevronsRight") { moveTo(6f, 3f); lineTo(10.5f, 7f); lineTo(6f, 11f); moveTo(2f, 3f); lineTo(6.5f, 7f); lineTo(2f, 11f) } }
    val StepBack: ImageVector by lazy { buildStroked("VolleyaStepBack") { moveTo(9.5f, 3f); lineTo(5.5f, 7f); lineTo(9.5f, 11f); moveTo(3.5f, 3f); lineTo(3.5f, 11f) } }
    val StepForward: ImageVector by lazy { buildStroked("VolleyaStepForward") { moveTo(4.5f, 3f); lineTo(8.5f, 7f); lineTo(4.5f, 11f); moveTo(10.5f, 3f); lineTo(10.5f, 11f) } }
    // Corner brackets pointing out, and in: the fullscreen toggle on the video card.
    val Maximize: ImageVector by lazy { buildStroked("VolleyaMaximize") { moveTo(2f, 5.5f); lineTo(2f, 2f); lineTo(5.5f, 2f); moveTo(8.5f, 2f); lineTo(12f, 2f); lineTo(12f, 5.5f); moveTo(12f, 8.5f); lineTo(12f, 12f); lineTo(8.5f, 12f); moveTo(5.5f, 12f); lineTo(2f, 12f); lineTo(2f, 8.5f) } }
    val Minimize: ImageVector by lazy { buildStroked("VolleyaMinimize") { moveTo(2f, 5.5f); lineTo(5.5f, 5.5f); lineTo(5.5f, 2f); moveTo(8.5f, 2f); lineTo(8.5f, 5.5f); lineTo(12f, 5.5f); moveTo(12f, 8.5f); lineTo(8.5f, 8.5f); lineTo(8.5f, 12f); moveTo(5.5f, 12f); lineTo(5.5f, 8.5f); lineTo(2f, 8.5f) } }
    /**
     * The settings gear: on the video card, where the speed chip used to be, and
     * on the list's title bar, where it opens Settings. Drawn rather than
     * imported for the reason at the top of this file, and computed rather than
     * traced: eight teeth are sixteen flanks, and a loop cannot get one of them
     * wrong. Same 14-unit, 1.4 stroke family as the video card's chips.
     */
    val Settings: ImageVector by lazy {
        buildStroked("VolleyaSettings") {
            val centre = 7f
            val tip = 5.9f
            val root = 4.4f
            fun at(radius: Float, degrees: Float): Pair<Float, Float> {
                val radians = Math.toRadians(degrees.toDouble())
                return centre + radius * kotlin.math.cos(radians).toFloat() to centre + radius * kotlin.math.sin(radians).toFloat()
            }
            for (tooth in 0 until 8) {
                val angle = tooth * 45f
                val points = listOf(at(root, angle - 14f), at(tip, angle - 8f), at(tip, angle + 8f), at(root, angle + 14f))
                points.forEachIndexed { index, (x, y) ->
                    if (tooth == 0 && index == 0) moveTo(x, y) else lineTo(x, y)
                }
            }
            close()
            // The hub, as two half turns: one arc cannot return to its own start.
            moveTo(centre + 1.9f, centre)
            arcTo(1.9f, 1.9f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = centre - 1.9f, y1 = centre)
            arcTo(1.9f, 1.9f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = centre + 1.9f, y1 = centre)
        }
    }
    /** The floating label window's title bar: a six-dot grip says "drag me", and a pair of chevrons folds it. */
    val Grip: ImageVector by lazy { buildStroked("VolleyaGrip") { for (x in listOf(5f, 9f)) for (y in listOf(3.5f, 7f, 10.5f)) { moveTo(x, y); lineTo(x + 0.01f, y) } } }
    val ChevronUp: ImageVector by lazy { buildStroked("VolleyaChevronUp") { moveTo(3f, 9f); lineTo(7f, 5f); lineTo(11f, 9f) } }
    val ChevronDown: ImageVector by lazy { buildStroked("VolleyaChevronDown") { moveTo(3f, 5f); lineTo(7f, 9f); lineTo(11f, 5f) } }
    /** Settings' Labels row, pointing at the screen it opens. */
    val ChevronRight: ImageVector by lazy { buildStroked("VolleyaChevronRight") { moveTo(5f, 3f); lineTo(9f, 7f); lineTo(5f, 11f) } }
    /** Two opposed arrows: the scoring board's "hand the serve across" mark. Same 14-unit, 1.4 stroke family. */
    val Swap: ImageVector by lazy { buildStroked("VolleyaSwap") { moveTo(2f, 4.5f); lineTo(12f, 4.5f); moveTo(9.5f, 2f); lineTo(12f, 4.5f); lineTo(9.5f, 7f); moveTo(12f, 9.5f); lineTo(2f, 9.5f); moveTo(4.5f, 7f); lineTo(2f, 9.5f); lineTo(4.5f, 12f) } }
    val Play: ImageVector by lazy { buildFilled("VolleyaPlay") { moveTo(5f, 3f); lineTo(15f, 9f); lineTo(5f, 15f); close() } }
    val Pause: ImageVector by lazy {
        buildFilled("VolleyaPause") {
            moveTo(4f, 3f); lineTo(7.5f, 3f); lineTo(7.5f, 15f); lineTo(4f, 15f); close()
            moveTo(10.5f, 3f); lineTo(14f, 3f); lineTo(14f, 15f); lineTo(10.5f, 15f); close()
        }
    }
}

/** A 14-unit outlined glyph in the mock's 1.4 stroke. The colour is a placeholder for Icon's tint. */
private fun buildStroked(name: String, pathData: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name = name, defaultWidth = 14.dp, defaultHeight = 14.dp, viewportWidth = 14f, viewportHeight = 14f)
        .apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.4f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = pathData,
            )
        }
        .build()

/** An 18-unit filled glyph. */
private fun buildFilled(name: String, pathData: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name = name, defaultWidth = 18.dp, defaultHeight = 18.dp, viewportWidth = 18f, viewportHeight = 18f)
        .apply { path(fill = SolidColor(Color.Black), pathBuilder = pathData) }
        .build()

private fun buildSun(): ImageVector = ImageVector.Builder(
    name = "VolleyaSun",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(
        fill = SolidColor(Color.Transparent),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2.5f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        // <circle cx="12" cy="12" r="5" />
        moveTo(7f, 12f)
        arcTo(
            horizontalEllipseRadius = 5f,
            verticalEllipseRadius = 5f,
            theta = 0f,
            isMoreThanHalf = false,
            isPositiveArc = true,
            x1 = 17f,
            y1 = 12f,
        )
        arcTo(
            horizontalEllipseRadius = 5f,
            verticalEllipseRadius = 5f,
            theta = 0f,
            isMoreThanHalf = false,
            isPositiveArc = true,
            x1 = 7f,
            y1 = 12f,
        )
        close()
        // 8 rays
        moveTo(12f, 1f); lineTo(12f, 3f)
        moveTo(12f, 21f); lineTo(12f, 23f)
        moveTo(4.22f, 4.22f); lineTo(5.64f, 5.64f)
        moveTo(18.36f, 18.36f); lineTo(19.78f, 19.78f)
        moveTo(1f, 12f); lineTo(3f, 12f)
        moveTo(21f, 12f); lineTo(23f, 12f)
        moveTo(4.22f, 19.78f); lineTo(5.64f, 18.36f)
        moveTo(18.36f, 5.64f); lineTo(19.78f, 4.22f)
    }
}.build()

private fun buildMoon(): ImageVector = ImageVector.Builder(
    name = "VolleyaMoon",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(
        fill = SolidColor(Color.Transparent),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2.5f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        // <path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z" />
        moveTo(21f, 12.79f)
        arcTo(
            horizontalEllipseRadius = 9f,
            verticalEllipseRadius = 9f,
            theta = 0f,
            isMoreThanHalf = true,
            isPositiveArc = true,
            x1 = 11.21f,
            y1 = 3f,
        )
        arcTo(
            horizontalEllipseRadius = 7f,
            verticalEllipseRadius = 7f,
            theta = 0f,
            isMoreThanHalf = false,
            isPositiveArc = false,
            x1 = 21f,
            y1 = 12.79f,
        )
        close()
    }
}.build()

private fun buildInfo(): ImageVector = ImageVector.Builder(
    name = "VolleyaInfo",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(
        fill = SolidColor(Color.Transparent),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2.5f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        // <circle cx="12" cy="12" r="10" />
        moveTo(2f, 12f)
        arcTo(
            horizontalEllipseRadius = 10f,
            verticalEllipseRadius = 10f,
            theta = 0f,
            isMoreThanHalf = false,
            isPositiveArc = true,
            x1 = 22f,
            y1 = 12f,
        )
        arcTo(
            horizontalEllipseRadius = 10f,
            verticalEllipseRadius = 10f,
            theta = 0f,
            isMoreThanHalf = false,
            isPositiveArc = true,
            x1 = 2f,
            y1 = 12f,
        )
        close()
        // <line x1="12" y1="8" x2="12" y2="12" />
        moveTo(12f, 8f); lineTo(12f, 12f)
        // <line x1="12" y1="16" x2="12.01" y2="16" />
        moveTo(12f, 16f); lineTo(12.01f, 16f)
    }
}.build()

/** A 24-unit outlined glyph in Lucide's 2 stroke. The colour is a placeholder for Icon's tint. */
private fun buildLucide(name: String, pathData: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = pathData,
            )
        }
        .build()

/**
 * [buildLucide] from Lucide's own path strings, one per SVG element. Compose's
 * parser handles the arcs and the implicit linetos after a moveto that some of
 * these rely on (see LucideGlyphsTest).
 */
private const val SPEAKER =
    "M11 4.702a.705.705 0 0 0-1.203-.498L6.413 7.587A1.4 1.4 0 0 1 5.416 8H3a1 1 0 0 0-1 1v6a1 1 0 0 0 1 1h2.416a1.4 1.4 0 0 1 .997.413l3.383 3.384A.705.705 0 0 0 11 19.298z"

private fun buildLucideSvg(name: String, vararg d: String): ImageVector =
    ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .apply {
            d.forEach { pathString ->
                addPath(
                    pathData = addPathNodes(pathString),
                    fill = SolidColor(Color.Transparent),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 2f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }
        .build()

private fun androidx.compose.ui.graphics.vector.PathBuilder.trophy() {
    // <path d="M6 9H4.5a2.5 2.5 0 0 1 0-5H6"/>
    moveTo(6f, 9f); lineTo(4.5f, 9f)
    arcToRelative(2.5f, 2.5f, 0f, false, true, 0f, -5f)
    lineTo(6f, 4f)
    // <path d="M18 9h1.5a2.5 2.5 0 0 0 0-5H18"/>
    moveTo(18f, 9f); lineTo(19.5f, 9f)
    arcToRelative(2.5f, 2.5f, 0f, false, false, 0f, -5f)
    lineTo(18f, 4f)
    // <path d="M4 22h16"/>
    moveTo(4f, 22f); lineTo(20f, 22f)
    // <path d="M10 14.66V17c0 .55-.47.98-.97 1.21C7.85 18.75 7 20.24 7 22"/>
    moveTo(10f, 14.66f); lineTo(10f, 17f)
    curveToRelative(0f, 0.55f, -0.47f, 0.98f, -0.97f, 1.21f)
    curveTo(7.85f, 18.75f, 7f, 20.24f, 7f, 22f)
    // <path d="M14 14.66V17c0 .55.47.98.97 1.21C16.15 18.75 17 20.24 17 22"/>
    moveTo(14f, 14.66f); lineTo(14f, 17f)
    curveToRelative(0f, 0.55f, 0.47f, 0.98f, 0.97f, 1.21f)
    curveTo(16.15f, 18.75f, 17f, 20.24f, 17f, 22f)
    // <path d="M18 2H6v7a6 6 0 0 0 12 0V2Z"/>
    moveTo(18f, 2f); lineTo(6f, 2f); lineTo(6f, 9f)
    arcToRelative(6f, 6f, 0f, false, false, 12f, 0f)
    lineTo(18f, 2f)
    close()
}

private fun androidx.compose.ui.graphics.vector.PathBuilder.video() {
    // <path d="m16 13 5.223 3.482a.5.5 0 0 0 .777-.416V7.87a.5.5 0 0 0-.752-.432L16 10.5"/>
    moveTo(16f, 13f); lineToRelative(5.223f, 3.482f)
    arcToRelative(0.5f, 0.5f, 0f, false, false, 0.777f, -0.416f)
    lineTo(22f, 7.87f)
    arcToRelative(0.5f, 0.5f, 0f, false, false, -0.752f, -0.432f)
    lineTo(16f, 10.5f)
    // <rect x="2" y="6" width="14" height="12" rx="2"/>
    moveTo(4f, 6f); lineTo(14f, 6f)
    arcToRelative(2f, 2f, 0f, false, true, 2f, 2f)
    lineTo(16f, 16f)
    arcToRelative(2f, 2f, 0f, false, true, -2f, 2f)
    lineTo(4f, 18f)
    arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
    lineTo(2f, 8f)
    arcToRelative(2f, 2f, 0f, false, true, 2f, -2f)
    close()
}

private fun androidx.compose.ui.graphics.vector.PathBuilder.listOrdered() {
    // <path d="M10 12h11"/><path d="M10 18h11"/><path d="M10 6h11"/>
    moveTo(10f, 12f); lineTo(21f, 12f)
    moveTo(10f, 18f); lineTo(21f, 18f)
    moveTo(10f, 6f); lineTo(21f, 6f)
    // <path d="M4 10h2"/><path d="M4 6h1v4"/>
    moveTo(4f, 10f); lineTo(6f, 10f)
    moveTo(4f, 6f); lineTo(5f, 6f); lineTo(5f, 10f)
    // <path d="M6 18H4c0-1 2-2 2-3s-1-1.5-2-1"/>
    moveTo(6f, 18f); lineTo(4f, 18f)
    curveToRelative(0f, -1f, 2f, -2f, 2f, -3f)
    reflectiveCurveToRelative(-1f, -1.5f, -2f, -1f)
}

private fun androidx.compose.ui.graphics.vector.PathBuilder.tag() {
    // <path d="M12.586 2.586A2 2 0 0 0 11.172 2H4a2 2 0 0 0-2 2v7.172a2 2 0 0 0 .586 1.414
    //          l8.704 8.704a2.426 2.426 0 0 0 3.42 0l6.58-6.58a2.426 2.426 0 0 0 0-3.42z"/>
    moveTo(12.586f, 2.586f)
    arcTo(2f, 2f, 0f, false, false, 11.172f, 2f)
    lineTo(4f, 2f)
    arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
    lineTo(2f, 11.172f)
    arcToRelative(2f, 2f, 0f, false, false, 0.586f, 1.414f)
    lineToRelative(8.704f, 8.704f)
    arcToRelative(2.426f, 2.426f, 0f, false, false, 3.42f, 0f)
    lineToRelative(6.58f, -6.58f)
    arcToRelative(2.426f, 2.426f, 0f, false, false, 0f, -3.42f)
    close()
    // <circle cx="7.5" cy="7.5" r=".5"/>: with the 2-unit stroke this is the
    // tag's eyelet dot.
    moveTo(7f, 7.5f)
    arcTo(0.5f, 0.5f, 0f, true, true, 8f, 7.5f)
    arcTo(0.5f, 0.5f, 0f, true, true, 7f, 7.5f)
    close()
}
