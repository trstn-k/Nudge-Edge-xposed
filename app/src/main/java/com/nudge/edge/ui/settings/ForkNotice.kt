package com.nudge.edge.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ForkRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/*
 * Personal fork only (not part of any upstream PR): the "About Nudge" links point at the original project,
 * so before opening one, tell the user this build is a fork and offer the fork's page instead.
 */

internal const val FORK_REPO_URL = "https://github.com/trstn-k/Nudge-Edge-xposed"

@Stable
class ForkLinkGate {
    internal var pending: PendingForkLink? by mutableStateOf(null)

    /** Shows the fork notice; [openOriginal] runs only if the user chooses the original project. */
    fun open(forkUrl: String = FORK_REPO_URL, openOriginal: () -> Unit) {
        pending = PendingForkLink(forkUrl, openOriginal)
    }
}

internal data class PendingForkLink(val forkUrl: String, val openOriginal: () -> Unit)

@Composable
fun rememberForkLinkGate(): ForkLinkGate = remember { ForkLinkGate() }

@Composable
fun ForkLinkDialog(gate: ForkLinkGate) {
    val link = gate.pending ?: return
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = { gate.pending = null },
        icon = { Icon(imageVector = Icons.Rounded.ForkRight, contentDescription = null) },
        title = { Text("You're using a fork of Nudge") },
        text = {
            Text(
                "This build is a modified version of Nudge (custom colors and the Vector back-gesture " +
                    "module). It is not made or supported by the original developer, so please report " +
                    "problems with it on the fork's page:\n\n${FORK_REPO_URL.removePrefix("https://")}\n\n" +
                    "You can still continue to the original Nudge."
            )
        },
        confirmButton = {
            TextButton(onClick = {
                gate.pending = null
                openUrlInDefaultBrowser(context, link.forkUrl)
            }) { Text("Open fork page") }
        },
        dismissButton = {
            TextButton(onClick = {
                gate.pending = null
                link.openOriginal()
            }) { Text("Continue to original") }
        }
    )
}
