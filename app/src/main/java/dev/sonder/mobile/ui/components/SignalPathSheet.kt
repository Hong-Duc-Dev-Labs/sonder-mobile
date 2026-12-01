package dev.sonder.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.sonder.mobile.R
import dev.sonder.mobile.playback.SignalPathState
import dev.sonder.mobile.ui.theme.SonderFiguresStyle
import dev.sonder.mobile.ui.theme.SonderTokens

/**
 * Truthful Signal Path modal sheet showing Source → Transport → Android Output
 * (`USB Bit-Perfect` `#6fcf97` vs `OS Mixer` `#f2c94c`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignalPathSheet(
    signalPath: SignalPathState,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SonderTokens.GlassTint,
        contentColor = SonderTokens.Ink,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(
                            if (signalPath.isBitPerfect) SonderTokens.Ok else SonderTokens.Warn,
                        ),
                )
                Column {
                    Text(
                        text = stringResource(R.string.signal_path_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = signalPath.summary,
                        style = SonderFiguresStyle.copy(color = SonderTokens.Ink2),
                    )
                }
            }

            signalPath.stages.forEach { stage ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(SonderTokens.Soft)
                        .border(1.dp, SonderTokens.Hairline, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (stage.isLossless) SonderTokens.Ok else SonderTokens.Warn),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stage.title,
                            style = MaterialTheme.typography.labelSmall,
                            color = SonderTokens.Ink3,
                        )
                        Text(
                            text = stage.detail,
                            style = SonderFiguresStyle.copy(color = SonderTokens.Ink),
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
