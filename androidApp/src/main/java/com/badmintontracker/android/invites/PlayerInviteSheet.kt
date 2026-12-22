package com.badmintontracker.android.invites

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.badmintontracker.android.ui.components.VolleyaButton
import com.badmintontracker.android.ui.components.VolleyaButtonVariant
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.shared.invites.PlayerInviteCopy
import com.badmintontracker.shared.invites.formatInviteCode
import com.badmintontracker.shared.invites.qrPayloadForCode
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.Instant

/**
 * Bottom sheet presenting a single-use invite code, scannable QR code, copy,
 * native share sheet, regenerate, cancel, and optional phone-only matches warning.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerInviteSheet(
    playerName: String,
    code: String?,
    expiresAt: Instant?,
    phoneOnlyMatchCount: Int,
    loading: Boolean,
    onCopyCode: () -> Unit,
    onGenerateNewCode: () -> Unit,
    onCancelInvite: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val formattedCode = remember(code) { code?.let(::formatInviteCode) }
    val qrBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = code) {
        value = code?.let {
            withContext(Dispatchers.Default) {
                buildQrBitmap(qrPayloadForCode(it), sizePx = 512)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .courtsideContentWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = VolleyaSpacing.page)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = PlayerInviteCopy.inviteSheetTitle(playerName),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = PlayerInviteCopy.inviteSheetSubtitle(playerName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))

            if (loading && formattedCode == null) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(200.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(strokeWidth = 2.5.dp)
                }
            } else if (formattedCode != null) {
                val codeShape = RoundedCornerShape(VolleyaRadius.medium)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(codeShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant, codeShape)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, codeShape)
                        .clickable(role = Role.Button) {
                            copyInviteCodeToClipboard(context, formattedCode)
                            onCopyCode()
                        }
                        .padding(vertical = 16.dp, horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val density = LocalDensity.current
                    BoxWithConstraints(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        val fittedSp = with(density) {
                            (maxWidth / 6.8f).coerceIn(16.dp, 28.dp).toSp()
                        }
                        val targetSp = minOf(MaterialTheme.typography.headlineMedium.fontSize.value, fittedSp.value).sp
                        Text(
                            text = formattedCode,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = targetSp,
                                lineHeight = targetSp * 1.2f,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = targetSp * 0.08f,
                            ),
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = PlayerInviteCopy.TAP_TO_COPY,
                        style = MaterialTheme.typography.labelSmall,
                        color = VolleyaTheme.extended.accentDark,
                    )
                }

                val bitmap = qrBitmap
                if (bitmap != null) {
                    Spacer(Modifier.height(16.dp))
                    // Always white card with quiet zone so the QR scans reliably in dark theme too.
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(VolleyaRadius.medium))
                            .background(Color.White)
                            .padding(14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = "QR code for $formattedCode",
                            filterQuality = FilterQuality.None,
                            modifier = Modifier.size(188.dp),
                        )
                    }
                }

                if (expiresAt != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = PlayerInviteCopy.expiryCaption(expiresAt, System.currentTimeMillis()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (phoneOnlyMatchCount > 0) {
                    Spacer(Modifier.height(14.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(VolleyaRadius.small))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = PlayerInviteCopy.phoneOnlyMatchesNote(playerName, phoneOnlyMatchCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))
                VolleyaButton(
                    text = PlayerInviteCopy.SHARE_INVITE,
                    onClick = { shareInvite(context, playerName, code.orEmpty()) },
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                VolleyaButton(
                    text = PlayerInviteCopy.GENERATE_NEW_CODE,
                    onClick = onGenerateNewCode,
                    variant = VolleyaButtonVariant.Secondary,
                    loading = loading,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    TextButton(onClick = onCancelInvite, enabled = !loading) {
                        Text(
                            text = PlayerInviteCopy.ACCESS_CANCEL_INVITE,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

private fun copyInviteCodeToClipboard(context: Context, formattedCode: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val clip = ClipData.newPlainText("Volleya invite code", formattedCode).apply {
        val sensitiveKey = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ClipDescription.EXTRA_IS_SENSITIVE
        } else {
            "android.content.extra.IS_SENSITIVE"
        }
        description.extras = PersistableBundle().apply {
            putBoolean(sensitiveKey, true)
        }
    }
    clipboard.setPrimaryClip(clip)
}

private fun shareInvite(context: Context, playerName: String, code: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, PlayerInviteCopy.SHARE_SUBJECT)
        putExtra(Intent.EXTRA_TEXT, PlayerInviteCopy.shareInviteText(playerName, code))
    }
    context.startActivity(Intent.createChooser(send, PlayerInviteCopy.SHARE_INVITE))
}

internal fun buildQrBitmap(payload: String, sizePx: Int): ImageBitmap? = runCatching {
    val hints = mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.MARGIN to 1,
    )
    val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    val width = matrix.width
    val height = matrix.height
    val pixels = IntArray(width * height)
    for (y in 0 until height) {
        val offset = y * width
        for (x in 0 until width) {
            pixels[offset + x] = if (matrix.get(x, y)) AndroidColor.BLACK else AndroidColor.WHITE
        }
    }
    Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
}.getOrNull()
