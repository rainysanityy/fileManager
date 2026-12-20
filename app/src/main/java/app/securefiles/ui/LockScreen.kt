// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.securefiles.R
import kotlinx.coroutines.delay

private fun secondsOf(millis: Long): Int = ((millis + 999) / 1000).toInt()

@Composable
fun LockScreen(onUnlock: () -> Unit, remainingLockout: () -> Long) {
    // Seconds left of an enforced wait after repeated failed attempts; 0 when free.
    val waitSeconds by produceState(initialValue = secondsOf(remainingLockout())) {
        while (true) {
            value = secondsOf(remainingLockout())
            delay(1_000)
        }
    }
    // Ask straight away; the button is the retry path after a cancelled prompt.
    LaunchedEffect(Unit) { if (remainingLockout() == 0L) onUnlock() }

    // The cookie behind the lock turns slowly; only the shape rotates, not the icon.
    val transition = rememberInfiniteTransition(label = "lock")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 30_000, easing = LinearEasing)),
        label = "angle",
    )

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(168.dp)
                        .graphicsLayer { rotationZ = angle }
                        .clip(MaterialShapes.Cookie12Sided.toShape())
                        .background(MaterialTheme.colorScheme.primaryContainer),
                )
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Spacer(Modifier.height(32.dp))
            Text(
                text = stringResource(R.string.lock_title),
                style = MaterialTheme.typography.displaySmallEmphasized,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (waitSeconds > 0) {
                    pluralStringResource(R.plurals.lock_wait, waitSeconds, waitSeconds)
                } else {
                    stringResource(R.string.lock_body)
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(32.dp))
            Button(
                onClick = onUnlock,
                enabled = waitSeconds == 0,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.height(56.dp),
            ) {
                Text(stringResource(R.string.lock_unlock), style = MaterialTheme.typography.titleMediumEmphasized)
            }
        }
    }
}
