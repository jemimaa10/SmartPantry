package com.example.mts.ui.auth

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.example.mts.R
import com.example.mts.ui.theme.Carrot
import com.example.mts.ui.theme.CarrotSoft
import com.example.mts.ui.theme.Honey
import com.example.mts.ui.theme.HoneySoft
import com.example.mts.ui.theme.Leaf
import com.example.mts.ui.theme.LeafSoft
import kotlinx.coroutines.launch

private const val PREFS = "onboarding"
private const val KEY_SEEN = "seen"

/** True once the intro was finished or skipped; it is shown only before the first sign-in. */
fun onboardingSeen(context: Context): Boolean =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SEEN, false)

fun markOnboardingSeen(context: Context) =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(KEY_SEEN, true) }

private class IntroPage(
    val icon: ImageVector,
    @StringRes val title: Int,
    @StringRes val body: Int,
    val tint: @Composable () -> Color,
    val circle: @Composable () -> Color,
)

private val pages = listOf(
    IntroPage(Icons.Filled.Inventory2, R.string.intro_pantry_title, R.string.intro_pantry_body, { Leaf }, { LeafSoft }),
    IntroPage(Icons.Filled.RestaurantMenu, R.string.intro_recipes_title, R.string.intro_recipes_body, { Carrot }, { CarrotSoft }),
    IntroPage(Icons.Filled.NotificationsActive, R.string.intro_expiry_title, R.string.intro_expiry_body, { Honey }, { HoneySoft }),
)

/** A three-page intro to what Tastie does; [onDone] runs on finishing or skipping. */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val pager = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == pages.lastIndex

    // A Surface gives the text the theme's content colour, light or dark.
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)) {
            Box(Modifier.fillMaxWidth().height(48.dp)) {
                if (!last) {
                    TextButton(onDone, Modifier.align(Alignment.CenterEnd)) { Text(stringResource(R.string.intro_skip)) }
                }
            }
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { index ->
                val page = pages[index]
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(160.dp).background(page.circle(), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(page.icon, null, Modifier.size(72.dp), tint = page.tint())
                    }
                    Spacer(Modifier.height(40.dp))
                    Text(
                        stringResource(page.title),
                        style = MaterialTheme.typography.headlineSmall,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(page.body),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalArrangement = Arrangement.Center) {
                repeat(pages.size) { index ->
                    val current = index == pager.currentPage
                    Box(
                        Modifier
                            .padding(horizontal = 4.dp)
                            .size(width = if (current) 24.dp else 8.dp, height = 8.dp)
                            .background(
                                if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                CircleShape,
                            ),
                    )
                }
            }
            Button(
                onClick = { if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                modifier = Modifier.fillMaxWidth().height(52.dp).testTag("intro-next"),
            ) {
                Text(stringResource(if (last) R.string.intro_start else R.string.intro_next))
            }
        }
    }
}
