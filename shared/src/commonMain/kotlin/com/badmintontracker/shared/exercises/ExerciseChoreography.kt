package com.badmintontracker.shared.exercises

// --- On-court athletic pose keyframes (right-handed default; mirrored automatically for left-handed) ---

private val readyStance = PoseFigure(
    head = VisualPoint(0.46f, 0.26f),
    neck = VisualPoint(0.45f, 0.33f),
    shoulderL = VisualPoint(0.38f, 0.35f),
    shoulderR = VisualPoint(0.51f, 0.35f),
    elbowL = VisualPoint(0.31f, 0.45f),
    elbowR = VisualPoint(0.59f, 0.45f),
    wristL = VisualPoint(0.39f, 0.40f),
    wristR = VisualPoint(0.66f, 0.37f),
    hipL = VisualPoint(0.38f, 0.56f),
    hipR = VisualPoint(0.49f, 0.56f),
    kneeL = VisualPoint(0.32f, 0.71f),
    kneeR = VisualPoint(0.56f, 0.71f),
    ankleL = VisualPoint(0.28f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.57f, POSE_GROUND_Y),
    racketTip = VisualPoint(0.77f, 0.21f),
)

private val splitStepHop = PoseFigure(
    head = VisualPoint(0.46f, 0.22f),
    neck = VisualPoint(0.45f, 0.29f),
    shoulderL = VisualPoint(0.38f, 0.31f),
    shoulderR = VisualPoint(0.51f, 0.31f),
    elbowL = VisualPoint(0.29f, 0.40f),
    elbowR = VisualPoint(0.59f, 0.41f),
    wristL = VisualPoint(0.36f, 0.34f),
    wristR = VisualPoint(0.67f, 0.33f),
    hipL = VisualPoint(0.38f, 0.52f),
    hipR = VisualPoint(0.49f, 0.52f),
    kneeL = VisualPoint(0.31f, 0.67f),
    kneeR = VisualPoint(0.56f, 0.67f),
    ankleL = VisualPoint(0.26f, 0.83f),
    ankleR = VisualPoint(0.60f, 0.83f),
    racketTip = VisualPoint(0.78f, 0.17f),
)

private val forecourtLunge = PoseFigure(
    head = VisualPoint(0.56f, 0.34f),
    neck = VisualPoint(0.53f, 0.40f),
    shoulderL = VisualPoint(0.45f, 0.42f),
    shoulderR = VisualPoint(0.57f, 0.41f),
    elbowL = VisualPoint(0.34f, 0.44f),
    elbowR = VisualPoint(0.67f, 0.42f),
    wristL = VisualPoint(0.24f, 0.40f),
    wristR = VisualPoint(0.76f, 0.39f),
    hipL = VisualPoint(0.43f, 0.62f),
    hipR = VisualPoint(0.52f, 0.63f),
    kneeL = VisualPoint(0.34f, 0.76f),
    kneeR = VisualPoint(0.69f, 0.69f),
    ankleL = VisualPoint(0.24f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.71f, POSE_GROUND_Y),
    racketTip = VisualPoint(0.93f, 0.30f),
)

private val overheadLoad = PoseFigure(
    head = VisualPoint(0.44f, 0.27f),
    neck = VisualPoint(0.44f, 0.34f),
    shoulderL = VisualPoint(0.39f, 0.35f),
    shoulderR = VisualPoint(0.51f, 0.37f),
    elbowL = VisualPoint(0.34f, 0.25f),
    elbowR = VisualPoint(0.62f, 0.32f),
    wristL = VisualPoint(0.38f, 0.15f),
    wristR = VisualPoint(0.64f, 0.21f),
    hipL = VisualPoint(0.39f, 0.57f),
    hipR = VisualPoint(0.49f, 0.58f),
    kneeL = VisualPoint(0.34f, 0.72f),
    kneeR = VisualPoint(0.55f, 0.73f),
    ankleL = VisualPoint(0.28f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.57f, POSE_GROUND_Y),
    racketTip = VisualPoint(0.50f, 0.10f),
)

private val overheadStrike = PoseFigure(
    head = VisualPoint(0.48f, 0.23f),
    neck = VisualPoint(0.47f, 0.30f),
    shoulderL = VisualPoint(0.42f, 0.36f),
    shoulderR = VisualPoint(0.54f, 0.31f),
    elbowL = VisualPoint(0.35f, 0.46f),
    elbowR = VisualPoint(0.59f, 0.23f),
    wristL = VisualPoint(0.42f, 0.53f),
    wristR = VisualPoint(0.62f, 0.15f),
    hipL = VisualPoint(0.39f, 0.55f),
    hipR = VisualPoint(0.49f, 0.54f),
    kneeL = VisualPoint(0.34f, 0.71f),
    kneeR = VisualPoint(0.55f, 0.71f),
    ankleL = VisualPoint(0.28f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.57f, POSE_GROUND_Y),
    racketTip = VisualPoint(0.75f, 0.02f),
)

private val wideSidelineLunge = PoseFigure(
    head = VisualPoint(0.56f, 0.33f),
    neck = VisualPoint(0.53f, 0.40f),
    shoulderL = VisualPoint(0.45f, 0.42f),
    shoulderR = VisualPoint(0.58f, 0.42f),
    elbowL = VisualPoint(0.34f, 0.44f),
    elbowR = VisualPoint(0.68f, 0.46f),
    wristL = VisualPoint(0.24f, 0.41f),
    wristR = VisualPoint(0.77f, 0.43f),
    hipL = VisualPoint(0.45f, 0.61f),
    hipR = VisualPoint(0.55f, 0.62f),
    kneeL = VisualPoint(0.36f, 0.76f),
    kneeR = VisualPoint(0.70f, 0.71f),
    ankleL = VisualPoint(0.27f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.75f, POSE_GROUND_Y),
    racketTip = VisualPoint(0.95f, 0.37f),
)

private val chinaJumpAirborne = PoseFigure(
    head = VisualPoint(0.56f, 0.18f),
    neck = VisualPoint(0.55f, 0.25f),
    shoulderL = VisualPoint(0.47f, 0.28f),
    shoulderR = VisualPoint(0.62f, 0.25f),
    elbowL = VisualPoint(0.37f, 0.34f),
    elbowR = VisualPoint(0.72f, 0.21f),
    wristL = VisualPoint(0.31f, 0.41f),
    wristR = VisualPoint(0.78f, 0.17f),
    hipL = VisualPoint(0.47f, 0.47f),
    hipR = VisualPoint(0.57f, 0.47f),
    kneeL = VisualPoint(0.37f, 0.61f),
    kneeR = VisualPoint(0.67f, 0.59f),
    ankleL = VisualPoint(0.28f, 0.75f),
    ankleR = VisualPoint(0.74f, 0.74f),
    racketTip = VisualPoint(0.93f, 0.10f),
)

private val scissorKickAirborne = PoseFigure(
    head = VisualPoint(0.45f, 0.23f),
    neck = VisualPoint(0.46f, 0.30f),
    shoulderL = VisualPoint(0.39f, 0.32f),
    shoulderR = VisualPoint(0.52f, 0.29f),
    elbowL = VisualPoint(0.32f, 0.43f),
    elbowR = VisualPoint(0.45f, 0.20f),
    wristL = VisualPoint(0.36f, 0.50f),
    wristR = VisualPoint(0.38f, 0.15f),
    hipL = VisualPoint(0.44f, 0.51f),
    hipR = VisualPoint(0.53f, 0.50f),
    kneeL = VisualPoint(0.45f, 0.65f),
    kneeR = VisualPoint(0.54f, 0.65f),
    ankleL = VisualPoint(0.50f, 0.79f),
    ankleR = VisualPoint(0.48f, 0.78f),
    racketTip = VisualPoint(0.23f, 0.04f),
)

private val jumpSmashTuck = PoseFigure(
    head = VisualPoint(0.44f, 0.19f),
    neck = VisualPoint(0.44f, 0.26f),
    shoulderL = VisualPoint(0.38f, 0.27f),
    shoulderR = VisualPoint(0.50f, 0.29f),
    elbowL = VisualPoint(0.34f, 0.18f),
    elbowR = VisualPoint(0.61f, 0.24f),
    wristL = VisualPoint(0.39f, 0.09f),
    wristR = VisualPoint(0.61f, 0.14f),
    hipL = VisualPoint(0.39f, 0.49f),
    hipR = VisualPoint(0.49f, 0.50f),
    kneeL = VisualPoint(0.35f, 0.63f),
    kneeR = VisualPoint(0.56f, 0.62f),
    ankleL = VisualPoint(0.42f, 0.76f),
    ankleR = VisualPoint(0.62f, 0.75f),
    racketTip = VisualPoint(0.45f, 0.06f),
)

private val jumpSmashStrike = PoseFigure(
    head = VisualPoint(0.49f, 0.19f),
    neck = VisualPoint(0.47f, 0.26f),
    shoulderL = VisualPoint(0.40f, 0.32f),
    shoulderR = VisualPoint(0.54f, 0.28f),
    elbowL = VisualPoint(0.35f, 0.42f),
    elbowR = VisualPoint(0.61f, 0.20f),
    wristL = VisualPoint(0.44f, 0.47f),
    wristR = VisualPoint(0.68f, 0.14f),
    hipL = VisualPoint(0.38f, 0.50f),
    hipR = VisualPoint(0.48f, 0.49f),
    kneeL = VisualPoint(0.35f, 0.64f),
    kneeR = VisualPoint(0.56f, 0.62f),
    ankleL = VisualPoint(0.30f, 0.77f),
    ankleR = VisualPoint(0.62f, 0.75f),
    racketTip = VisualPoint(0.83f, 0.04f),
)

private val backhandRearLoad = PoseFigure(
    head = VisualPoint(0.42f, 0.27f),
    neck = VisualPoint(0.44f, 0.34f),
    shoulderL = VisualPoint(0.41f, 0.36f),
    shoulderR = VisualPoint(0.49f, 0.33f),
    elbowL = VisualPoint(0.53f, 0.46f),
    elbowR = VisualPoint(0.37f, 0.29f),
    wristL = VisualPoint(0.61f, 0.53f),
    wristR = VisualPoint(0.32f, 0.37f),
    hipL = VisualPoint(0.41f, 0.57f),
    hipR = VisualPoint(0.48f, 0.57f),
    kneeL = VisualPoint(0.32f, 0.71f),
    kneeR = VisualPoint(0.55f, 0.71f),
    ankleL = VisualPoint(0.27f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.59f, POSE_GROUND_Y),
    racketTip = VisualPoint(0.20f, 0.23f),
)

private val backhandRearWhip = PoseFigure(
    head = VisualPoint(0.42f, 0.25f),
    neck = VisualPoint(0.43f, 0.32f),
    shoulderL = VisualPoint(0.40f, 0.38f),
    shoulderR = VisualPoint(0.47f, 0.33f),
    elbowL = VisualPoint(0.50f, 0.45f),
    elbowR = VisualPoint(0.36f, 0.25f),
    wristL = VisualPoint(0.59f, 0.51f),
    wristR = VisualPoint(0.29f, 0.17f),
    hipL = VisualPoint(0.41f, 0.56f),
    hipR = VisualPoint(0.48f, 0.57f),
    kneeL = VisualPoint(0.32f, 0.71f),
    kneeR = VisualPoint(0.55f, 0.71f),
    ankleL = VisualPoint(0.27f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.59f, POSE_GROUND_Y),
    racketTip = VisualPoint(0.16f, 0.04f),
)

private val lowDefenceCrouch = PoseFigure(
    head = VisualPoint(0.46f, 0.33f),
    neck = VisualPoint(0.45f, 0.40f),
    shoulderL = VisualPoint(0.37f, 0.43f),
    shoulderR = VisualPoint(0.52f, 0.43f),
    elbowL = VisualPoint(0.30f, 0.53f),
    elbowR = VisualPoint(0.59f, 0.53f),
    wristL = VisualPoint(0.38f, 0.59f),
    wristR = VisualPoint(0.66f, 0.58f),
    hipL = VisualPoint(0.37f, 0.63f),
    hipR = VisualPoint(0.51f, 0.63f),
    kneeL = VisualPoint(0.30f, 0.74f),
    kneeR = VisualPoint(0.61f, 0.74f),
    ankleL = VisualPoint(0.25f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.65f, POSE_GROUND_Y),
    racketTip = VisualPoint(0.84f, 0.51f),
)

private val lowDefenceLift = PoseFigure(
    head = VisualPoint(0.50f, 0.29f),
    neck = VisualPoint(0.49f, 0.36f),
    shoulderL = VisualPoint(0.42f, 0.39f),
    shoulderR = VisualPoint(0.57f, 0.39f),
    elbowL = VisualPoint(0.35f, 0.49f),
    elbowR = VisualPoint(0.66f, 0.46f),
    wristL = VisualPoint(0.31f, 0.56f),
    wristR = VisualPoint(0.75f, 0.39f),
    hipL = VisualPoint(0.40f, 0.60f),
    hipR = VisualPoint(0.53f, 0.60f),
    kneeL = VisualPoint(0.33f, 0.73f),
    kneeR = VisualPoint(0.63f, 0.73f),
    ankleL = VisualPoint(0.25f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.69f, POSE_GROUND_Y),
    racketTip = VisualPoint(0.90f, 0.27f),
)

private val flatDrivePunch = PoseFigure(
    head = VisualPoint(0.47f, 0.26f),
    neck = VisualPoint(0.46f, 0.33f),
    shoulderL = VisualPoint(0.39f, 0.36f),
    shoulderR = VisualPoint(0.53f, 0.35f),
    elbowL = VisualPoint(0.34f, 0.46f),
    elbowR = VisualPoint(0.64f, 0.38f),
    wristL = VisualPoint(0.40f, 0.44f),
    wristR = VisualPoint(0.74f, 0.34f),
    hipL = VisualPoint(0.38f, 0.56f),
    hipR = VisualPoint(0.49f, 0.56f),
    kneeL = VisualPoint(0.32f, 0.71f),
    kneeR = VisualPoint(0.56f, 0.71f),
    ankleL = VisualPoint(0.28f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.57f, POSE_GROUND_Y),
    racketTip = VisualPoint(0.93f, 0.30f),
)

private val bodyDeflectBackhand = PoseFigure(
    head = VisualPoint(0.46f, 0.30f),
    neck = VisualPoint(0.45f, 0.37f),
    shoulderL = VisualPoint(0.39f, 0.40f),
    shoulderR = VisualPoint(0.51f, 0.40f),
    elbowL = VisualPoint(0.34f, 0.51f),
    elbowR = VisualPoint(0.49f, 0.51f),
    wristL = VisualPoint(0.40f, 0.58f),
    wristR = VisualPoint(0.39f, 0.47f),
    hipL = VisualPoint(0.38f, 0.61f),
    hipR = VisualPoint(0.50f, 0.61f),
    kneeL = VisualPoint(0.30f, 0.74f),
    kneeR = VisualPoint(0.60f, 0.74f),
    ankleL = VisualPoint(0.25f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.65f, POSE_GROUND_Y),
    racketTip = VisualPoint(0.22f, 0.39f),
)

private val wideReachLow = PoseFigure(
    head = VisualPoint(0.57f, 0.40f),
    neck = VisualPoint(0.55f, 0.46f),
    shoulderL = VisualPoint(0.47f, 0.49f),
    shoulderR = VisualPoint(0.63f, 0.50f),
    elbowL = VisualPoint(0.34f, 0.48f),
    elbowR = VisualPoint(0.72f, 0.58f),
    wristL = VisualPoint(0.22f, 0.44f),
    wristR = VisualPoint(0.78f, 0.66f),
    hipL = VisualPoint(0.44f, 0.65f),
    hipR = VisualPoint(0.54f, 0.66f),
    kneeL = VisualPoint(0.31f, 0.77f),
    kneeR = VisualPoint(0.70f, 0.74f),
    ankleL = VisualPoint(0.16f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.75f, POSE_GROUND_Y),
    racketTip = VisualPoint(0.95f, 0.60f),
)

private val netSpinTouch = PoseFigure(
    head = VisualPoint(0.56f, 0.31f),
    neck = VisualPoint(0.53f, 0.38f),
    shoulderL = VisualPoint(0.45f, 0.41f),
    shoulderR = VisualPoint(0.57f, 0.39f),
    elbowL = VisualPoint(0.34f, 0.44f),
    elbowR = VisualPoint(0.67f, 0.37f),
    wristL = VisualPoint(0.24f, 0.42f),
    wristR = VisualPoint(0.76f, 0.33f),
    hipL = VisualPoint(0.43f, 0.61f),
    hipR = VisualPoint(0.52f, 0.62f),
    kneeL = VisualPoint(0.34f, 0.76f),
    kneeR = VisualPoint(0.69f, 0.69f),
    ankleL = VisualPoint(0.24f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.71f, POSE_GROUND_Y),
    racketTip = VisualPoint(0.95f, 0.30f),
)

private val serveReady = PoseFigure(
    head = VisualPoint(0.43f, 0.22f),
    neck = VisualPoint(0.42f, 0.29f),
    shoulderL = VisualPoint(0.38f, 0.31f),
    shoulderR = VisualPoint(0.48f, 0.32f),
    elbowL = VisualPoint(0.52f, 0.36f),
    elbowR = VisualPoint(0.53f, 0.43f),
    wristL = VisualPoint(0.67f, 0.41f),
    wristR = VisualPoint(0.57f, 0.51f),
    hipL = VisualPoint(0.38f, 0.53f),
    hipR = VisualPoint(0.47f, 0.53f),
    kneeL = VisualPoint(0.36f, 0.70f),
    kneeR = VisualPoint(0.52f, 0.70f),
    ankleL = VisualPoint(0.32f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.54f, POSE_GROUND_Y),
    racketTip = VisualPoint(0.45f, 0.65f),
)

private val serveFlickFinish = PoseFigure(
    head = VisualPoint(0.44f, 0.22f),
    neck = VisualPoint(0.43f, 0.29f),
    shoulderL = VisualPoint(0.38f, 0.32f),
    shoulderR = VisualPoint(0.49f, 0.32f),
    elbowL = VisualPoint(0.39f, 0.43f),
    elbowR = VisualPoint(0.56f, 0.41f),
    wristL = VisualPoint(0.43f, 0.51f),
    wristR = VisualPoint(0.62f, 0.47f),
    hipL = VisualPoint(0.38f, 0.53f),
    hipR = VisualPoint(0.47f, 0.53f),
    kneeL = VisualPoint(0.36f, 0.70f),
    kneeR = VisualPoint(0.52f, 0.70f),
    ankleL = VisualPoint(0.32f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.54f, POSE_GROUND_Y),
    racketTip = VisualPoint(0.80f, 0.52f),
)

private val receiveStance = PoseFigure(
    head = VisualPoint(0.52f, 0.26f),
    neck = VisualPoint(0.51f, 0.33f),
    shoulderL = VisualPoint(0.43f, 0.36f),
    shoulderR = VisualPoint(0.59f, 0.35f),
    elbowL = VisualPoint(0.37f, 0.45f),
    elbowR = VisualPoint(0.67f, 0.36f),
    wristL = VisualPoint(0.44f, 0.41f),
    wristR = VisualPoint(0.71f, 0.28f),
    hipL = VisualPoint(0.44f, 0.56f),
    hipR = VisualPoint(0.54f, 0.56f),
    kneeL = VisualPoint(0.37f, 0.72f),
    kneeR = VisualPoint(0.62f, 0.72f),
    ankleL = VisualPoint(0.32f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.65f, POSE_GROUND_Y),
    racketTip = VisualPoint(0.82f, 0.14f),
)

// --- Off-court athletic pose keyframes (no racket) ---

private val splitSquatTop = PoseFigure(
    head = VisualPoint(0.49f, 0.18f),
    neck = VisualPoint(0.49f, 0.25f),
    shoulderL = VisualPoint(0.45f, 0.28f),
    shoulderR = VisualPoint(0.53f, 0.28f),
    elbowL = VisualPoint(0.42f, 0.41f),
    elbowR = VisualPoint(0.56f, 0.41f),
    wristL = VisualPoint(0.45f, 0.50f),
    wristR = VisualPoint(0.53f, 0.50f),
    hipL = VisualPoint(0.46f, 0.50f),
    hipR = VisualPoint(0.52f, 0.50f),
    kneeL = VisualPoint(0.37f, 0.69f),
    kneeR = VisualPoint(0.63f, 0.68f),
    ankleL = VisualPoint(0.25f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.68f, POSE_GROUND_Y),
)

private val splitSquatBottom = PoseFigure(
    head = VisualPoint(0.50f, 0.32f),
    neck = VisualPoint(0.50f, 0.39f),
    shoulderL = VisualPoint(0.46f, 0.42f),
    shoulderR = VisualPoint(0.54f, 0.42f),
    elbowL = VisualPoint(0.43f, 0.54f),
    elbowR = VisualPoint(0.57f, 0.54f),
    wristL = VisualPoint(0.46f, 0.62f),
    wristR = VisualPoint(0.54f, 0.62f),
    hipL = VisualPoint(0.46f, 0.64f),
    hipR = VisualPoint(0.53f, 0.64f),
    kneeL = VisualPoint(0.40f, 0.81f),
    kneeR = VisualPoint(0.68f, 0.67f),
    ankleL = VisualPoint(0.25f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.68f, POSE_GROUND_Y),
)

private val boundLeft = PoseFigure(
    head = VisualPoint(0.35f, 0.27f),
    neck = VisualPoint(0.35f, 0.34f),
    shoulderL = VisualPoint(0.28f, 0.37f),
    shoulderR = VisualPoint(0.42f, 0.36f),
    elbowL = VisualPoint(0.22f, 0.48f),
    elbowR = VisualPoint(0.49f, 0.45f),
    wristL = VisualPoint(0.26f, 0.44f),
    wristR = VisualPoint(0.43f, 0.41f),
    hipL = VisualPoint(0.32f, 0.57f),
    hipR = VisualPoint(0.41f, 0.58f),
    kneeL = VisualPoint(0.31f, 0.72f),
    kneeR = VisualPoint(0.47f, 0.72f),
    ankleL = VisualPoint(0.33f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.53f, 0.80f),
)

// Reflecting the coordinates alone would swap the two hips and shoulders
// during interpolation. Keep each body landmark on its anatomical side.
private fun oppositeSide(pose: PoseFigure): PoseFigure = with(mirrorFigure(pose)) {
    PoseFigure(head, neck, shoulderR, shoulderL, elbowR, elbowL, wristR, wristL,
        hipR, hipL, kneeR, kneeL, ankleR, ankleL)
}

private val boundRight = oppositeSide(boundLeft)

private val plyoSplitJump = PoseFigure(
    head = VisualPoint(0.50f, 0.26f),
    neck = VisualPoint(0.50f, 0.33f),
    shoulderL = VisualPoint(0.42f, 0.36f),
    shoulderR = VisualPoint(0.58f, 0.36f),
    elbowL = VisualPoint(0.33f, 0.46f),
    elbowR = VisualPoint(0.67f, 0.46f),
    wristL = VisualPoint(0.38f, 0.43f),
    wristR = VisualPoint(0.62f, 0.43f),
    hipL = VisualPoint(0.44f, 0.57f),
    hipR = VisualPoint(0.56f, 0.57f),
    kneeL = VisualPoint(0.35f, 0.71f),
    kneeR = VisualPoint(0.65f, 0.71f),
    ankleL = VisualPoint(0.30f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.70f, POSE_GROUND_Y),
)

private val standingTall = PoseFigure(
    head = VisualPoint(0.50f, 0.16f),
    neck = VisualPoint(0.50f, 0.23f),
    shoulderL = VisualPoint(0.44f, 0.26f),
    shoulderR = VisualPoint(0.56f, 0.26f),
    elbowL = VisualPoint(0.40f, 0.40f),
    elbowR = VisualPoint(0.60f, 0.40f),
    wristL = VisualPoint(0.41f, 0.52f),
    wristR = VisualPoint(0.59f, 0.52f),
    hipL = VisualPoint(0.46f, 0.51f),
    hipR = VisualPoint(0.54f, 0.51f),
    kneeL = VisualPoint(0.45f, 0.70f),
    kneeR = VisualPoint(0.55f, 0.70f),
    ankleL = VisualPoint(0.44f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.56f, POSE_GROUND_Y),
)

private val pogoAirborne = PoseFigure(
    head = VisualPoint(0.50f, 0.08f),
    neck = VisualPoint(0.50f, 0.15f),
    shoulderL = VisualPoint(0.44f, 0.18f),
    shoulderR = VisualPoint(0.56f, 0.18f),
    elbowL = VisualPoint(0.38f, 0.30f),
    elbowR = VisualPoint(0.62f, 0.30f),
    wristL = VisualPoint(0.41f, 0.26f),
    wristR = VisualPoint(0.59f, 0.26f),
    hipL = VisualPoint(0.46f, 0.43f),
    hipR = VisualPoint(0.54f, 0.43f),
    kneeL = VisualPoint(0.45f, 0.61f),
    kneeR = VisualPoint(0.55f, 0.61f),
    ankleL = VisualPoint(0.45f, 0.77f),
    ankleR = VisualPoint(0.55f, 0.77f),
)

private val dropLungeBrake = PoseFigure(
    head = VisualPoint(0.54f, 0.32f),
    neck = VisualPoint(0.53f, 0.39f),
    shoulderL = VisualPoint(0.47f, 0.42f),
    shoulderR = VisualPoint(0.59f, 0.42f),
    elbowL = VisualPoint(0.38f, 0.50f),
    elbowR = VisualPoint(0.67f, 0.48f),
    wristL = VisualPoint(0.31f, 0.45f),
    wristR = VisualPoint(0.74f, 0.43f),
    hipL = VisualPoint(0.46f, 0.62f),
    hipR = VisualPoint(0.55f, 0.62f),
    kneeL = VisualPoint(0.36f, 0.78f),
    kneeR = VisualPoint(0.72f, 0.68f),
    ankleL = VisualPoint(0.25f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.73f, POSE_GROUND_Y),
)

private val singleLegRdlHinge = PoseFigure(
    head = VisualPoint(0.76f, 0.44f),
    neck = VisualPoint(0.69f, 0.46f),
    shoulderL = VisualPoint(0.65f, 0.48f),
    shoulderR = VisualPoint(0.65f, 0.51f),
    elbowL = VisualPoint(0.64f, 0.61f),
    elbowR = VisualPoint(0.68f, 0.61f),
    wristL = VisualPoint(0.64f, 0.73f),
    wristR = VisualPoint(0.68f, 0.73f),
    hipL = VisualPoint(0.46f, 0.51f),
    hipR = VisualPoint(0.48f, 0.53f),
    kneeL = VisualPoint(0.28f, 0.50f),
    kneeR = VisualPoint(0.49f, 0.70f),
    ankleL = VisualPoint(0.11f, 0.48f),
    ankleR = VisualPoint(0.50f, POSE_GROUND_Y),
)

private val sideLungeRight = PoseFigure(
    head = VisualPoint(0.62f, 0.33f),
    neck = VisualPoint(0.62f, 0.40f),
    shoulderL = VisualPoint(0.55f, 0.43f),
    shoulderR = VisualPoint(0.69f, 0.43f),
    elbowL = VisualPoint(0.51f, 0.54f),
    elbowR = VisualPoint(0.73f, 0.54f),
    wristL = VisualPoint(0.58f, 0.53f),
    wristR = VisualPoint(0.66f, 0.53f),
    hipL = VisualPoint(0.55f, 0.63f),
    hipR = VisualPoint(0.66f, 0.63f),
    kneeL = VisualPoint(0.37f, 0.75f),
    kneeR = VisualPoint(0.76f, 0.72f),
    ankleL = VisualPoint(0.20f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.80f, POSE_GROUND_Y),
)

private val sideLungeLeft = oppositeSide(sideLungeRight).copy(ankleL = sideLungeRight.ankleL)

private val coreCoilLeft = PoseFigure(
    head = VisualPoint(0.47f, 0.24f),
    neck = VisualPoint(0.47f, 0.31f),
    shoulderL = VisualPoint(0.40f, 0.34f),
    shoulderR = VisualPoint(0.54f, 0.36f),
    elbowL = VisualPoint(0.31f, 0.42f),
    elbowR = VisualPoint(0.42f, 0.45f),
    wristL = VisualPoint(0.26f, 0.38f),
    wristR = VisualPoint(0.28f, 0.40f),
    hipL = VisualPoint(0.43f, 0.56f),
    hipR = VisualPoint(0.55f, 0.56f),
    kneeL = VisualPoint(0.38f, 0.72f),
    kneeR = VisualPoint(0.60f, 0.72f),
    ankleL = VisualPoint(0.35f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.65f, POSE_GROUND_Y),
)

private val coreWhipRight = oppositeSide(coreCoilLeft).copy(ankleL = coreCoilLeft.ankleL)

private val plankBase = PoseFigure(
    head = VisualPoint(0.79f, 0.56f),
    neck = VisualPoint(0.73f, 0.58f),
    shoulderL = VisualPoint(0.69f, 0.60f),
    shoulderR = VisualPoint(0.69f, 0.62f),
    elbowL = VisualPoint(0.70f, 0.74f),
    elbowR = VisualPoint(0.68f, 0.75f),
    wristL = VisualPoint(0.71f, POSE_GROUND_Y),
    wristR = VisualPoint(0.68f, POSE_GROUND_Y),
    hipL = VisualPoint(0.46f, 0.67f),
    hipR = VisualPoint(0.46f, 0.69f),
    kneeL = VisualPoint(0.30f, 0.76f),
    kneeR = VisualPoint(0.30f, 0.78f),
    ankleL = VisualPoint(0.14f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.16f, POSE_GROUND_Y),
)

private val plankShoulderTap = PoseFigure(
    head = VisualPoint(0.79f, 0.56f),
    neck = VisualPoint(0.73f, 0.58f),
    shoulderL = VisualPoint(0.69f, 0.60f),
    shoulderR = VisualPoint(0.69f, 0.62f),
    elbowL = VisualPoint(0.70f, 0.74f),
    elbowR = VisualPoint(0.61f, 0.69f),
    wristL = VisualPoint(0.71f, POSE_GROUND_Y),
    wristR = VisualPoint(0.68f, 0.61f),
    hipL = VisualPoint(0.46f, 0.67f),
    hipR = VisualPoint(0.46f, 0.69f),
    kneeL = VisualPoint(0.30f, 0.76f),
    kneeR = VisualPoint(0.30f, 0.78f),
    ankleL = VisualPoint(0.14f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.16f, POSE_GROUND_Y),
)

private val calfRaiseLow = PoseFigure(
    head = VisualPoint(0.50f, 0.19f),
    neck = VisualPoint(0.50f, 0.26f),
    shoulderL = VisualPoint(0.44f, 0.29f),
    shoulderR = VisualPoint(0.56f, 0.29f),
    elbowL = VisualPoint(0.39f, 0.42f),
    elbowR = VisualPoint(0.61f, 0.42f),
    wristL = VisualPoint(0.41f, 0.52f),
    wristR = VisualPoint(0.59f, 0.52f),
    hipL = VisualPoint(0.46f, 0.53f),
    hipR = VisualPoint(0.54f, 0.53f),
    kneeL = VisualPoint(0.42f, 0.68f),
    kneeR = VisualPoint(0.54f, 0.71f),
    ankleL = VisualPoint(0.36f, 0.76f),
    ankleR = VisualPoint(0.54f, POSE_GROUND_Y),
)

private val calfRaiseHigh = PoseFigure(
    head = VisualPoint(0.50f, 0.13f),
    neck = VisualPoint(0.50f, 0.20f),
    shoulderL = VisualPoint(0.44f, 0.23f),
    shoulderR = VisualPoint(0.56f, 0.23f),
    elbowL = VisualPoint(0.39f, 0.36f),
    elbowR = VisualPoint(0.61f, 0.36f),
    wristL = VisualPoint(0.41f, 0.46f),
    wristR = VisualPoint(0.59f, 0.46f),
    hipL = VisualPoint(0.46f, 0.47f),
    hipR = VisualPoint(0.54f, 0.47f),
    kneeL = VisualPoint(0.42f, 0.62f),
    kneeR = VisualPoint(0.54f, 0.66f),
    ankleL = VisualPoint(0.36f, 0.70f),
    ankleR = VisualPoint(0.54f, 0.82f),
)

private val shoulderPrehabStart = PoseFigure(
    head = VisualPoint(0.50f, 0.18f),
    neck = VisualPoint(0.50f, 0.25f),
    shoulderL = VisualPoint(0.42f, 0.29f),
    shoulderR = VisualPoint(0.58f, 0.29f),
    elbowL = VisualPoint(0.30f, 0.31f),
    elbowR = VisualPoint(0.70f, 0.31f),
    wristL = VisualPoint(0.30f, 0.44f),
    wristR = VisualPoint(0.70f, 0.44f),
    hipL = VisualPoint(0.45f, 0.53f),
    hipR = VisualPoint(0.55f, 0.53f),
    kneeL = VisualPoint(0.44f, 0.71f),
    kneeR = VisualPoint(0.56f, 0.71f),
    ankleL = VisualPoint(0.42f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.58f, POSE_GROUND_Y),
)

private val shoulderPrehabOpen = PoseFigure(
    head = VisualPoint(0.50f, 0.18f),
    neck = VisualPoint(0.50f, 0.25f),
    shoulderL = VisualPoint(0.42f, 0.29f),
    shoulderR = VisualPoint(0.58f, 0.29f),
    elbowL = VisualPoint(0.30f, 0.31f),
    elbowR = VisualPoint(0.70f, 0.31f),
    wristL = VisualPoint(0.28f, 0.17f),
    wristR = VisualPoint(0.72f, 0.17f),
    hipL = VisualPoint(0.45f, 0.53f),
    hipR = VisualPoint(0.55f, 0.53f),
    kneeL = VisualPoint(0.44f, 0.71f),
    kneeR = VisualPoint(0.56f, 0.71f),
    ankleL = VisualPoint(0.42f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.58f, POSE_GROUND_Y),
)

private val forearmSupinate = PoseFigure(
    head = VisualPoint(0.48f, 0.18f),
    neck = VisualPoint(0.48f, 0.25f),
    shoulderL = VisualPoint(0.41f, 0.29f),
    shoulderR = VisualPoint(0.55f, 0.29f),
    elbowL = VisualPoint(0.37f, 0.43f),
    elbowR = VisualPoint(0.57f, 0.43f),
    wristL = VisualPoint(0.42f, 0.47f),
    wristR = VisualPoint(0.70f, 0.42f),
    hipL = VisualPoint(0.44f, 0.53f),
    hipR = VisualPoint(0.53f, 0.53f),
    kneeL = VisualPoint(0.42f, 0.71f),
    kneeR = VisualPoint(0.55f, 0.71f),
    ankleL = VisualPoint(0.40f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.57f, POSE_GROUND_Y),
)


private val gripTwistA = PoseFigure(
    head = VisualPoint(0.50f, 0.18f),
    neck = VisualPoint(0.50f, 0.25f),
    shoulderL = VisualPoint(0.42f, 0.29f),
    shoulderR = VisualPoint(0.58f, 0.29f),
    elbowL = VisualPoint(0.34f, 0.41f),
    elbowR = VisualPoint(0.66f, 0.41f),
    wristL = VisualPoint(0.44f, 0.35f),
    wristR = VisualPoint(0.56f, 0.42f),
    hipL = VisualPoint(0.45f, 0.53f),
    hipR = VisualPoint(0.55f, 0.53f),
    kneeL = VisualPoint(0.43f, 0.71f),
    kneeR = VisualPoint(0.57f, 0.71f),
    ankleL = VisualPoint(0.41f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.59f, POSE_GROUND_Y),
)

private val gripTwistB = gripTwistA.copy(wristL = VisualPoint(0.44f, 0.42f), wristR = VisualPoint(0.56f, 0.35f))

private val wristExtUp = PoseFigure(
    head = VisualPoint(0.46f, 0.18f),
    neck = VisualPoint(0.46f, 0.25f),
    shoulderL = VisualPoint(0.40f, 0.29f),
    shoulderR = VisualPoint(0.52f, 0.29f),
    elbowL = VisualPoint(0.54f, 0.35f),
    elbowR = VisualPoint(0.65f, 0.35f),
    wristL = VisualPoint(0.66f, 0.31f),
    wristR = VisualPoint(0.77f, 0.30f),
    hipL = VisualPoint(0.43f, 0.53f),
    hipR = VisualPoint(0.51f, 0.53f),
    kneeL = VisualPoint(0.42f, 0.71f),
    kneeR = VisualPoint(0.53f, 0.71f),
    ankleL = VisualPoint(0.40f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.55f, POSE_GROUND_Y),
)

private val wristExtDown = PoseFigure(
    head = VisualPoint(0.46f, 0.18f),
    neck = VisualPoint(0.46f, 0.25f),
    shoulderL = VisualPoint(0.40f, 0.29f),
    shoulderR = VisualPoint(0.52f, 0.29f),
    elbowL = VisualPoint(0.54f, 0.36f),
    elbowR = VisualPoint(0.65f, 0.36f),
    wristL = VisualPoint(0.66f, 0.42f),
    wristR = VisualPoint(0.77f, 0.43f),
    hipL = VisualPoint(0.43f, 0.53f),
    hipR = VisualPoint(0.51f, 0.53f),
    kneeL = VisualPoint(0.42f, 0.71f),
    kneeR = VisualPoint(0.53f, 0.71f),
    ankleL = VisualPoint(0.40f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.55f, POSE_GROUND_Y),
)

private val spanishSquatHold = PoseFigure(
    head = VisualPoint(0.40f, 0.32f),
    neck = VisualPoint(0.40f, 0.39f),
    shoulderL = VisualPoint(0.36f, 0.43f),
    shoulderR = VisualPoint(0.44f, 0.43f),
    elbowL = VisualPoint(0.48f, 0.47f),
    elbowR = VisualPoint(0.54f, 0.47f),
    wristL = VisualPoint(0.58f, 0.45f),
    wristR = VisualPoint(0.64f, 0.45f),
    hipL = VisualPoint(0.38f, 0.66f),
    hipR = VisualPoint(0.44f, 0.66f),
    kneeL = VisualPoint(0.57f, 0.67f),
    kneeR = VisualPoint(0.62f, 0.67f),
    ankleL = VisualPoint(0.58f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.63f, POSE_GROUND_Y),
)

private val bulgarianTop = PoseFigure(
    head = VisualPoint(0.55f, 0.18f),
    neck = VisualPoint(0.55f, 0.25f),
    shoulderL = VisualPoint(0.50f, 0.29f),
    shoulderR = VisualPoint(0.59f, 0.29f),
    elbowL = VisualPoint(0.47f, 0.42f),
    elbowR = VisualPoint(0.62f, 0.42f),
    wristL = VisualPoint(0.48f, 0.54f),
    wristR = VisualPoint(0.61f, 0.54f),
    hipL = VisualPoint(0.51f, 0.51f),
    hipR = VisualPoint(0.58f, 0.51f),
    kneeL = VisualPoint(0.40f, 0.66f),
    kneeR = VisualPoint(0.63f, 0.69f),
    ankleL = VisualPoint(0.24f, 0.68f),
    ankleR = VisualPoint(0.68f, POSE_GROUND_Y),
)

private val bulgarianBottom = PoseFigure(
    head = VisualPoint(0.57f, 0.31f),
    neck = VisualPoint(0.56f, 0.38f),
    shoulderL = VisualPoint(0.51f, 0.42f),
    shoulderR = VisualPoint(0.60f, 0.42f),
    elbowL = VisualPoint(0.48f, 0.55f),
    elbowR = VisualPoint(0.62f, 0.55f),
    wristL = VisualPoint(0.49f, 0.66f),
    wristR = VisualPoint(0.62f, 0.66f),
    hipL = VisualPoint(0.49f, 0.63f),
    hipR = VisualPoint(0.56f, 0.63f),
    kneeL = VisualPoint(0.39f, 0.80f),
    kneeR = VisualPoint(0.68f, 0.66f),
    ankleL = VisualPoint(0.24f, 0.68f),
    ankleR = VisualPoint(0.68f, POSE_GROUND_Y),
)

private val gluteBridgeLow = PoseFigure(
    head = VisualPoint(0.18f, 0.81f),
    neck = VisualPoint(0.25f, 0.82f),
    shoulderL = VisualPoint(0.29f, 0.82f),
    shoulderR = VisualPoint(0.29f, 0.85f),
    elbowL = VisualPoint(0.40f, 0.85f),
    elbowR = VisualPoint(0.40f, 0.87f),
    wristL = VisualPoint(0.52f, POSE_GROUND_Y),
    wristR = VisualPoint(0.52f, POSE_GROUND_Y),
    hipL = VisualPoint(0.52f, 0.83f),
    hipR = VisualPoint(0.52f, 0.85f),
    kneeL = VisualPoint(0.67f, 0.69f),
    kneeR = VisualPoint(0.66f, 0.69f),
    ankleL = VisualPoint(0.83f, 0.64f),
    ankleR = VisualPoint(0.74f, POSE_GROUND_Y),
)

private val gluteBridgeHigh = PoseFigure(
    head = VisualPoint(0.18f, 0.81f),
    neck = VisualPoint(0.25f, 0.81f),
    shoulderL = VisualPoint(0.29f, 0.82f),
    shoulderR = VisualPoint(0.29f, 0.85f),
    elbowL = VisualPoint(0.40f, 0.85f),
    elbowR = VisualPoint(0.40f, 0.87f),
    wristL = VisualPoint(0.52f, POSE_GROUND_Y),
    wristR = VisualPoint(0.52f, POSE_GROUND_Y),
    hipL = VisualPoint(0.52f, 0.68f),
    hipR = VisualPoint(0.52f, 0.70f),
    kneeL = VisualPoint(0.69f, 0.56f),
    kneeR = VisualPoint(0.68f, 0.64f),
    ankleL = VisualPoint(0.85f, 0.45f),
    ankleR = VisualPoint(0.74f, POSE_GROUND_Y),
)

private val clockReachFront = PoseFigure(
    head = VisualPoint(0.46f, 0.22f),
    neck = VisualPoint(0.46f, 0.29f),
    shoulderL = VisualPoint(0.40f, 0.33f),
    shoulderR = VisualPoint(0.52f, 0.33f),
    elbowL = VisualPoint(0.35f, 0.45f),
    elbowR = VisualPoint(0.57f, 0.45f),
    wristL = VisualPoint(0.42f, 0.52f),
    wristR = VisualPoint(0.51f, 0.52f),
    hipL = VisualPoint(0.43f, 0.56f),
    hipR = VisualPoint(0.51f, 0.56f),
    kneeL = VisualPoint(0.44f, 0.72f),
    kneeR = VisualPoint(0.64f, 0.72f),
    ankleL = VisualPoint(0.46f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.73f, POSE_GROUND_Y),
)

private val clockReachSide = PoseFigure(
    head = VisualPoint(0.50f, 0.24f),
    neck = VisualPoint(0.50f, 0.31f),
    shoulderL = VisualPoint(0.43f, 0.35f),
    shoulderR = VisualPoint(0.57f, 0.35f),
    elbowL = VisualPoint(0.37f, 0.46f),
    elbowR = VisualPoint(0.63f, 0.46f),
    wristL = VisualPoint(0.44f, 0.53f),
    wristR = VisualPoint(0.56f, 0.53f),
    hipL = VisualPoint(0.46f, 0.57f),
    hipR = VisualPoint(0.54f, 0.57f),
    kneeL = VisualPoint(0.47f, 0.73f),
    kneeR = VisualPoint(0.67f, 0.75f),
    ankleL = VisualPoint(0.46f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.83f, POSE_GROUND_Y),
)

private val clockReachBack = PoseFigure(
    head = VisualPoint(0.55f, 0.24f),
    neck = VisualPoint(0.54f, 0.31f),
    shoulderL = VisualPoint(0.48f, 0.35f),
    shoulderR = VisualPoint(0.60f, 0.35f),
    elbowL = VisualPoint(0.43f, 0.46f),
    elbowR = VisualPoint(0.65f, 0.46f),
    wristL = VisualPoint(0.50f, 0.53f),
    wristR = VisualPoint(0.58f, 0.53f),
    hipL = VisualPoint(0.49f, 0.57f),
    hipR = VisualPoint(0.57f, 0.57f),
    kneeL = VisualPoint(0.46f, 0.73f),
    kneeR = VisualPoint(0.38f, 0.73f),
    ankleL = VisualPoint(0.46f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.24f, POSE_GROUND_Y),
)

private val jumpRopeLand = PoseFigure(
    head = VisualPoint(0.50f, 0.19f),
    neck = VisualPoint(0.50f, 0.26f),
    shoulderL = VisualPoint(0.43f, 0.29f),
    shoulderR = VisualPoint(0.57f, 0.29f),
    elbowL = VisualPoint(0.38f, 0.44f),
    elbowR = VisualPoint(0.62f, 0.44f),
    wristL = VisualPoint(0.31f, 0.47f),
    wristR = VisualPoint(0.69f, 0.47f),
    hipL = VisualPoint(0.45f, 0.53f),
    hipR = VisualPoint(0.55f, 0.53f),
    kneeL = VisualPoint(0.44f, 0.71f),
    kneeR = VisualPoint(0.56f, 0.71f),
    ankleL = VisualPoint(0.45f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.55f, POSE_GROUND_Y),
)

private val jumpRopeAir = PoseFigure(
    head = VisualPoint(0.50f, 0.10f),
    neck = VisualPoint(0.50f, 0.17f),
    shoulderL = VisualPoint(0.43f, 0.20f),
    shoulderR = VisualPoint(0.57f, 0.20f),
    elbowL = VisualPoint(0.38f, 0.35f),
    elbowR = VisualPoint(0.62f, 0.35f),
    wristL = VisualPoint(0.29f, 0.36f),
    wristR = VisualPoint(0.71f, 0.36f),
    hipL = VisualPoint(0.45f, 0.44f),
    hipR = VisualPoint(0.55f, 0.44f),
    kneeL = VisualPoint(0.44f, 0.61f),
    kneeR = VisualPoint(0.56f, 0.61f),
    ankleL = VisualPoint(0.45f, 0.76f),
    ankleR = VisualPoint(0.55f, 0.76f),
)

private val slamHigh = PoseFigure(
    head = VisualPoint(0.50f, 0.18f),
    neck = VisualPoint(0.50f, 0.25f),
    shoulderL = VisualPoint(0.44f, 0.28f),
    shoulderR = VisualPoint(0.56f, 0.28f),
    elbowL = VisualPoint(0.43f, 0.15f),
    elbowR = VisualPoint(0.57f, 0.15f),
    wristL = VisualPoint(0.45f, 0.06f),
    wristR = VisualPoint(0.55f, 0.06f),
    hipL = VisualPoint(0.46f, 0.50f),
    hipR = VisualPoint(0.54f, 0.50f),
    kneeL = VisualPoint(0.45f, 0.67f),
    kneeR = VisualPoint(0.55f, 0.67f),
    ankleL = VisualPoint(0.44f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.56f, POSE_GROUND_Y),
)

private val slamDown = PoseFigure(
    head = VisualPoint(0.55f, 0.38f),
    neck = VisualPoint(0.53f, 0.45f),
    shoulderL = VisualPoint(0.47f, 0.48f),
    shoulderR = VisualPoint(0.57f, 0.48f),
    elbowL = VisualPoint(0.54f, 0.62f),
    elbowR = VisualPoint(0.61f, 0.62f),
    wristL = VisualPoint(0.59f, 0.78f),
    wristR = VisualPoint(0.69f, 0.78f),
    hipL = VisualPoint(0.39f, 0.64f),
    hipR = VisualPoint(0.47f, 0.64f),
    kneeL = VisualPoint(0.46f, 0.76f),
    kneeR = VisualPoint(0.54f, 0.76f),
    ankleL = VisualPoint(0.44f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.56f, POSE_GROUND_Y),
)

private val depthDropStart = PoseFigure(
    head = VisualPoint(0.27f, 0.10f),
    neck = VisualPoint(0.27f, 0.17f),
    shoulderL = VisualPoint(0.21f, 0.20f),
    shoulderR = VisualPoint(0.33f, 0.20f),
    elbowL = VisualPoint(0.16f, 0.33f),
    elbowR = VisualPoint(0.38f, 0.33f),
    wristL = VisualPoint(0.18f, 0.43f),
    wristR = VisualPoint(0.36f, 0.43f),
    hipL = VisualPoint(0.23f, 0.44f),
    hipR = VisualPoint(0.31f, 0.44f),
    kneeL = VisualPoint(0.23f, 0.61f),
    kneeR = VisualPoint(0.33f, 0.61f),
    ankleL = VisualPoint(0.23f, 0.75f),
    ankleR = VisualPoint(0.33f, 0.75f),
)

private val airScissorSwap = PoseFigure(
    head = VisualPoint(0.50f, 0.14f),
    neck = VisualPoint(0.50f, 0.21f),
    shoulderL = VisualPoint(0.44f, 0.24f),
    shoulderR = VisualPoint(0.56f, 0.24f),
    elbowL = VisualPoint(0.36f, 0.34f),
    elbowR = VisualPoint(0.64f, 0.32f),
    wristL = VisualPoint(0.32f, 0.42f),
    wristR = VisualPoint(0.69f, 0.25f),
    hipL = VisualPoint(0.46f, 0.46f),
    hipR = VisualPoint(0.54f, 0.46f),
    kneeL = VisualPoint(0.56f, 0.62f),
    kneeR = VisualPoint(0.44f, 0.62f),
    ankleL = VisualPoint(0.62f, 0.76f),
    ankleR = VisualPoint(0.38f, 0.76f),
)

private val hingeY = PoseFigure(
    head = VisualPoint(0.50f, 0.30f),
    neck = VisualPoint(0.50f, 0.36f),
    shoulderL = VisualPoint(0.42f, 0.39f),
    shoulderR = VisualPoint(0.58f, 0.39f),
    elbowL = VisualPoint(0.33f, 0.26f),
    elbowR = VisualPoint(0.67f, 0.26f),
    wristL = VisualPoint(0.26f, 0.14f),
    wristR = VisualPoint(0.74f, 0.14f),
    hipL = VisualPoint(0.45f, 0.58f),
    hipR = VisualPoint(0.55f, 0.58f),
    kneeL = VisualPoint(0.44f, 0.74f),
    kneeR = VisualPoint(0.56f, 0.74f),
    ankleL = VisualPoint(0.43f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.57f, POSE_GROUND_Y),
)

private val hingeT = PoseFigure(
    head = VisualPoint(0.50f, 0.30f),
    neck = VisualPoint(0.50f, 0.36f),
    shoulderL = VisualPoint(0.42f, 0.39f),
    shoulderR = VisualPoint(0.58f, 0.39f),
    elbowL = VisualPoint(0.28f, 0.39f),
    elbowR = VisualPoint(0.72f, 0.39f),
    wristL = VisualPoint(0.15f, 0.38f),
    wristR = VisualPoint(0.85f, 0.38f),
    hipL = VisualPoint(0.45f, 0.58f),
    hipR = VisualPoint(0.55f, 0.58f),
    kneeL = VisualPoint(0.44f, 0.74f),
    kneeR = VisualPoint(0.56f, 0.74f),
    ankleL = VisualPoint(0.43f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.57f, POSE_GROUND_Y),
)

private val hingeW = PoseFigure(
    head = VisualPoint(0.50f, 0.30f),
    neck = VisualPoint(0.50f, 0.36f),
    shoulderL = VisualPoint(0.42f, 0.39f),
    shoulderR = VisualPoint(0.58f, 0.39f),
    elbowL = VisualPoint(0.32f, 0.48f),
    elbowR = VisualPoint(0.68f, 0.48f),
    wristL = VisualPoint(0.24f, 0.35f),
    wristR = VisualPoint(0.76f, 0.35f),
    hipL = VisualPoint(0.45f, 0.58f),
    hipR = VisualPoint(0.55f, 0.58f),
    kneeL = VisualPoint(0.44f, 0.74f),
    kneeR = VisualPoint(0.56f, 0.74f),
    ankleL = VisualPoint(0.43f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.57f, POSE_GROUND_Y),
)

private val rowReach = PoseFigure(
    head = VisualPoint(0.47f, 0.21f),
    neck = VisualPoint(0.47f, 0.28f),
    shoulderL = VisualPoint(0.41f, 0.31f),
    shoulderR = VisualPoint(0.53f, 0.32f),
    elbowL = VisualPoint(0.35f, 0.43f),
    elbowR = VisualPoint(0.67f, 0.34f),
    wristL = VisualPoint(0.39f, 0.51f),
    wristR = VisualPoint(0.81f, 0.35f),
    hipL = VisualPoint(0.43f, 0.54f),
    hipR = VisualPoint(0.51f, 0.54f),
    kneeL = VisualPoint(0.36f, 0.71f),
    kneeR = VisualPoint(0.58f, 0.71f),
    ankleL = VisualPoint(0.30f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.62f, POSE_GROUND_Y),
)

private val rowPull = PoseFigure(
    head = VisualPoint(0.45f, 0.21f),
    neck = VisualPoint(0.45f, 0.28f),
    shoulderL = VisualPoint(0.39f, 0.31f),
    shoulderR = VisualPoint(0.51f, 0.32f),
    elbowL = VisualPoint(0.34f, 0.43f),
    elbowR = VisualPoint(0.36f, 0.43f),
    wristL = VisualPoint(0.38f, 0.51f),
    wristR = VisualPoint(0.51f, 0.44f),
    hipL = VisualPoint(0.42f, 0.54f),
    hipR = VisualPoint(0.50f, 0.54f),
    kneeL = VisualPoint(0.36f, 0.71f),
    kneeR = VisualPoint(0.58f, 0.71f),
    ankleL = VisualPoint(0.30f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.62f, POSE_GROUND_Y),
)

private val halfKneelRack = PoseFigure(
    head = VisualPoint(0.50f, 0.30f),
    neck = VisualPoint(0.50f, 0.37f),
    shoulderL = VisualPoint(0.44f, 0.40f),
    shoulderR = VisualPoint(0.56f, 0.40f),
    elbowL = VisualPoint(0.36f, 0.50f),
    elbowR = VisualPoint(0.62f, 0.50f),
    wristL = VisualPoint(0.38f, 0.58f),
    wristR = VisualPoint(0.60f, 0.39f),
    hipL = VisualPoint(0.46f, 0.64f),
    hipR = VisualPoint(0.54f, 0.64f),
    kneeL = VisualPoint(0.44f, POSE_GROUND_Y),
    kneeR = VisualPoint(0.68f, 0.67f),
    ankleL = VisualPoint(0.28f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.69f, POSE_GROUND_Y),
)

private val halfKneelPress = PoseFigure(
    head = VisualPoint(0.50f, 0.30f),
    neck = VisualPoint(0.50f, 0.37f),
    shoulderL = VisualPoint(0.44f, 0.40f),
    shoulderR = VisualPoint(0.56f, 0.40f),
    elbowL = VisualPoint(0.36f, 0.50f),
    elbowR = VisualPoint(0.61f, 0.25f),
    wristL = VisualPoint(0.38f, 0.58f),
    wristR = VisualPoint(0.63f, 0.11f),
    hipL = VisualPoint(0.46f, 0.64f),
    hipR = VisualPoint(0.54f, 0.64f),
    kneeL = VisualPoint(0.44f, POSE_GROUND_Y),
    kneeR = VisualPoint(0.68f, 0.67f),
    ankleL = VisualPoint(0.28f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.69f, POSE_GROUND_Y),
)

private val pushupLow = PoseFigure(
    head = VisualPoint(0.80f, 0.72f),
    neck = VisualPoint(0.73f, 0.73f),
    shoulderL = VisualPoint(0.69f, 0.75f),
    shoulderR = VisualPoint(0.69f, 0.77f),
    elbowL = VisualPoint(0.58f, 0.77f),
    elbowR = VisualPoint(0.57f, 0.78f),
    wristL = VisualPoint(0.70f, POSE_GROUND_Y),
    wristR = VisualPoint(0.68f, POSE_GROUND_Y),
    hipL = VisualPoint(0.46f, 0.78f),
    hipR = VisualPoint(0.46f, 0.80f),
    kneeL = VisualPoint(0.30f, 0.82f),
    kneeR = VisualPoint(0.30f, 0.84f),
    ankleL = VisualPoint(0.14f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.16f, POSE_GROUND_Y),
)

private val pushupExplode = PoseFigure(
    head = VisualPoint(0.77f, 0.42f),
    neck = VisualPoint(0.71f, 0.45f),
    shoulderL = VisualPoint(0.67f, 0.48f),
    shoulderR = VisualPoint(0.67f, 0.50f),
    elbowL = VisualPoint(0.68f, 0.62f),
    elbowR = VisualPoint(0.66f, 0.64f),
    wristL = VisualPoint(0.69f, 0.75f),
    wristR = VisualPoint(0.67f, 0.76f),
    hipL = VisualPoint(0.45f, 0.61f),
    hipR = VisualPoint(0.45f, 0.63f),
    kneeL = VisualPoint(0.29f, 0.74f),
    kneeR = VisualPoint(0.29f, 0.76f),
    ankleL = VisualPoint(0.14f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.16f, POSE_GROUND_Y),
)

private val pallofIn = PoseFigure(
    head = VisualPoint(0.48f, 0.21f),
    neck = VisualPoint(0.48f, 0.28f),
    shoulderL = VisualPoint(0.42f, 0.31f),
    shoulderR = VisualPoint(0.54f, 0.31f),
    elbowL = VisualPoint(0.40f, 0.44f),
    elbowR = VisualPoint(0.56f, 0.44f),
    wristL = VisualPoint(0.50f, 0.41f),
    wristR = VisualPoint(0.54f, 0.41f),
    hipL = VisualPoint(0.44f, 0.55f),
    hipR = VisualPoint(0.52f, 0.55f),
    kneeL = VisualPoint(0.41f, 0.72f),
    kneeR = VisualPoint(0.55f, 0.72f),
    ankleL = VisualPoint(0.39f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.57f, POSE_GROUND_Y),
)

private val pallofOut = PoseFigure(
    head = VisualPoint(0.48f, 0.21f),
    neck = VisualPoint(0.48f, 0.28f),
    shoulderL = VisualPoint(0.42f, 0.31f),
    shoulderR = VisualPoint(0.54f, 0.31f),
    elbowL = VisualPoint(0.56f, 0.37f),
    elbowR = VisualPoint(0.66f, 0.37f),
    wristL = VisualPoint(0.71f, 0.37f),
    wristR = VisualPoint(0.75f, 0.37f),
    hipL = VisualPoint(0.44f, 0.55f),
    hipR = VisualPoint(0.52f, 0.55f),
    kneeL = VisualPoint(0.41f, 0.72f),
    kneeR = VisualPoint(0.55f, 0.72f),
    ankleL = VisualPoint(0.39f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.57f, POSE_GROUND_Y),
)

private val sidePlankOpen = PoseFigure(
    head = VisualPoint(0.77f, 0.53f),
    neck = VisualPoint(0.71f, 0.56f),
    shoulderL = VisualPoint(0.67f, 0.65f),
    shoulderR = VisualPoint(0.66f, 0.55f),
    elbowL = VisualPoint(0.68f, POSE_GROUND_Y),
    elbowR = VisualPoint(0.66f, 0.41f),
    wristL = VisualPoint(0.77f, POSE_GROUND_Y),
    wristR = VisualPoint(0.66f, 0.27f),
    hipL = VisualPoint(0.45f, 0.70f),
    hipR = VisualPoint(0.45f, 0.64f),
    kneeL = VisualPoint(0.30f, 0.78f),
    kneeR = VisualPoint(0.30f, 0.75f),
    ankleL = VisualPoint(0.15f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.16f, 0.85f),
)

private val sidePlankThread = PoseFigure(
    head = VisualPoint(0.77f, 0.55f),
    neck = VisualPoint(0.71f, 0.58f),
    shoulderL = VisualPoint(0.67f, 0.66f),
    shoulderR = VisualPoint(0.65f, 0.59f),
    elbowL = VisualPoint(0.68f, POSE_GROUND_Y),
    elbowR = VisualPoint(0.57f, 0.70f),
    wristL = VisualPoint(0.77f, POSE_GROUND_Y),
    wristR = VisualPoint(0.49f, 0.79f),
    hipL = VisualPoint(0.45f, 0.71f),
    hipR = VisualPoint(0.45f, 0.66f),
    kneeL = VisualPoint(0.30f, 0.79f),
    kneeR = VisualPoint(0.30f, 0.76f),
    ankleL = VisualPoint(0.15f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.16f, 0.85f),
)

private val deadBugCenter = PoseFigure(
    head = VisualPoint(0.19f, 0.81f),
    neck = VisualPoint(0.26f, 0.82f),
    shoulderL = VisualPoint(0.31f, 0.82f),
    shoulderR = VisualPoint(0.31f, 0.85f),
    elbowL = VisualPoint(0.32f, 0.69f),
    elbowR = VisualPoint(0.34f, 0.69f),
    wristL = VisualPoint(0.32f, 0.56f),
    wristR = VisualPoint(0.35f, 0.56f),
    hipL = VisualPoint(0.55f, 0.82f),
    hipR = VisualPoint(0.55f, 0.85f),
    kneeL = VisualPoint(0.57f, 0.66f),
    kneeR = VisualPoint(0.59f, 0.67f),
    ankleL = VisualPoint(0.72f, 0.66f),
    ankleR = VisualPoint(0.74f, 0.67f),
)

private val deadBugExtendA = PoseFigure(
    head = VisualPoint(0.19f, 0.81f),
    neck = VisualPoint(0.26f, 0.82f),
    shoulderL = VisualPoint(0.31f, 0.82f),
    shoulderR = VisualPoint(0.31f, 0.85f),
    elbowL = VisualPoint(0.18f, 0.78f),
    elbowR = VisualPoint(0.34f, 0.69f),
    wristL = VisualPoint(0.06f, 0.76f),
    wristR = VisualPoint(0.35f, 0.56f),
    hipL = VisualPoint(0.55f, 0.82f),
    hipR = VisualPoint(0.55f, 0.85f),
    kneeL = VisualPoint(0.57f, 0.66f),
    kneeR = VisualPoint(0.72f, 0.82f),
    ankleL = VisualPoint(0.72f, 0.66f),
    ankleR = VisualPoint(0.89f, 0.81f),
)

private val deadBugExtendB = PoseFigure(
    head = VisualPoint(0.19f, 0.81f),
    neck = VisualPoint(0.26f, 0.82f),
    shoulderL = VisualPoint(0.31f, 0.82f),
    shoulderR = VisualPoint(0.31f, 0.85f),
    elbowL = VisualPoint(0.32f, 0.69f),
    elbowR = VisualPoint(0.18f, 0.79f),
    wristL = VisualPoint(0.32f, 0.56f),
    wristR = VisualPoint(0.06f, 0.77f),
    hipL = VisualPoint(0.55f, 0.82f),
    hipR = VisualPoint(0.55f, 0.85f),
    kneeL = VisualPoint(0.72f, 0.80f),
    kneeR = VisualPoint(0.59f, 0.67f),
    ankleL = VisualPoint(0.89f, 0.79f),
    ankleR = VisualPoint(0.74f, 0.67f),
)

private val quadrupedThread = PoseFigure(
    head = VisualPoint(0.73f, 0.64f),
    neck = VisualPoint(0.66f, 0.64f),
    shoulderL = VisualPoint(0.62f, 0.65f),
    shoulderR = VisualPoint(0.61f, 0.70f),
    elbowL = VisualPoint(0.63f, 0.77f),
    elbowR = VisualPoint(0.49f, 0.77f),
    wristL = VisualPoint(0.64f, POSE_GROUND_Y),
    wristR = VisualPoint(0.37f, 0.83f),
    hipL = VisualPoint(0.39f, 0.63f),
    hipR = VisualPoint(0.39f, 0.66f),
    kneeL = VisualPoint(0.38f, POSE_GROUND_Y),
    kneeR = VisualPoint(0.40f, POSE_GROUND_Y),
    ankleL = VisualPoint(0.21f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.23f, POSE_GROUND_Y),
)

private val quadrupedOpen = PoseFigure(
    head = VisualPoint(0.71f, 0.54f),
    neck = VisualPoint(0.65f, 0.57f),
    shoulderL = VisualPoint(0.62f, 0.63f),
    shoulderR = VisualPoint(0.60f, 0.55f),
    elbowL = VisualPoint(0.63f, 0.76f),
    elbowR = VisualPoint(0.61f, 0.41f),
    wristL = VisualPoint(0.64f, POSE_GROUND_Y),
    wristR = VisualPoint(0.63f, 0.27f),
    hipL = VisualPoint(0.39f, 0.63f),
    hipR = VisualPoint(0.39f, 0.66f),
    kneeL = VisualPoint(0.38f, POSE_GROUND_Y),
    kneeR = VisualPoint(0.40f, POSE_GROUND_Y),
    ankleL = VisualPoint(0.21f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.23f, POSE_GROUND_Y),
)

private val deepLungeHandsDown = PoseFigure(
    head = VisualPoint(0.63f, 0.47f),
    neck = VisualPoint(0.58f, 0.51f),
    shoulderL = VisualPoint(0.54f, 0.55f),
    shoulderR = VisualPoint(0.58f, 0.56f),
    elbowL = VisualPoint(0.55f, 0.72f),
    elbowR = VisualPoint(0.60f, 0.72f),
    wristL = VisualPoint(0.56f, POSE_GROUND_Y),
    wristR = VisualPoint(0.61f, POSE_GROUND_Y),
    hipL = VisualPoint(0.41f, 0.65f),
    hipR = VisualPoint(0.47f, 0.65f),
    kneeL = VisualPoint(0.27f, 0.77f),
    kneeR = VisualPoint(0.68f, 0.67f),
    ankleL = VisualPoint(0.14f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.70f, POSE_GROUND_Y),
)

private val deepLungeTwistOpen = PoseFigure(
    head = VisualPoint(0.61f, 0.43f),
    neck = VisualPoint(0.57f, 0.48f),
    shoulderL = VisualPoint(0.54f, 0.54f),
    shoulderR = VisualPoint(0.57f, 0.46f),
    elbowL = VisualPoint(0.55f, 0.71f),
    elbowR = VisualPoint(0.60f, 0.32f),
    wristL = VisualPoint(0.56f, POSE_GROUND_Y),
    wristR = VisualPoint(0.62f, 0.18f),
    hipL = VisualPoint(0.41f, 0.65f),
    hipR = VisualPoint(0.47f, 0.65f),
    kneeL = VisualPoint(0.27f, 0.77f),
    kneeR = VisualPoint(0.68f, 0.67f),
    ankleL = VisualPoint(0.14f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.70f, POSE_GROUND_Y),
)

private val tossCatchRight = PoseFigure(
    head = VisualPoint(0.52f, 0.25f),
    neck = VisualPoint(0.52f, 0.32f),
    shoulderL = VisualPoint(0.44f, 0.35f),
    shoulderR = VisualPoint(0.60f, 0.35f),
    elbowL = VisualPoint(0.37f, 0.46f),
    elbowR = VisualPoint(0.70f, 0.39f),
    wristL = VisualPoint(0.43f, 0.45f),
    wristR = VisualPoint(0.79f, 0.31f),
    hipL = VisualPoint(0.45f, 0.56f),
    hipR = VisualPoint(0.57f, 0.56f),
    kneeL = VisualPoint(0.40f, 0.72f),
    kneeR = VisualPoint(0.63f, 0.72f),
    ankleL = VisualPoint(0.34f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.66f, POSE_GROUND_Y),
)

private val tossCatchLeft = oppositeSide(tossCatchRight).copy(ankleL = tossCatchRight.ankleL)

private val coneSprintRight = PoseFigure(
    head = VisualPoint(0.64f, 0.26f),
    neck = VisualPoint(0.61f, 0.33f),
    shoulderL = VisualPoint(0.54f, 0.36f),
    shoulderR = VisualPoint(0.66f, 0.37f),
    elbowL = VisualPoint(0.44f, 0.45f),
    elbowR = VisualPoint(0.75f, 0.42f),
    wristL = VisualPoint(0.38f, 0.40f),
    wristR = VisualPoint(0.81f, 0.34f),
    hipL = VisualPoint(0.51f, 0.57f),
    hipR = VisualPoint(0.60f, 0.57f),
    kneeL = VisualPoint(0.40f, 0.72f),
    kneeR = VisualPoint(0.71f, 0.70f),
    ankleL = VisualPoint(0.28f, POSE_GROUND_Y),
    ankleR = VisualPoint(0.75f, POSE_GROUND_Y),
)

private val coneSprintLeft = oppositeSide(coneSprintRight)


private val midBase = VisualPoint(3.05f, 3.40f)
private val defendBase = VisualPoint(3.05f, 4.10f)
private val netCentre = VisualPoint(3.05f, 0.0f)
private val frontBase = VisualPoint(3.05f, 2.35f)
private val frontRight = VisualPoint(5.05f, 0.90f)
private val frontLeft = VisualPoint(1.05f, 0.90f)
private val midRight = VisualPoint(5.30f, 3.40f)
private val midLeft = VisualPoint(0.80f, 3.40f)
private val rearRight = VisualPoint(5.15f, 5.95f)
private val rearLeft = VisualPoint(0.95f, 5.95f)
private val midRearRight = VisualPoint(4.65f, 4.90f)
private val rightServeSpot = VisualPoint(3.55f, 2.25f)
private val leftServeSpot = VisualPoint(2.55f, 2.25f)
private val rightReceiveSpot = VisualPoint(4.25f, 2.55f)
private val leftReceiveSpot = VisualPoint(1.85f, 2.55f)


// Transfer weight onto the stance leg before reaching with the racket foot.
private val pushOff = readyStance.copy(
    head = VisualPoint(0.49f, 0.30f), neck = VisualPoint(0.47f, 0.37f),
    shoulderL = VisualPoint(0.39f, 0.39f), shoulderR = VisualPoint(0.53f, 0.39f),
    elbowR = VisualPoint(0.61f, 0.45f), wristR = VisualPoint(0.68f, 0.37f),
    hipL = VisualPoint(0.39f, 0.60f), hipR = VisualPoint(0.49f, 0.60f),
    kneeL = VisualPoint(0.31f, 0.73f), kneeR = VisualPoint(0.62f, 0.70f),
    ankleL = VisualPoint(0.24f, POSE_GROUND_Y), ankleR = VisualPoint(0.56f, 0.83f),
    racketTip = VisualPoint(0.81f, 0.22f),
)

private val followThrough = pushOff.copy(
    elbowR = VisualPoint(0.64f, 0.42f), wristR = VisualPoint(0.71f, 0.50f),
    racketTip = VisualPoint(0.80f, 0.66f), ankleR = VisualPoint(0.60f, POSE_GROUND_Y),
)

private val netKill = forecourtLunge.copy(
    elbowR = VisualPoint(0.66f, 0.36f), wristR = VisualPoint(0.73f, 0.29f),
    racketTip = VisualPoint(0.89f, 0.19f),
)

private val lowBlock = lowDefenceCrouch.copy(
    elbowR = VisualPoint(0.60f, 0.50f), wristR = VisualPoint(0.69f, 0.54f),
    racketTip = VisualPoint(0.88f, 0.55f), ankleR = VisualPoint(0.69f, POSE_GROUND_Y),
)

// Face the other sideline with the same racket hand reaching across the body.
private fun backhandReach(pose: PoseFigure): PoseFigure = with(oppositeSide(pose)) {
    copy(
        elbowL = elbowR, wristL = wristR, elbowR = elbowL, wristR = wristL,
        shoulderR = shoulderL.copy(x = shoulderL.x + 0.04f),
        shoulderL = shoulderL.copy(x = shoulderL.x + 0.01f),
        racketTip = VisualPoint(1f - pose.racketTip!!.x, pose.racketTip.y),
    )
}

private fun onCourt(
    id: String,
    base: VisualPoint,
    frames: List<PoseKeyframe>,
    feeder: VisualPoint = netCentre,
): ExerciseVisual {
    val sequence = PoseSequence(frames, Equipment.NONE)
    require(sequence.stops.first() == 0 && sequence.hits.all { it in sequence.stops })
    val path = CourtDrillPath(base, sequence, feeder.takeIf { sequence.hits.isNotEmpty() })
    return ExerciseVisual(id, path, sequence)
}

/**
 * Compose a route from visits. A visit starts at base and ends in the
 * recovery stride. The first frame of the next visit completes that stride.
 */
private fun corners(
    id: String,
    vararg targets: VisualPoint,
    base: VisualPoint = midBase,
    shadow: Boolean = false,
    front: PoseFigure = forecourtLunge,
    frontCue: String = "Net lunge",
    frontShot: ShuttleArc = ShuttleArc.DROP_NET,
    baseHold: Int = 210,
): ExerciseVisual {
    val frames = buildList {
        for (target in targets) {
            val rear = target.y > 5f
            val farSide = target.x < base.x
            add(PoseKeyframe("Ready stance", readyStance, 570, baseHold, base))
            add(PoseKeyframe("Split-step", splitStepHop, 260, 0))
            if (rear) {
                add(PoseKeyframe("Turn and load", overheadLoad, 490, 120))
                val shot = if (shadow) ShuttleArc.NONE else ShuttleArc.OVERHEAD_CLEAR
                add(PoseKeyframe("Hit high", overheadStrike, 390, 95, target, shot))
                add(PoseKeyframe("Follow through", followThrough, 350, 50))
            } else {
                val side = target.y > 2f
                val reach = if (side) wideSidelineLunge else front
                val shot = when {
                    shadow -> ShuttleArc.NONE
                    side -> ShuttleArc.FLAT_DRIVE
                    else -> frontShot
                }
                val cue = if (side) "Wide reach" else frontCue
                add(PoseKeyframe("Push off", if (farSide) backhandReach(pushOff) else pushOff, 320, 35))
                add(PoseKeyframe(cue, if (farSide) backhandReach(reach) else reach, 450, 230, target, shot))
                add(PoseKeyframe("Push back", if (farSide) backhandReach(pushOff) else pushOff, 430, 0))
            }
        }
    }
    return onCourt(id, base, frames, VisualPoint(base.x, 0f))
}

private fun attackPair(id: String, jump: Boolean) = onCourt(id, midBase, buildList {
    add(PoseKeyframe("Ready", readyStance, 720, 220, midBase))
    add(PoseKeyframe("Load", overheadLoad, 550, 170))
    if (jump) add(PoseKeyframe("Spring up", jumpSmashTuck, 340, 0))
    if (jump) {
        add(PoseKeyframe("Smash", jumpSmashStrike, 265, 70, rearRight, ShuttleArc.SMASH))
    } else {
        add(PoseKeyframe("Drop", overheadStrike, 380, 110, rearRight, ShuttleArc.DROP_NET))
    }
    add(PoseKeyframe(if (jump) "Land softly" else "Follow through", followThrough, 360, 95))
    add(PoseKeyframe("Drive forward", pushOff, 440, 45))
    add(PoseKeyframe("Tap down", netKill, 420, 180, frontRight, ShuttleArc.SMASH))
    add(PoseKeyframe("Push back", pushOff, 330, 35))
})

// The non-racket foot starts forward. Switch in flight and let the
// racket foot lead the landing while the arm finishes across the torso.
private val scissorLoad = overheadLoad.copy(
    kneeL = VisualPoint(0.51f, 0.71f), kneeR = VisualPoint(0.38f, 0.72f),
    ankleL = VisualPoint(0.59f, POSE_GROUND_Y), ankleR = VisualPoint(0.30f, POSE_GROUND_Y),
)
private val scissorLanding = backhandReach(followThrough).copy(
    kneeL = followThrough.kneeL, kneeR = followThrough.kneeR,
    ankleL = followThrough.ankleL, ankleR = followThrough.ankleR,
)

private val channel = VisualPoint(4.60f, 3.30f)
private val halfBase = VisualPoint(4.60f, 3.45f)
private val stickBase = VisualPoint(4.55f, 3.60f)
private val channelFeeder = VisualPoint(4.60f, 0f)

private val courtVisuals = listOf(
    corners("base-mark-6-corner-shadow", frontRight, rearRight, frontLeft, rearLeft, midRight, midLeft, shadow = true),
    corners("clear-to-base-multi-shuttle", rearRight, rearLeft),
    corners("net-to-rear-recovery", frontRight, rearRight),
    corners("front-back-2-corner-feed", frontRight, rearRight),
    corners("opposite-side-corner-recovery", midRight, midRight, midLeft),
    corners("centre-line-split-reset", midRight, midLeft, shadow = true),
    corners("fatigue-6-corner-shadow", rearRight, frontLeft, midRight, rearLeft, frontRight, midLeft,
        shadow = true, baseHold = 90),
    corners("cone-touch-base-discipline", frontRight, rearLeft, frontLeft, rearRight, baseHold = 460),
    attackPair("drop-and-follow-net-attack", jump = false),
    corners("forecourt-lunge-net-kill", frontRight, frontLeft, base = frontBase,
        front = netKill, frontCue = "Tap down", frontShot = ShuttleArc.SMASH),
    corners("repeat-burst-multi-shuttle", frontLeft, rearRight, frontRight, rearLeft, baseHold = 80),
    corners("figure-8-chasse-shadow", frontRight, rearLeft, frontLeft, rearRight, shadow = true),
    onCourt("china-jump-sideline-intercept", midBase, listOf(
        PoseKeyframe("Reset", readyStance, 610, 210, midBase),
        PoseKeyframe("Load outside leg", pushOff, 380, 130),
        PoseKeyframe("Jump and hit", chinaJumpAirborne, 430, 70, VisualPoint(5.25f, 3f), ShuttleArc.SMASH),
        PoseKeyframe("Absorb landing", wideSidelineLunge, 380, 160),
        PoseKeyframe("Push back", pushOff, 340, 0),
    )),
    corners("star-4-corner-split-timing", frontLeft, frontRight, rearRight, rearLeft, shadow = true, baseHold = 390),
    onCourt("around-the-head-scissor-kick", midBase, listOf(
        PoseKeyframe("Reset", readyStance, 680, 220, midBase),
        PoseKeyframe("Turn and load", scissorLoad, 650, 190),
        PoseKeyframe("Switch legs", scissorKickAirborne, 480, 80, rearLeft, ShuttleArc.OVERHEAD_CLEAR),
        PoseKeyframe("Land forward", scissorLanding, 430, 155),
    )),
    attackPair("jump-smash-and-follow", jump = true),
    onCourt("rear-corner-slice-drop-variation", midBase, listOf(
        PoseKeyframe("Recover", readyStance, 600, 230, midBase),
        PoseKeyframe("Load high", overheadLoad, 620, 210),
        PoseKeyframe("Slice down", overheadStrike, 410, 85, rearRight, ShuttleArc.DROP_NET),
        PoseKeyframe("Follow through", followThrough, 350, 70),
        PoseKeyframe("Recover", readyStance, 600, 230, midBase),
        PoseKeyframe("Load high", overheadLoad, 620, 210),
        PoseKeyframe("Clear deep", overheadStrike, 410, 85, rearLeft, ShuttleArc.OVERHEAD_CLEAR),
        PoseKeyframe("Follow through", followThrough, 350, 70),
    )),
    onCourt("stick-smash-half-court-pressure", stickBase, listOf(
        PoseKeyframe("Ready", readyStance, 610, 230, stickBase),
        PoseKeyframe("Elbow high", overheadLoad, 550, 200),
        PoseKeyframe("Snap down", overheadStrike, 320, 90, midRearRight, ShuttleArc.SMASH),
        PoseKeyframe("Step in", pushOff, 430, 110, VisualPoint(4.65f, 3.10f)),
    ), channelFeeder),
    onCourt("backhand-rear-corner-clear", midBase, listOf(
        PoseKeyframe("Turn to base", readyStance, 720, 250, midBase),
        PoseKeyframe("Elbow leads", backhandRearLoad, 710, 250),
        PoseKeyframe("Whip upward", backhandRearWhip, 410, 160, rearLeft, ShuttleArc.OVERHEAD_CLEAR),
        PoseKeyframe("Lower racket", backhandRearLoad, 420, 50),
    )),
    onCourt("low-smash-block-and-lift", defendBase, buildList {
        repeat(3) { i ->
            val target = VisualPoint(if (i == 1) 1.15f else 4.95f, 4.10f)
            add(PoseKeyframe("Stay low", lowDefenceCrouch, 550, 290, defendBase))
            if (i < 2) {
                add(PoseKeyframe("Soft block", if (i == 0) lowBlock else backhandReach(lowBlock),
                    440, 220, target, ShuttleArc.DROP_NET))
            } else {
                add(PoseKeyframe("Lift deep", lowBlock, 425, 80, target, ShuttleArc.DEFENCE_LIFT))
                add(PoseKeyframe("Finish high", lowDefenceLift, 330, 140))
            }
        }
    }),
    onCourt("flat-drive-channel-exchange", channel, listOf(
        PoseKeyframe("Racket up", readyStance, 410, 120, channel),
        PoseKeyframe("Punch forward", flatDrivePunch, 320, 90, VisualPoint(4.80f, 2.55f), ShuttleArc.FLAT_DRIVE),
        PoseKeyframe("Reset guard", readyStance, 410, 120, channel),
        PoseKeyframe("Backhand", bodyDeflectBackhand, 360, 115, VisualPoint(4.50f, 3.95f), ShuttleArc.FLAT_DRIVE),
    ), channelFeeder),
    onCourt("defensive-cross-block-recovery", defendBase, listOf(
        PoseKeyframe("Low guard", lowDefenceCrouch, 630, 290, defendBase),
        PoseKeyframe("Block across", bodyDeflectBackhand, 500, 175, VisualPoint(3.45f, 4.25f), ShuttleArc.DROP_NET),
        PoseKeyframe("Step in", pushOff, 580, 180, VisualPoint(2.20f, 2.85f)),
    ), channelFeeder),
    onCourt("wide-forehand-dive-save", midBase, buildList {
        for (right in listOf(true, false)) {
            add(PoseKeyframe("Reset", readyStance, 600, 220, midBase))
            add(PoseKeyframe("Split-step", splitStepHop, 285, 0))
            add(PoseKeyframe("Reach low", if (right) wideReachLow else backhandReach(wideReachLow),
                570, 180, VisualPoint(if (right) 5.45f else 0.65f, 3.70f), ShuttleArc.DEFENCE_LIFT))
            add(PoseKeyframe("Lift and recover", if (right) lowDefenceLift else backhandReach(lowDefenceLift), 470, 80))
        }
    }),
    corners("half-court-consistency-20", VisualPoint(4.65f, 1.15f), VisualPoint(4.70f, 5.65f), base = halfBase),
    corners("tumbling-net-spin-duel", frontRight, frontLeft, base = frontBase, front = netSpinTouch, frontCue = "Brush early"),
    onCourt("cross-net-and-hold-deception", frontBase, buildList {
        for (target in listOf(frontRight, frontLeft)) {
            val right = target == frontRight
            add(PoseKeyframe("Reset", readyStance, 670, 220, frontBase))
            add(PoseKeyframe("Hold still", if (right) forecourtLunge else backhandReach(forecourtLunge), 570, 460))
            add(PoseKeyframe("Flick across", if (right) netSpinTouch else backhandReach(netSpinTouch),
                285, 165, target, ShuttleArc.DROP_NET))
        }
    }),
    onCourt("low-flick-serve-third-shot", midBase, buildList {
        for (spot in listOf(rightServeSpot, leftServeSpot)) {
            add(PoseKeyframe("Set shuttle", serveReady, 780, 450, spot))
            if (spot == rightServeSpot) {
                add(PoseKeyframe("Low serve", serveFlickFinish, 415, 130, spot, ShuttleArc.SERVE))
            } else {
                add(PoseKeyframe("Flick serve", serveFlickFinish, 335, 100, spot, ShuttleArc.FLICK_SERVE))
            }
            add(PoseKeyframe("Racket up", readyStance, 510, 160))
            add(PoseKeyframe("Third shot", flatDrivePunch, 370, 190, midBase, ShuttleArc.FLAT_DRIVE))
        }
    }, VisualPoint(2.20f, 0f)),
    onCourt("serve-receive-rush-and-push", midBase, buildList {
        for ((spot, target) in listOf(rightReceiveSpot to frontRight, leftReceiveSpot to frontLeft)) {
            add(PoseKeyframe("Racket high", receiveStance, 630, 310, spot))
            add(PoseKeyframe("Rush forward", pushOff, 330, 45))
            add(PoseKeyframe("Push flat", netSpinTouch, 400, 180, target, ShuttleArc.FLAT_DRIVE))
            add(PoseKeyframe("Recover", readyStance, 620, 190, midBase))
        }
    }, VisualPoint(2.50f, 0f)),
)

private val splitWide = standingTall.copy(
    ankleL = sideLungeRight.ankleL, ankleR = sideLungeRight.ankleR,
    kneeL = VisualPoint(0.33f, 0.72f), kneeR = VisualPoint(0.67f, 0.72f),
    hipL = VisualPoint(0.44f, 0.56f), hipR = VisualPoint(0.56f, 0.56f),
    wristL = VisualPoint(0.47f, 0.40f), wristR = VisualPoint(0.53f, 0.40f),
)
private val backStep = PoseFigure(
    head = VisualPoint(0.31f, 0.16f), neck = VisualPoint(0.31f, 0.23f),
    shoulderL = VisualPoint(0.25f, 0.26f), shoulderR = VisualPoint(0.37f, 0.26f),
    elbowL = VisualPoint(0.21f, 0.40f), elbowR = VisualPoint(0.41f, 0.40f),
    wristL = VisualPoint(0.22f, 0.52f), wristR = VisualPoint(0.40f, 0.52f),
    hipL = VisualPoint(0.27f, 0.51f), hipR = VisualPoint(0.35f, 0.51f),
    kneeL = VisualPoint(0.26f, 0.70f), kneeR = VisualPoint(0.36f, 0.70f),
    ankleL = dropLungeBrake.ankleL, ankleR = VisualPoint(0.37f, POSE_GROUND_Y),
)
private val balance = standingTall.copy(
    ankleR = singleLegRdlHinge.ankleR, kneeR = VisualPoint(0.51f, 0.70f),
    ankleL = VisualPoint(0.37f, 0.83f),
)
private val squatStart = standingTall.copy(
    ankleL = spanishSquatHold.ankleL, ankleR = spanishSquatHold.ankleR,
    kneeL = VisualPoint(0.56f, 0.70f), kneeR = VisualPoint(0.61f, 0.70f),
)
private val otherTap = plankBase.copy(
    elbowL = VisualPoint(0.78f, 0.69f), wristL = plankBase.shoulderR,
)
private val clockBalance = standingTall.copy(ankleL = clockReachFront.ankleL, ankleR = VisualPoint(0.54f, 0.82f))

private fun offCourt(
    id: String,
    vararg frames: PoseKeyframe,
    equipment: Equipment = Equipment.NONE,
    sideOn: Boolean = false,
) = ExerciseVisual(id, null, PoseSequence(frames.toList(), equipment, sideOn))

private val floorVisuals = listOf(
    offCourt("split-squat-endurance",
        PoseKeyframe("Drive up", splitSquatTop, 880, 330),
        PoseKeyframe("Lower for 2 seconds", splitSquatBottom, 2000, 360), sideOn = true),
    offCourt("lateral-bounds-split-jumps",
        PoseKeyframe("Stick the landing", boundLeft, 380, 380),
        PoseKeyframe("Bound across", airScissorSwap, 315, 0),
        PoseKeyframe("Land opposite", boundRight, 330, 390),
        PoseKeyframe("Spring up", pogoAirborne, 300, 0),
        PoseKeyframe("Land wide", plyoSplitJump, 300, 190),
        PoseKeyframe("Push off", pogoAirborne, 280, 0)),
    offCourt("lunge-deceleration-pushback",
        PoseKeyframe("Push back", backStep, 670, 450),
        PoseKeyframe("Lunge and brake", dropLungeBrake, 630, 1000), sideOn = true),
    offCourt("pogo-split-step-hops",
        PoseKeyframe("Quick contact", jumpRopeLand, 240, 85),
        PoseKeyframe("Spring up", pogoAirborne, 240, 0),
        PoseKeyframe("Land wide", plyoSplitJump, 290, 115),
        PoseKeyframe("Rebound", pogoAirborne, 285, 0)),
    offCourt("single-leg-rdl-balance",
        PoseKeyframe("Stand tall", balance, 1150, 460),
        PoseKeyframe("Hinge at hips", singleLegRdlHinge, 1520, 590)),
    offCourt("copenhagen-adductor-hold",
        PoseKeyframe("Centre", splitWide, 680, 160),
        PoseKeyframe("Sit to one side", sideLungeRight, 940, 530),
        PoseKeyframe("Centre", splitWide, 680, 160),
        PoseKeyframe("Switch sides", sideLungeLeft, 940, 530)),
    offCourt("rotational-core-chop",
        PoseKeyframe("Coil from hips", coreCoilLeft, 980, 350),
        PoseKeyframe("Rotate across", coreWhipRight, 580, 265)),
    offCourt("plank-shoulder-taps",
        PoseKeyframe("Brace", plankBase, 575, 240),
        PoseKeyframe("Tap shoulder", plankShoulderTap, 680, 320),
        PoseKeyframe("Hand down", plankBase, 575, 240),
        PoseKeyframe("Switch hands", otherTap, 680, 320)),
    offCourt("eccentric-calf-ankle-control",
        PoseKeyframe("Lower for 3 seconds", calfRaiseLow, 3000, 280),
        PoseKeyframe("Rise onto toes", calfRaiseHigh, 1000, 320), equipment = Equipment.CALF),
    offCourt("shoulder-external-rotation-prehab",
        PoseKeyframe("Lower slowly", shoulderPrehabStart, 2000, 240),
        PoseKeyframe("Rotate and hold", shoulderPrehabOpen, 1050, 750), equipment = Equipment.SHOULDER_BAND),
    offCourt("forearm-pronation-supination",
        PoseKeyframe("Turn palm up", forearmSupinate, 1050, 350),
        PoseKeyframe("Turn palm down", forearmSupinate, 860, 350), equipment = Equipment.LEVER),
    offCourt("towel-wringers-pinch-grip",
        PoseKeyframe("Twist and squeeze", gripTwistA, 720, 2000),
        PoseKeyframe("Reverse and hold", gripTwistB, 720, 2000), equipment = Equipment.TOWEL),
    offCourt("finger-extension-wrist-prehab",
        PoseKeyframe("Extend wrists", wristExtUp, 960, 780),
        PoseKeyframe("Lower for 3 seconds", wristExtDown, 3000, 270), equipment = Equipment.WEIGHT),
    offCourt("spanish-squat-patellar-hold",
        PoseKeyframe("Stand tall", squatStart, 980, 380),
        PoseKeyframe("Sit back and hold", spanishSquatHold, 1350, 3000), equipment = Equipment.KNEE_BAND, sideOn = true),
    offCourt("bulgarian-split-squat",
        PoseKeyframe("Drive up", bulgarianTop, 850, 340),
        PoseKeyframe("Lower for 2 seconds", bulgarianBottom, 2000, 330), equipment = Equipment.BENCH, sideOn = true),
    offCourt("nordic-hamstring-glute-bridge",
        PoseKeyframe("Lower for 3 seconds", gluteBridgeLow, 3000, 300),
        PoseKeyframe("Lift and hold", gluteBridgeHigh, 920, 1000)),
    offCourt("single-leg-clock-reaches",
        PoseKeyframe("Balance", clockBalance, 480),
        PoseKeyframe("Reach forward", clockReachFront, 610, 310),
        PoseKeyframe("Centre", clockBalance, 480),
        PoseKeyframe("Reach out", clockReachSide, 610, 310),
        PoseKeyframe("Centre", clockBalance, 480),
        PoseKeyframe("Reach back", clockReachBack, 610, 310)),
    offCourt("jump-rope-intervals",
        PoseKeyframe("Land softly", jumpRopeLand, 455, 90),
        PoseKeyframe("Clear the rope", jumpRopeAir, 365, 0), equipment = Equipment.ROPE),
    offCourt("med-ball-overhead-slam",
        PoseKeyframe("Reach overhead", slamHigh, 1040, 340),
        PoseKeyframe("Slam down", slamDown, 500, 260), equipment = Equipment.MEDICINE_BALL),
    offCourt("depth-drop-lateral-exit",
        PoseKeyframe("Step off box", depthDropStart, 900, 430),
        PoseKeyframe("Absorb landing", plyoSplitJump, 465, 95),
        PoseKeyframe("Cut sideways", airScissorSwap, 300, 0),
        PoseKeyframe("Stick the landing", boundRight, 340, 1000), equipment = Equipment.BOX),
    offCourt("scissor-split-jumps",
        PoseKeyframe("Load split stance", dropLungeBrake, 375, 350),
        PoseKeyframe("Switch in air", airScissorSwap, 385, 0),
        PoseKeyframe("Land opposite", oppositeSide(dropLungeBrake), 375, 350),
        PoseKeyframe("Switch in air", oppositeSide(airScissorSwap), 385, 0)),
    offCourt("prone-ytw-scapular-raises",
        PoseKeyframe("Raise into Y", hingeY, 940, 1000),
        PoseKeyframe("Open into T", hingeT, 860, 580),
        PoseKeyframe("Pull into W", hingeW, 790, 540)),
    offCourt("single-arm-band-row",
        PoseKeyframe("Reach forward", rowReach, 1250, 300),
        PoseKeyframe("Draw elbow back", rowPull, 810, 440), equipment = Equipment.ROW_BAND),
    offCourt("half-kneeling-overhead-press",
        PoseKeyframe("Lower to shoulder", halfKneelRack, 2000, 330),
        PoseKeyframe("Press overhead", halfKneelPress, 900, 450), equipment = Equipment.WEIGHT),
    offCourt("plyo-incline-pushups",
        PoseKeyframe("Lower chest", pushupLow, 945, 140),
        PoseKeyframe("Drive up", pushupExplode, 390, 0),
        PoseKeyframe("Catch softly", plankBase, 315, 240)),
    offCourt("pallof-press-anti-rotation",
        PoseKeyframe("Return to chest", pallofIn, 900, 280),
        PoseKeyframe("Press and resist", pallofOut, 830, 940), equipment = Equipment.PALLOF_BAND),
    offCourt("side-plank-reach-through",
        PoseKeyframe("Open up", sidePlankOpen, 1100, 530),
        PoseKeyframe("Thread under", sidePlankThread, 1260, 300)),
    offCourt("dead-bug-core-control",
        PoseKeyframe("Brace", deadBugCenter, 820, 210),
        PoseKeyframe("Extend opposite limbs", deadBugExtendA, 1060, 410),
        PoseKeyframe("Return to centre", deadBugCenter, 820, 210),
        PoseKeyframe("Switch sides", deadBugExtendB, 1060, 410)),
    offCourt("quadruped-thoracic-rotation",
        PoseKeyframe("Thread under", quadrupedThread, 1270, 370),
        PoseKeyframe("Rotate open", quadrupedOpen, 1360, 490)),
    offCourt("walking-lunge-thoracic-twist",
        PoseKeyframe("Long lunge", deepLungeHandsDown, 1170, 400),
        PoseKeyframe("Rotate open", deepLungeTwistOpen, 1030, 660), sideOn = true),
    offCourt("wall-shuttle-drive-rally",
        PoseKeyframe("Racket up", readyStance, 335, 85),
        PoseKeyframe("Forehand tap", flatDrivePunch, 290, 85, shot = ShuttleArc.FLAT_DRIVE),
        PoseKeyframe("Reset", readyStance, 330, 85),
        PoseKeyframe("Backhand tap", bodyDeflectBackhand, 310, 95, shot = ShuttleArc.FLAT_DRIVE)),
    offCourt("tennis-ball-wall-reaction",
        PoseKeyframe("Catch and throw", tossCatchRight, 770, 230),
        PoseKeyframe("Switch hands", tossCatchLeft, 770, 230), equipment = Equipment.TENNIS_BALL),
    offCourt("cone-box-alactic-intervals",
        PoseKeyframe("Brake low", plyoSplitJump, 440, 120),
        PoseKeyframe("Drive out", coneSprintRight, 475, 175),
        PoseKeyframe("Brake low", plyoSplitJump, 440, 120),
        PoseKeyframe("Cut across", coneSprintLeft, 475, 175), equipment = Equipment.CONES),
)

internal val visualIndex = (courtVisuals + floorVisuals).associateBy { it.exerciseId }
