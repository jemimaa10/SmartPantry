package com.example.mts.ui.recipe

import android.app.Application
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.mts.R
import com.example.mts.data.ConsumeItem
import com.example.mts.data.ConsumeRequest
import com.example.mts.data.PantryUsage
import com.example.mts.data.RecipeDetail
import com.example.mts.data.RecipeInstruction
import com.example.mts.data.toAppFailure
import com.example.mts.ui.common.BackBar
import com.example.mts.ui.common.BaseVm
import com.example.mts.ui.common.CollectMessages
import com.example.mts.ui.common.ErrorState
import com.example.mts.ui.common.Load
import com.example.mts.ui.common.LoadingState
import com.example.mts.ui.common.SoftCard
import com.example.mts.ui.common.formatQuantity
import com.example.mts.work.CookingTimerAlarm
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A step's countdown. While running, [endsAt] is the wall-clock time it rings. */
data class StepTimer(val remainingMs: Long, val endsAt: Long? = null) {
    val running get() = endsAt != null
    fun remainingAt(now: Long) = if (endsAt != null) (endsAt - now).coerceAtLeast(0) else remainingMs
}

class CookingVm(app: Application, handle: SavedStateHandle) : BaseVm(app) {
    private val key: String = checkNotNull(handle["key"])
    private val servings: Int? = handle.get<Int>("servings")?.takeIf { it > 0 }
    val state = MutableStateFlow<Load<RecipeDetail>>(Load.Loading)
    val timers = MutableStateFlow<Map<Int, StepTimer>>(emptyMap())
    val usage = MutableStateFlow<Load<List<PantryUsage>>?>(null)
    val finished = MutableStateFlow(false)

    init {
        load()
    }

    fun load() = state.load { api.recipe(key) }

    private fun alarmId(step: Int) = key.hashCode() * 31 + step

    fun startTimer(step: RecipeInstruction, title: String, body: String) {
        val seconds = step.timerSeconds ?: return
        val current = timers.value[step.step] ?: StepTimer(seconds * 1000L)
        if (current.running || current.remainingMs <= 0) return
        val endsAt = System.currentTimeMillis() + current.remainingMs
        CookingTimerAlarm.schedule(pantryApp, alarmId(step.step), endsAt, title, body)
        timers.update { it + (step.step to current.copy(endsAt = endsAt)) }
    }

    fun pauseTimer(step: Int) {
        val current = timers.value[step] ?: return
        CookingTimerAlarm.cancel(pantryApp, alarmId(step))
        timers.update { it + (step to StepTimer(current.remainingAt(System.currentTimeMillis()))) }
    }

    fun resetTimer(step: Int) {
        CookingTimerAlarm.cancel(pantryApp, alarmId(step))
        timers.update { it - step }
    }

    /** Asks which pantry items the dish used; with none to update, cooking simply ends. */
    fun finish() {
        usage.value = Load.Loading
        viewModelScope.launch {
            try {
                val used = api.pantryUsage(key, servings)
                if (used.isEmpty()) finished.value = true else usage.value = Load.Ready(used)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Updating the pantry is optional; never trap the cook on this screen.
                messages.emit(e.toAppFailure().message.orEmpty())
                finished.value = true
            }
        }
    }

    fun consume(items: List<ConsumeItem>, done: String) = act {
        if (items.isNotEmpty()) {
            api.consume(ConsumeRequest(items))
            messages.emit(done)
        }
        finished.value = true
    }

    fun skipPantryUpdate() {
        finished.value = true
    }

    override fun onCleared() {
        // Leaving cooking mode ends its timers, but one that already rang keeps its notification.
        val now = System.currentTimeMillis()
        timers.value.forEach { (step, timer) ->
            if (timer.endsAt != null && timer.endsAt > now) CookingTimerAlarm.cancel(pantryApp, alarmId(step))
        }
        super.onCleared()
    }
}

@Composable
fun CookingScreen(onExit: () -> Unit, vm: CookingVm = viewModel()) {
    CollectMessages(vm)
    val state by vm.state.collectAsState()
    val usage by vm.usage.collectAsState()
    val finished by vm.finished.collectAsState()
    val view = LocalView.current

    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(finished) { if (finished) onExit() }

    when (val current = state) {
        Load.Loading -> LoadingState()
        is Load.Failed -> ErrorState(current.message, vm::load)
        is Load.Ready -> Steps(current.value, vm, onExit)
    }

    when (val current = usage) {
        null, is Load.Failed -> Unit
        Load.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        is Load.Ready -> {
            val done = stringResource(R.string.pantry_updated)
            PantryUpdateDialog(current.value, onConfirm = { vm.consume(it, done) }, onSkip = vm::skipPantryUpdate)
        }
    }
}

@Composable
private fun Steps(recipe: RecipeDetail, vm: CookingVm, onExit: () -> Unit) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    val total = recipe.instructions.size
    val step = recipe.instructions.getOrNull(index)
    val isLast = index == total - 1
    val timers by vm.timers.collectAsState()
    val now by rememberNow(timers.values.any { it.running })

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { BackBar(recipe.title, onExit) },
        bottomBar = {
            Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = { index -= 1 },
                    enabled = index > 0,
                    modifier = Modifier.weight(1f).height(64.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.previous))
                }
                Button(
                    onClick = { if (isLast) vm.finish() else index += 1 },
                    modifier = Modifier.weight(1f).height(64.dp),
                ) {
                    Text(stringResource(if (isLast) R.string.finish else R.string.next))
                    if (!isLast) {
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, null)
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp)) {
            LinearProgressIndicator(
                progress = { if (total == 0) 0f else (index + 1f) / total },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.step_of, index + 1, total),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            // Timers keep running on other steps; show them so the cook can jump back.
            val elsewhere = timers.filter { (number, timer) -> timer.running && number != step?.step }
            if (elsewhere.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    elsewhere.forEach { (number, timer) ->
                        AssistChip(
                            onClick = { index = recipe.instructions.indexOfFirst { it.step == number }.coerceAtLeast(0) },
                            label = { Text(stringResource(R.string.timer_on_step, number, clock(timer.remainingAt(now)))) },
                            leadingIcon = { Icon(Icons.Filled.Timer, null, Modifier.size(18.dp)) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            AnimatedContent(step, Modifier.weight(1f), label = "step") { current ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Text(current?.text.orEmpty(), fontSize = 28.sp, lineHeight = 38.sp)
                    if (current?.timerSeconds != null) {
                        Spacer(Modifier.height(24.dp))
                        StepTimerCard(recipe, current, timers[current.step], now, vm)
                    }
                }
            }
        }
    }
}

/** The current time, ticking a few times a second while [ticking]. */
@Composable
private fun rememberNow(ticking: Boolean): androidx.compose.runtime.State<Long> {
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(ticking) {
        now.longValue = System.currentTimeMillis()
        while (ticking) {
            delay(250)
            now.longValue = System.currentTimeMillis()
        }
    }
    return now
}

private fun clock(ms: Long): String {
    val seconds = (ms + 999) / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

@Composable
private fun StepTimerCard(recipe: RecipeDetail, step: RecipeInstruction, timer: StepTimer?, now: Long, vm: CookingVm) {
    val total = (step.timerSeconds ?: 0) * 1000L
    val remaining = timer?.remainingAt(now) ?: total
    val running = timer?.running == true && remaining > 0
    val title = stringResource(R.string.timer_notification_title)
    val body = stringResource(R.string.timer_notification_body, step.step, recipe.title)

    SoftCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Timer, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(12.dp))
            Text(
                if (remaining <= 0) stringResource(R.string.timer_done) else clock(remaining),
                Modifier.weight(1f),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Start,
            )
            IconButton(
                onClick = { if (running) vm.pauseTimer(step.step) else vm.startTimer(step, title, body) },
                enabled = remaining > 0,
            ) {
                Icon(
                    if (running) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    stringResource(if (running) R.string.pause_timer else R.string.start_timer),
                )
            }
            IconButton(onClick = { vm.resetTimer(step.step) }) {
                Icon(Icons.Filled.Refresh, stringResource(R.string.reset_timer))
            }
        }
    }
}

/** Lists the pantry items a finished recipe used; confirming reports what to subtract or remove. */
@Composable
internal fun PantryUpdateDialog(usage: List<PantryUsage>, onConfirm: (List<ConsumeItem>) -> Unit, onSkip: () -> Unit) {
    // Items with a known amount start ticked; "used it all up" for the rest is the cook's call.
    val checked = remember(usage) { mutableStateMapOf<String, Boolean>().apply { usage.forEach { put(it.item.id, it.amount != null) } } }

    AlertDialog(
        onDismissRequest = onSkip,
        title = { Text(stringResource(R.string.pantry_update_title)) },
        text = {
            Column {
                Text(stringResource(R.string.pantry_update_body), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.height((usage.size.coerceAtMost(5) * 64).dp)) {
                    items(usage, key = { it.item.id }) { use ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked[use.item.id] == true,
                                { checked[use.item.id] = it },
                                Modifier.testTag("use-${use.item.id}"),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(use.item.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    usageLabel(use),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val items = usage.filter { checked[it.item.id] == true }.map {
                    ConsumeItem(it.item.id, it.amount?.takeIf { _ -> !it.usesAll })
                }
                onConfirm(items)
            }) { Text(stringResource(R.string.update_pantry)) }
        },
        dismissButton = { TextButton(onClick = onSkip) { Text(stringResource(R.string.skip)) } },
    )
}

@Composable
private fun usageLabel(use: PantryUsage): String {
    val amount = use.amount
    val stock = use.item.quantity
    return when {
        amount == null || use.usesAll -> stringResource(R.string.usage_all)
        stock != null -> stringResource(
            R.string.usage_amount,
            "${formatQuantity(amount)} ${use.item.unit}",
            "${formatQuantity(stock - amount)} ${use.item.unit}",
        )
        else -> stringResource(R.string.usage_all)
    }
}
