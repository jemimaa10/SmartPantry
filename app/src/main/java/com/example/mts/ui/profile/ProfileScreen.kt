package com.example.mts.ui.profile

import android.Manifest
import android.app.Application
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import com.example.mts.ui.common.AppTheme
import com.example.mts.ui.common.chooseTheme
import com.example.mts.ui.common.chosenTheme
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.example.mts.R
import com.example.mts.data.ChangePasswordRequest
import com.example.mts.data.DeleteAccountRequest
import com.example.mts.data.NotificationPrefs
import com.example.mts.data.RefreshRequest
import com.example.mts.data.UpdatePreferences
import com.example.mts.data.UpdateProfile
import com.example.mts.data.UserMe
import com.example.mts.data.mediaUrl
import com.example.mts.ui.common.AppLanguage
import com.example.mts.ui.common.BackBar
import com.example.mts.ui.common.BaseVm
import com.example.mts.ui.common.CollectMessages
import com.example.mts.ui.common.ErrorState
import com.example.mts.ui.common.Load
import com.example.mts.ui.common.LoadingState
import com.example.mts.ui.common.MenuRow
import com.example.mts.ui.common.OnResume
import com.example.mts.ui.common.ScreenTitle
import com.example.mts.ui.common.SoftCard
import com.example.mts.ui.common.TagEditor
import com.example.mts.ui.common.chooseLanguage
import com.example.mts.ui.common.chosenLanguage
import com.example.mts.ui.common.jpegPart
import com.example.mts.ui.common.prepareImage
import com.example.mts.ui.theme.Leaf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

private const val AVATAR_EDGE = 512

class ProfileVm(app: Application) : BaseVm(app) {
    val state = MutableStateFlow<Load<UserMe>>(Load.Loading)
    val saved = MutableStateFlow(false)

    fun load() = state.load(silent = true) { api.me() }

    fun updateName(name: String) = act {
        state.value = Load.Ready(api.updateMe(UpdateProfile(name.trim())))
    }

    fun savePreferences(preferences: UpdatePreferences, done: String) = act {
        state.value = Load.Ready(api.updatePreferences(preferences))
        messages.emit(done)
        saved.value = true
    }

    fun uploadAvatar(uri: Uri) = act {
        val bytes = withContext(Dispatchers.IO) { prepareImage(getApplication(), uri, maxEdge = AVATAR_EDGE) }
        state.value = Load.Ready(api.uploadAvatar(jpegPart(bytes)))
    }

    fun removeAvatar() = act {
        state.value = Load.Ready(api.removeAvatar())
    }

    /** Saves the new session the server returns; every other session has ended. */
    fun changePassword(current: String?, new: String, done: String) = act {
        pantryApp.tokens.save(api.changePassword(ChangePasswordRequest(current, new)))
        load()
        messages.emit(done)
        saved.value = true
    }

    /** Clearing the tokens returns the app to the sign-in screen. */
    fun deleteAccount(password: String?, confirmEmail: String?) = act {
        api.deleteAccount(DeleteAccountRequest(password, confirmEmail))
        pantryApp.tokens.clear()
    }

    fun logout() = act {
        val tokens = pantryApp.tokens
        // The local session ends even if the server cannot be reached.
        tokens.refreshToken()?.let { runCatching { api.logout(RefreshRequest(it)) } }
        tokens.clear()
    }
}

@Composable
fun ProfileScreen(
    onPreferences: () -> Unit,
    onFavorites: () -> Unit,
    onShopping: () -> Unit,
    onHistory: () -> Unit,
    onExpiry: () -> Unit,
    onAccount: () -> Unit,
    vm: ProfileVm = viewModel(),
) {
    CollectMessages(vm)
    OnResume { vm.load() }
    val state by vm.state.collectAsState()
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.uploadAvatar(uri)
    }
    var editingName by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var choosingLanguage by remember { mutableStateOf(false) }
    var choosingTheme by remember { mutableStateOf(false) }

    when (val current = state) {
        Load.Loading -> LoadingState()
        is Load.Failed -> ErrorState(current.message, vm::load)
        is Load.Ready -> {
            val me = current.value
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
                ScreenTitle(stringResource(R.string.nav_profile))
                Spacer(Modifier.height(16.dp))
                SoftCard(Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        val choosePhoto = stringResource(R.string.change_photo)
                        Box(
                            Modifier.size(56.dp).clickable(onClickLabel = choosePhoto) {
                                pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                        ) {
                            if (me.avatarUrl != null) {
                                AsyncImage(mediaUrl(me.avatarUrl), choosePhoto, Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                            } else {
                                Box(Modifier.fillMaxSize().background(Leaf, CircleShape), contentAlignment = Alignment.Center) {
                                    Text(
                                        me.displayName.take(1).uppercase(),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = Color.White,
                                    )
                                }
                            }
                            Icon(
                                Icons.Filled.PhotoCamera,
                                null,
                                tint = Color.White,
                                modifier = Modifier.align(Alignment.BottomEnd).size(20.dp).background(Leaf, CircleShape).padding(3.dp),
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(me.displayName, style = MaterialTheme.typography.titleLarge)
                            Text(me.email, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { editingName = true }) { Text(stringResource(R.string.edit)) }
                    }
                }
                Spacer(Modifier.height(12.dp))
                MenuRow(Icons.Filled.Tune, stringResource(R.string.preferences), onPreferences)
                MenuRow(Icons.Filled.Favorite, stringResource(R.string.favorites), onFavorites)
                MenuRow(Icons.Filled.ShoppingCart, stringResource(R.string.shopping_list), onShopping)
                MenuRow(Icons.Filled.NotificationsActive, stringResource(R.string.expiry_tracker), onExpiry)
                MenuRow(Icons.Filled.History, stringResource(R.string.scan_history), onHistory)
                MenuRow(Icons.Filled.ManageAccounts, stringResource(R.string.account_security), onAccount)
                MenuRow(Icons.Filled.Language, stringResource(R.string.language), { choosingLanguage = true })
                MenuRow(Icons.Filled.DarkMode, stringResource(R.string.theme), { choosingTheme = true })
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                MenuRow(Icons.AutoMirrored.Filled.Logout, stringResource(R.string.logout), { confirmLogout = true })
            }

            if (editingName) {
                var name by remember { mutableStateOf(me.displayName) }
                AlertDialog(
                    onDismissRequest = { editingName = false },
                    title = { Text(stringResource(R.string.edit_name)) },
                    text = { OutlinedTextField(name, { name = it }, singleLine = true) },
                    confirmButton = {
                        TextButton(enabled = name.isNotBlank(), onClick = {
                            vm.updateName(name)
                            editingName = false
                        }) { Text(stringResource(R.string.save)) }
                    },
                    dismissButton = { TextButton(onClick = { editingName = false }) { Text(stringResource(R.string.cancel)) } },
                )
            }

            if (choosingLanguage) {
                LanguageDialog(onDismiss = { choosingLanguage = false })
            }

            if (choosingTheme) {
                ThemeDialog(onDismiss = { choosingTheme = false })
            }

            if (confirmLogout) {
                AlertDialog(
                    onDismissRequest = { confirmLogout = false },
                    title = { Text(stringResource(R.string.logout)) },
                    text = { Text(stringResource(R.string.logout_confirm)) },
                    confirmButton = {
                        TextButton(onClick = {
                            confirmLogout = false
                            vm.logout()
                        }) { Text(stringResource(R.string.logout)) }
                    },
                    dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text(stringResource(R.string.cancel)) } },
                )
            }
        }
    }
}

/** Picks light, dark or the phone's theme; the screen is recreated in the new theme right away. */
@Composable
internal fun ThemeDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val current = remember { chosenTheme(context) }
    val options = listOf(
        AppTheme.SYSTEM to stringResource(R.string.theme_system),
        AppTheme.LIGHT to stringResource(R.string.theme_light),
        AppTheme.DARK to stringResource(R.string.theme_dark),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.theme)) },
        text = {
            Column(Modifier.selectableGroup()) {
                options.forEach { (theme, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = theme == current,
                                role = Role.RadioButton,
                                onClick = {
                                    onDismiss()
                                    if (theme != current) chooseTheme(context, theme)
                                },
                            )
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = theme == current, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Picks the app language; the screen is recreated in the new language right away. */
@Composable
private fun LanguageDialog(onDismiss: () -> Unit) {
    val current = remember { chosenLanguage() }
    val options = listOf(
        AppLanguage.SYSTEM to stringResource(R.string.language_system),
        AppLanguage.INDONESIAN to stringResource(R.string.language_indonesian),
        AppLanguage.ENGLISH to stringResource(R.string.language_english),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.language)) },
        text = {
            Column(Modifier.selectableGroup()) {
                options.forEach { (language, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = language == current,
                                role = Role.RadioButton,
                                onClick = {
                                    onDismiss()
                                    if (language != current) chooseLanguage(language)
                                },
                            )
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = language == current, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun PreferencesScreen(onBack: () -> Unit, vm: ProfileVm = viewModel()) {
    CollectMessages(vm)
    val state by vm.state.collectAsState()
    val saved by vm.saved.collectAsState()
    LaunchedEffect(Unit) { vm.load() }
    LaunchedEffect(saved) { if (saved) onBack() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { BackBar(stringResource(R.string.preferences), onBack) },
    ) { padding ->
        when (val current = state) {
            Load.Loading -> LoadingState(Modifier.padding(padding))
            is Load.Failed -> ErrorState(current.message, vm::load, Modifier.padding(padding))
            is Load.Ready -> PreferencesForm(current.value, vm, PaddingValues(top = padding.calculateTopPadding()))
        }
    }
}

@Composable
private fun PreferencesForm(me: UserMe, vm: ProfileVm, padding: PaddingValues) {
    var dietary by remember { mutableStateOf(me.dietaryPreferences) }
    var allergies by remember { mutableStateOf(me.allergies) }
    var disliked by remember { mutableStateOf(me.dislikedIngredients) }
    var expiryEnabled by remember { mutableStateOf(me.notifications.expiryEnabled) }
    var expiryDays by remember { mutableStateOf(me.notifications.expiryDaysBefore) }
    var mealEnabled by remember { mutableStateOf(me.notifications.mealPlanEnabled) }
    val doneMessage = stringResource(R.string.preferences_saved)
    val requestNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    fun enableWithPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Column(
        Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        TagEditor(stringResource(R.string.dietary_preferences), dietary, { dietary = it })
        TagEditor(stringResource(R.string.allergies), allergies, { allergies = it })
        Text(
            stringResource(R.string.allergy_notice),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TagEditor(stringResource(R.string.disliked_ingredients), disliked, { disliked = it })

        Text(stringResource(R.string.notifications), style = MaterialTheme.typography.titleLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.notify_expiry), Modifier.weight(1f))
            Switch(expiryEnabled, {
                expiryEnabled = it
                if (it) enableWithPermission()
            })
        }
        if (expiryEnabled) {
            Text(stringResource(R.string.notify_days_before, expiryDays))
            Slider(
                value = expiryDays.toFloat(),
                onValueChange = { expiryDays = it.toInt() },
                valueRange = 1f..14f,
                steps = 12,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.notify_meal_plan), Modifier.weight(1f))
            Switch(mealEnabled, {
                mealEnabled = it
                if (it) enableWithPermission()
            })
        }

        Button(
            onClick = {
                vm.savePreferences(
                    UpdatePreferences(
                        dietaryPreferences = dietary,
                        allergies = allergies,
                        dislikedIngredients = disliked,
                        notifications = NotificationPrefs(expiryEnabled, expiryDays, mealEnabled),
                    ),
                    doneMessage,
                )
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text(stringResource(R.string.save)) }
    }
}
