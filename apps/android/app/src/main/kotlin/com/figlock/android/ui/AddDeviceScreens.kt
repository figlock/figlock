package com.figlock.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Laptop
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.figlock.android.R
import com.figlock.android.theme.FLRadius
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FLWeight
import com.figlock.android.theme.FigLock
import com.figlock.android.vault.AddDeviceModel
import com.figlock.android.vault.AddFailure
import com.figlock.android.vault.AddPhase
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The top of Settings > Devices: what adding a device means, and the button that starts it. The new device finds the
 * vault in Google Drive, so the button is off, with the reason under it, while sync is off ([canAdd] false). A phone the
 * vault removed ([removed]) cannot add anyone, and says so rather than asking for sync it cannot turn on.
 */
@Composable
fun AddDeviceBanner(
    canAdd: Boolean,
    removed: Boolean,
    onAdd: () -> Unit,
) {
    GroupCard {
        Column(
            modifier = Modifier.padding(FLSpace.s5),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FLSpace.s4),
        ) {
            DevicesIllustration()
            Text(
                stringResource(R.string.devices_add_intro),
                style = flText(FLText.md, color = FigLock.colors.textSecondary),
                textAlign = TextAlign.Center,
            )
            PrimaryButton(stringResource(R.string.devices_add), onAdd, enabled = canAdd)
            if (!canAdd) {
                Text(
                    stringResource(
                        if (removed) R.string.devices_add_removed_hint else R.string.devices_add_needs_sync_hint,
                    ),
                    style = flText(FLText.sm, color = FigLock.colors.textSecondary),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** A laptop and a phone on a soft disc with a lock between them. Decoration only; one description for TalkBack. */
@Composable
private fun DevicesIllustration() {
    val c = FigLock.colors
    val description = stringResource(R.string.devices_add_illustration)
    Box(
        modifier =
            Modifier
                .size(112.dp)
                .background(c.primarySubtle, CircleShape)
                .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(FLSpace.s2)) {
            Icon(Icons.Filled.Laptop, contentDescription = null, tint = c.primary, modifier = Modifier.size(44.dp))
            Icon(
                Icons.Filled.PhoneAndroid,
                contentDescription = null,
                tint = c.primary,
                modifier = Modifier.size(32.dp),
            )
        }
        Box(
            modifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 14.dp, end = 12.dp)
                    .size(28.dp)
                    .background(c.primary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Lock, contentDescription = null, tint = c.textOnPrimary, modifier = Modifier.size(14.dp))
        }
    }
}

/** The sheet over Devices: the code for the new device, then the request to approve. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddDeviceSheet(
    model: AddDeviceModel,
    onClose: () -> Unit,
) {
    val phase = model.phase
    val approving = phase is AddPhase.Approving
    val scope = rememberCoroutineScope()
    val sheet =
        rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { !approving },
        )
    ModalBottomSheet(
        onDismissRequest = { if (!approving) onClose() },
        sheetState = sheet,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier =
                Modifier
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = FLSpace.s6, vertical = FLSpace.s2),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FLSpace.s4),
        ) {
            Text(
                stringResource(R.string.devices_add_title),
                style = flText(FLText.xl, FLWeight.medium),
                modifier = Modifier.semantics { heading() },
            )
            when (phase) {
                AddPhase.Preparing -> {
                    CircularProgressIndicator(modifier = Modifier.padding(vertical = FLSpace.s6))
                }

                AddPhase.Approving -> {
                    BusyRow(stringResource(R.string.devices_add_approving))
                }

                AddPhase.Showing -> {
                    model.invite?.let { CodeCard(it.code, it.qrRows, it.expiresAtMs) }
                }

                is AddPhase.Asking -> {
                    AskCard(model, phase, onDecline = {
                        model.decline()
                        onClose()
                    }, onApprove = { scope.launch { model.approve() } })
                }

                is AddPhase.Added -> {
                    AddedCard(phase.name)
                }

                AddPhase.Expired -> {
                    RetryCard(stringResource(R.string.devices_add_expired)) { scope.launch { model.start() } }
                }

                is AddPhase.Failed -> {
                    RetryCard(stringResource(failureText(phase.reason))) { scope.launch { model.start() } }
                }

                is AddPhase.UploadFailed -> {
                    Notice(stringResource(R.string.devices_add_upload_pending), isError = true)
                    PrimaryButton(
                        stringResource(R.string.devices_add_retry_upload),
                        { scope.launch { model.retryUploads() } },
                    )
                }
            }
            if (phase !is AddPhase.Asking) {
                PlainButton(
                    stringResource(
                        if (phase is AddPhase.Added) R.string.devices_add_done else R.string.devices_add_close,
                    ),
                    onClose,
                    enabled = !approving,
                )
            }
        }
    }
}

private fun failureText(failure: AddFailure): Int =
    when (failure) {
        AddFailure.NeedsSync -> R.string.devices_add_needs_sync
        AddFailure.NoStorage -> R.string.devices_add_no_storage
        AddFailure.NotAllowed -> R.string.devices_add_not_allowed
        AddFailure.Storage -> R.string.devices_add_storage
        AddFailure.Invite, AddFailure.Failed -> R.string.devices_add_failed
    }

@Composable
private fun RetryCard(
    text: String,
    onRetry: () -> Unit,
) {
    Notice(text, isError = true)
    PrimaryButton(stringResource(R.string.devices_add_again), onRetry)
}

@Composable
private fun AddedCard(name: String) {
    val c = FigLock.colors
    Column(
        modifier = Modifier.padding(top = FLSpace.s4).semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(FLSpace.s3),
    ) {
        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = c.success, modifier = Modifier.size(48.dp))
        Text(
            stringResource(R.string.devices_add_added, name),
            style = flText(FLText.lg, FLWeight.semibold),
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.devices_add_added_note),
            style = flText(FLText.base, color = c.textSecondary),
            textAlign = TextAlign.Center,
        )
    }
}

/** The code and QR for the new device to scan or type, with the time left and what the phone is waiting for. */
@Composable
private fun CodeCard(
    code: String,
    qrRows: List<String>,
    expiresAtMs: Long,
) {
    val c = FigLock.colors
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(expiresAtMs) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val left = ((expiresAtMs - now) / 1_000).coerceAtLeast(0)
    Text(
        stringResource(R.string.devices_add_instructions),
        style = flText(FLText.base, color = c.textSecondary),
        textAlign = TextAlign.Center,
    )
    QrView(qrRows, modifier = Modifier.widthIn(max = 260.dp).fillMaxWidth())
    Text(
        code,
        style = flText(FLText.lg).copy(fontFamily = FontFamily.Monospace),
        maxLines = 1,
        softWrap = false,
    )
    Text(
        stringResource(R.string.devices_add_valid, left / 60, left % 60),
        style = flText(FLText.base, color = c.textSecondary),
    )
    BusyRow(stringResource(R.string.devices_add_waiting))
}

/** The request that came back: compare the fingerprint, then approve or decline. */
@Composable
private fun AskCard(
    model: AddDeviceModel,
    phase: AddPhase.Asking,
    onDecline: () -> Unit,
    onApprove: () -> Unit,
) {
    val c = FigLock.colors
    Text(
        stringResource(R.string.devices_add_ask, phase.ask.deviceName),
        style = flText(FLText.lg, FLWeight.semibold),
        textAlign = TextAlign.Center,
    )
    Text(
        stringResource(R.string.devices_add_compare),
        style = flText(FLText.base, color = c.textSecondary),
        textAlign = TextAlign.Center,
    )
    Text(
        phase.ask.fingerprint,
        style = flText(FLText.lg).copy(fontFamily = FontFamily.Monospace),
        textAlign = TextAlign.Center,
    )
    if (model.needsSecretKey) {
        LabeledField(
            label = stringResource(R.string.devices_add_secret_key),
            value = model.typedSecretKey,
            onValueChange = { model.typedSecretKey = it },
            mono = true,
            formatKey = true,
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                ),
        )
    }
    model.approvalError?.let {
        Notice(
            stringResource(
                when (it) {
                    AddDeviceModel.ApprovalError.SecretKeyNeeded -> R.string.problem_secret_key_needed
                    AddDeviceModel.ApprovalError.NotYou -> R.string.devices_add_not_you
                },
            ),
            isError = true,
        )
    }
    PrimaryButton(stringResource(R.string.devices_add_approve), onApprove)
    PlainButton(stringResource(R.string.devices_add_decline), onDecline)
}

/** QR modules drawn as squares with a quiet zone, dark on white so any scanner reads it in dark mode too. */
@Composable
fun QrView(
    rows: List<String>,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.devices_add_qr)
    Canvas(
        modifier =
            modifier
                .aspectRatio(1f)
                .semantics { contentDescription = description },
    ) {
        val count = rows.size + 2 * QUIET_ZONE
        val cell = size.minDimension / count
        drawRoundRect(
            Color.White,
            size = size,
            cornerRadius =
                androidx.compose.ui.geometry
                    .CornerRadius(FLRadius.lg.toPx()),
        )
        rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, module ->
                if (module == '1') {
                    drawRect(
                        Color.Black,
                        topLeft = Offset((x + QUIET_ZONE) * cell, (y + QUIET_ZONE) * cell),
                        size = Size(cell, cell),
                    )
                }
            }
        }
    }
}

private const val QUIET_ZONE = 4
