package com.sohail.sift.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.Button
import androidx.glance.ButtonDefaults
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.sohail.sift.MainActivity
import com.sohail.sift.data.local.WidgetSnapshot
import com.sohail.sift.data.local.WidgetSnapshotStore
import com.sohail.sift.data.local.WidgetSync
import com.sohail.sift.domain.Formatters

class SiftWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = WidgetSnapshotStore(context).load()
        provideContent {
            SiftWidgetContent(snapshot)
        }
    }

    companion object {
        const val EXTRA_START_QUICK_SPRINT = "com.sohail.sift.extra.START_QUICK_SPRINT"
        private val KEY_SPRINT = ActionParameters.Key<Boolean>(EXTRA_START_QUICK_SPRINT)
    }

    @Composable
    private fun SiftWidgetContent(snapshot: WidgetSnapshot) {
        val surfaceColor = ColorProvider(Color(0xFF101319))
        val whiteText = ColorProvider(Color(0xFFF4F6FA))
        val mutedText = ColorProvider(Color(0xFF99A3B8))
        val emerald = Color(0xFF28D17C)
        val deepInk = ColorProvider(Color(0xFF062617))

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(surfaceColor)
                .cornerRadius(22.dp)
                .padding(16.dp)
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.Vertical.CenterVertically
            ) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = when {
                            snapshot.isLocked -> "Sift locked"
                            snapshot.totalCount == 0 -> "Sift Ready"
                            else -> "${snapshot.unsortedCount} photos left"
                        },
                        style = TextStyle(
                            color = whiteText,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Spacer(modifier = GlanceModifier.height(2.dp))
                    val detailLine = if (snapshot.isLocked) {
                        "Unlock in app to view gallery details"
                    } else {
                        buildString {
                            if (snapshot.confirmedRemovedBytes > 0L) {
                                append("${Formatters.formatBytes(snapshot.confirmedRemovedBytes)} removed")
                            } else if (snapshot.trashedBytes > 0L) {
                                append("${Formatters.formatBytes(snapshot.trashedBytes)} in Phone Trash")
                            } else if (snapshot.videoBytes > 0L) {
                                append("${Formatters.formatBytes(snapshot.videoBytes)} videos")
                            } else {
                                append("100% offline gallery triage")
                            }
                            if (snapshot.streakDays > 0) {
                                append(" · ${snapshot.streakDays}d streak")
                            }
                        }
                    }
                    Text(
                        text = detailLine,
                        style = TextStyle(
                            color = mutedText,
                            fontSize = 12.sp
                        )
                    )
                }
            }

            Spacer(modifier = GlanceModifier.height(12.dp))

            Button(
                text = if (!snapshot.isLocked && snapshot.unsortedCount > 0) "Quick sprint" else "Open Sift",
                onClick = actionStartActivity<MainActivity>(
                    actionParametersOf(KEY_SPRINT to (!snapshot.isLocked && snapshot.unsortedCount > 0))
                ),
                colors = ButtonDefaults.buttonColors(
                    backgroundColor = ColorProvider(emerald),
                    contentColor = deepInk
                ),
                modifier = GlanceModifier.fillMaxWidth()
            )
        }
    }
}

class SiftWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SiftWidget()
}

class GlanceWidgetSync(private val context: Context) : WidgetSync {
    private val store = WidgetSnapshotStore(context)

    override suspend fun publish(snapshot: WidgetSnapshot) {
        store.save(snapshot)
        runCatching { SiftWidget().updateAll(context) }
    }
}
