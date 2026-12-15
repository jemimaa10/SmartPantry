package com.example.mts.ui.common

import android.app.Application
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import com.example.mts.R
import com.example.mts.SmartPantryApp
import com.example.mts.data.Api
import com.example.mts.data.AppFailure
import com.example.mts.data.toAppFailure
import kotlinx.coroutines.CoroutineScope
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Failed(val message: String, val code: String = "") : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
}

abstract class BaseVm(app: Application) : AndroidViewModel(app) {
    protected val pantryApp = app as SmartPantryApp
    protected val api: Api get() = pantryApp.api

    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** Deletes waiting for their undo snackbar; a channel, so none is lost while the screen is away. */
    val undoables = Channel<UndoableDelete>(Channel.UNLIMITED)

    /** Ids deleted in the UI: hidden at once, before (and after) the server deletes them. */
    val hidden = MutableStateFlow<Set<String>>(emptySet())
    private val openUndoables = mutableListOf<UndoableDelete>()

    /**
     * Hides [id] and offers an undo snackbar. The real [delete] runs only once the
     * snackbar closes without undo, in the app's scope so leaving the screen cannot cancel it.
     */
    protected fun deleteWithUndo(id: String, message: String, delete: suspend () -> Unit, afterDelete: () -> Unit = {}) {
        hidden.update { it + id }
        lateinit var undoable: UndoableDelete
        undoable = UndoableDelete(
            message = message,
            onUndo = {
                openUndoables -= undoable
                hidden.update { it - id }
            },
            onCommit = {
                openUndoables -= undoable
                pantryApp.scope.launch {
                    try {
                        delete()
                        afterDelete()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        hidden.update { it - id }
                        messages.tryEmit(e.toAppFailure().message.orEmpty())
                    }
                }
            },
        )
        openUndoables += undoable
        undoables.trySend(undoable)
    }

    override fun onCleared() {
        // The screen is gone for good: nothing can be undone any more.
        openUndoables.toList().forEach { it.commit() }
        super.onCleared()
    }

    protected fun <T> MutableStateFlow<Load<T>>.load(silent: Boolean = false, block: suspend () -> T) {
        val state = this
        viewModelScope.launch {
            if (!silent || state.value !is Load.Ready) state.value = Load.Loading
            state.value = try {
                Load.Ready(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val failure = e.toAppFailure()
                Load.Failed(failure.message.orEmpty(), failure.code)
            }
        }
    }

    /** Runs a user action, surfacing any failure as a snackbar. */
    protected fun act(block: suspend CoroutineScope.() -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val failure: AppFailure = e.toAppFailure()
                messages.emit(failure.message.orEmpty())
            }
        }
    }
}

/** A delete the user can still take back; settles exactly once, as undone or committed. */
class UndoableDelete(val message: String, private val onUndo: () -> Unit, private val onCommit: () -> Unit) {
    private val settled = AtomicBoolean(false)
    fun undo() { if (settled.compareAndSet(false, true)) onUndo() }
    fun commit() { if (settled.compareAndSet(false, true)) onCommit() }
}

val LocalSnackbar = staticCompositionLocalOf { SnackbarHostState() }

@Composable
fun CollectMessages(vm: BaseVm) {
    val snackbar = LocalSnackbar.current
    LaunchedEffect(vm) {
        vm.messages.collect { snackbar.showSnackbar(it) }
    }
    val undoLabel = stringResource(R.string.undo)
    LaunchedEffect(vm) {
        for (undoable in vm.undoables) {
            val result = try {
                snackbar.showSnackbar(undoable.message, actionLabel = undoLabel, duration = SnackbarDuration.Long)
            } catch (e: CancellationException) {
                // Leaving the screen closes the snackbar: the delete goes through.
                undoable.commit()
                throw e
            }
            if (result == SnackbarResult.ActionPerformed) undoable.undo() else undoable.commit()
        }
    }
}

/** Reloads each time the screen returns to the foreground. */
@Composable
fun OnResume(block: () -> Unit) {
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { block() }
}
