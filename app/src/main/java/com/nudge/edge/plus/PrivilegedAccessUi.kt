package com.nudge.edge.plus

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Settings tab, inside the Shizuku / Root card: offers root while neither Shizuku nor root is in use.
 * Shizuku stays the first choice; this is for phones without it.
 */
@Composable
fun UseRootButton(mode: PrivilegedAccess.Mode) {
    if (mode != PrivilegedAccess.Mode.NONE) return
    val context = LocalContext.current
    val appName = remember { context.applicationInfo.loadLabel(context.packageManager).toString() }
    var asking by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "No Shizuku? Rooted phones (KernelSU, Magisk, APatch) can use root instead.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedButton(
            onClick = {
                asking = true
                PrivilegedAccess.requestRoot { granted ->
                    asking = false
                    val message = if (granted) {
                        "Root access granted"
                    } else {
                        "No root access. Allow $appName in your root manager (KernelSU: Superuser list), then try again."
                    }
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                }
            },
            enabled = !asking,
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            Text(if (asking) "Asking for root…" else "Use root", fontWeight = FontWeight.SemiBold)
        }
    }
}
