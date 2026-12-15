package com.example.mts.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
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
import com.example.mts.MainActivity
import com.example.mts.R
import com.example.mts.SmartPantryApp
import com.example.mts.data.ExpiringGroups
import com.example.mts.data.ExpiryStatus
import com.example.mts.data.PantryItem
import com.example.mts.ui.common.formatDateLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/** How many items fit on the widget; the rest are counted in a "+N more" line. */
internal const val WIDGET_ROWS = 4

/** The most urgent items first: expired, then today, then soon, each by date. */
internal fun widgetItems(groups: ExpiringGroups): List<PantryItem> =
    groups.expired.sortedBy { it.expiresAt.orEmpty() } +
        groups.expiringToday.sortedBy { it.expiresAt.orEmpty() } +
        groups.expiringSoon.sortedBy { it.expiresAt.orEmpty() }

private sealed interface WidgetState {
    data object SignedOut : WidgetState
    data object Failed : WidgetState
    data class Ready(val items: List<PantryItem>) : WidgetState
}

/** Home screen widget listing the pantry items closest to expiring; a tap opens the expiry tracker. */
class ExpiryWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as SmartPantryApp
        val state = when {
            !app.tokens.isSignedIn.first() -> WidgetState.SignedOut
            else -> try {
                WidgetState.Ready(widgetItems(app.api.expiring()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                WidgetState.Failed
            }
        }
        provideContent { GlanceTheme { Content(context, state) } }
    }

    @Composable
    private fun Content(context: Context, state: WidgetState) {
        val open = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_EXPIRY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val muted = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp)
        Column(
            GlanceModifier
                .fillMaxSize()
                .background(GlanceTheme.colors.widgetBackground)
                .cornerRadius(20.dp)
                .padding(14.dp)
                .clickable(actionStartActivity(open)),
        ) {
            Text(
                context.getString(R.string.widget_title),
                style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 15.sp, fontWeight = FontWeight.Bold),
            )
            Spacer(GlanceModifier.height(8.dp))
            when (state) {
                WidgetState.SignedOut -> Text(context.getString(R.string.widget_signed_out), style = muted)
                WidgetState.Failed -> Text(context.getString(R.string.widget_error), style = muted)
                is WidgetState.Ready -> if (state.items.isEmpty()) {
                    Text(context.getString(R.string.widget_empty), style = muted)
                } else {
                    state.items.take(WIDGET_ROWS).forEach { item -> ItemRow(context, item) }
                    val more = state.items.size - WIDGET_ROWS
                    if (more > 0) Text(context.getString(R.string.widget_more, more), style = muted)
                }
            }
        }
    }

    @Composable
    private fun ItemRow(context: Context, item: PantryItem) {
        val urgent = item.expiryStatus == ExpiryStatus.EXPIRED || item.expiryStatus == ExpiryStatus.TODAY
        val label = when (item.expiryStatus) {
            ExpiryStatus.EXPIRED -> context.getString(R.string.expired_title)
            ExpiryStatus.TODAY -> context.getString(R.string.expires_today)
            else -> item.expiresAt?.let(::formatDateLabel).orEmpty()
        }
        Row(GlanceModifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                item.name,
                GlanceModifier.defaultWeight(),
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
            )
            Text(
                label,
                style = TextStyle(
                    color = if (urgent) GlanceTheme.colors.error else GlanceTheme.colors.onSurfaceVariant,
                    fontSize = 12.sp,
                ),
                maxLines = 1,
            )
        }
    }

    companion object {
        /** Redraws every placed widget with fresh data; cheap when none is placed. */
        suspend fun refresh(context: Context) = ExpiryWidget().updateAll(context)
    }
}

class ExpiryWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ExpiryWidget()
}
