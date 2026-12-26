package com.example.mssgr

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.UUID

data class UserDescription(
    val name: String,
    val text: String,
    val id: String = UUID.randomUUID().toString()
)

internal fun buildSystemPrompt(prompt: String, selectedId: String?, profiles: List<UserDescription>): String {
    val profile = profiles.firstOrNull { it.id == selectedId } ?: return prompt
    return listOf(prompt, "Description of the user you are talking to:\n${profile.text}")
        .filter { it.isNotBlank() }.joinToString("\n\n")
}

@Composable
internal fun DescriptionPicker(
    profiles: List<UserDescription>,
    selected: String?,
    onSelect: (String?) -> Unit,
    onSave: (UserDescription) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<UserDescription?>(null) }
    var deleting by remember { mutableStateOf<UserDescription?>(null) }
    val draft = editing
    val target = deleting
    if (draft != null) {
        var name by remember(draft.id) { mutableStateOf(draft.name) }
        var body by remember(draft.id) { mutableStateOf(draft.text) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Описание пользователя") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        name, { name = it }, singleLine = true,
                        label = { Text("Название для списка") }
                    )
                    OutlinedTextField(
                        body, { body = it }, minLines = 3, maxLines = 7,
                        label = { Text("Что ИИ должен знать о вас") }
                    )
                    Text("Изменения применятся ко всем чатам с этим описанием.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank() && body.isNotBlank(),
                    onClick = {
                        onSave(draft.copy(name = name.trim(), text = body.trim()))
                        onSelect(draft.id)
                    }
                ) { Text("Сохранить и выбрать") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Отмена") } }
        )
    } else if (target != null) {
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Удалить «${target.name}»?") },
            text = { Text("Описание будет отключено во всех чатах. Переписка сохранится.") },
            confirmButton = {
                TextButton(onClick = { onDelete(target.id); deleting = null }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Отмена") } }
        )
    } else {
        val filtered = remember(profiles, search) {
            profiles.filter { it.name.contains(search, true) || it.text.contains(search, true) }
        }
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Мои описания") },
            text = {
                Column {
                    OutlinedTextField(search, { search = it }, singleLine = true, label = { Text("Поиск") })
                    TextButton(onClick = { onSelect(null) }) { Text("Без описания") }
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(filtered, key = { it.id }) { profile ->
                            Column(Modifier.fillMaxWidth().clickable { onSelect(profile.id) }.padding(8.dp)) {
                                Text(
                                    if (selected == profile.id) "✓ ${profile.name}" else profile.name,
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(profile.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Row {
                                    TextButton(onClick = { editing = profile }) { Text("Изменить") }
                                    TextButton(onClick = { deleting = profile }) { Text("Удалить") }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editing = UserDescription("", "") }) { Text("Создать") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } }
        )
    }
}
