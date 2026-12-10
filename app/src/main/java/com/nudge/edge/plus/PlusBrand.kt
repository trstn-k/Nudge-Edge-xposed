package com.nudge.edge.plus

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nudge.edge.R

/*
 * The user-facing app name comes from R.string.app_name ("Nudge+" via src/plus/res, "Nudge" upstream), so texts in
 * upstream files only need a call here instead of a hard-coded fork name.
 */

@Composable
fun appName(): String = stringResource(R.string.app_name)

fun appName(context: Context): String = context.getString(R.string.app_name)
