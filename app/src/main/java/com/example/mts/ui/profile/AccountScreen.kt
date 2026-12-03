package com.example.mts.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.mts.R
import com.example.mts.data.UserMe
import com.example.mts.ui.common.BackBar
import com.example.mts.ui.common.CollectMessages
import com.example.mts.ui.common.ErrorState
import com.example.mts.ui.common.Load
import com.example.mts.ui.common.LoadingState

private const val MIN_PASSWORD = 8

@Composable
fun AccountScreen(onBack: () -> Unit, vm: ProfileVm = viewModel()) {
    CollectMessages(vm)
    val state by vm.state.collectAsState()
    val saved by vm.saved.collectAsState()
    LaunchedEffect(Unit) { vm.load() }
    LaunchedEffect(saved) { if (saved) onBack() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { BackBar(stringResource(R.string.account_security), onBack) },
    ) { padding ->
        when (val current = state) {
            Load.Loading -> LoadingState(Modifier.padding(padding))
            is Load.Failed -> ErrorState(current.message, vm::load, Modifier.padding(padding))
            is Load.Ready -> Column(
                Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                PasswordSection(current.value, vm)
                if (current.value.avatarUrl != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(stringResource(R.string.profile_photo), style = MaterialTheme.typography.titleLarge)
                    OutlinedButton(onClick = vm::removeAvatar, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.remove_photo))
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                DeleteSection(current.value, vm)
            }
        }
    }
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String, isError: Boolean = false) {
    OutlinedTextField(
        value,
        onChange,
        Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        isError = isError,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
}

@Composable
private fun PasswordSection(me: UserMe, vm: ProfileVm) {
    var current by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val done = stringResource(R.string.password_changed)
    val mismatch = confirm.isNotEmpty() && confirm != new
    val valid = (!me.hasPassword || current.isNotEmpty()) && new.length >= MIN_PASSWORD && confirm == new

    Text(
        stringResource(if (me.hasPassword) R.string.change_password else R.string.set_password),
        style = MaterialTheme.typography.titleLarge,
    )
    if (!me.hasPassword) {
        Text(
            stringResource(R.string.set_password_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (me.hasPassword) PasswordField(current, { current = it }, stringResource(R.string.current_password))
    PasswordField(new, { new = it }, stringResource(R.string.new_password))
    Text(stringResource(R.string.password_hint), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    PasswordField(confirm, { confirm = it }, stringResource(R.string.confirm_password), isError = mismatch)
    if (mismatch) {
        Text(stringResource(R.string.password_mismatch), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
    }
    Button(
        onClick = { vm.changePassword(current.takeIf { me.hasPassword }, new, done) },
        enabled = valid,
        modifier = Modifier.fillMaxWidth().height(52.dp),
    ) { Text(stringResource(R.string.save_password)) }
    Text(
        stringResource(R.string.password_change_notice),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun DeleteSection(me: UserMe, vm: ProfileVm) {
    var confirming by remember { mutableStateOf(false) }

    Text(stringResource(R.string.delete_account), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.error)
    Text(
        stringResource(R.string.delete_account_body),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedButton(
        onClick = { confirming = true },
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) { Text(stringResource(R.string.delete_account)) }

    if (confirming) {
        var secret by remember { mutableStateOf("") }
        // Accounts without a password confirm by typing their email instead.
        val ready = if (me.hasPassword) secret.isNotEmpty() else secret.trim().equals(me.email, ignoreCase = true)
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.delete_account_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        if (me.hasPassword) {
                            stringResource(R.string.delete_account_confirm_password)
                        } else {
                            stringResource(R.string.delete_account_confirm_email, me.email)
                        },
                    )
                    if (me.hasPassword) {
                        PasswordField(secret, { secret = it }, stringResource(R.string.password))
                    } else {
                        OutlinedTextField(
                            secret,
                            { secret = it },
                            Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.email)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = ready,
                    onClick = {
                        confirming = false
                        if (me.hasPassword) vm.deleteAccount(secret, null) else vm.deleteAccount(null, secret.trim())
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.delete_permanently)) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
