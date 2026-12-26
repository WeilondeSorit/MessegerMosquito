package com.example.mssgr

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.mssgr.ui.theme.NeumorphicShapes
import com.example.mssgr.ui.theme.neumorphicElevated
import com.example.mssgr.ui.theme.neumorphicPressed

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SshTerminalScreen(
    params: SshConnectionParams,
    onBack: () -> Unit,
    viewModel: SshViewModel = viewModel()
) {
    val outputLines by viewModel.outputLines.collectAsState()
    val connectionState by viewModel.connectionState.collectAsState()
    val listState = rememberLazyListState()
    var inputText by remember { mutableStateOf("") }

    val prompt by viewModel.prompt.collectAsState()
    prompt?.let { request ->
        AlertDialog(
            onDismissRequest = { request.accepted.complete(false) },
            title = { Text("Проверка SSH-сервера") },
            text = { Text("Сверьте отпечаток ключа ${params.host}:${params.port} с администратором перед подключением.\n\n${request.fingerprint}") },
            confirmButton = {
                TextButton(onClick = { request.accepted.complete(true) }) { Text("Доверять ключу") }
            },
            dismissButton = {
                TextButton(onClick = { request.accepted.complete(false) }) { Text("Отмена") }
            }
        )
    }

    LaunchedEffect(Unit) {
        viewModel.connect(params.login, params.host, params.port, params.password)
    }
    LaunchedEffect(outputLines) {
        if (outputLines.isNotEmpty()) listState.scrollToItem(outputLines.size - 1)
    }
    DisposableEffect(Unit) {
        onDispose { viewModel.disconnect() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("${params.login}@${params.host}") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.neumorphicElevated(cornerRadius = NeumorphicShapes.medium)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = MaterialTheme.colorScheme.primary)
                    }
                },
                modifier = Modifier.neumorphicPressed(cornerRadius = NeumorphicShapes.medium)
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .imePadding()
        ) {
            when (connectionState) {
                is ConnectionState.Connecting -> LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary
                )
                is ConnectionState.Error -> Text(
                    text = "Ошибка: ${(connectionState as ConnectionState.Error).message}",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(8.dp)
                )
                else -> Unit
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp),
                state = listState,
                verticalArrangement = Arrangement.Bottom
            ) {
                items(outputLines) { line ->
                    Text(
                        text = line,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(vertical = 1.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier
                        .weight(1f)
                        .neumorphicPressed(cornerRadius = NeumorphicShapes.medium),
                    placeholder = { Text("Команда") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = Color.Transparent,
                        disabledBorderColor = Color.Transparent,
                        focusedLabelColor = MaterialTheme.colorScheme.primary,
                        unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        cursorColor = MaterialTheme.colorScheme.primary
                    )
                )
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = {
                        if (inputText.isNotBlank()) {
                            viewModel.sendCommand(inputText)
                            inputText = ""
                        }
                    },
                    enabled = connectionState is ConnectionState.Connected,
                    modifier = Modifier
                        .size(50.dp)
                        .neumorphicElevated(cornerRadius = NeumorphicShapes.medium),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary,
                        disabledContainerColor = MaterialTheme.colorScheme.surface,
                        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    elevation = null,
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("➤", color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
