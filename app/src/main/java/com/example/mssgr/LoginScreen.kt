package com.example.mssgr

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun LoginScreen(
    onSubmit: (username: String, password: String, register: Boolean) -> Unit,
    loading: Boolean,
    error: String?
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordConfirmation by remember { mutableStateOf("") }
    var isRegistration by remember { mutableStateOf(false) }
    var passwordVisible by remember { mutableStateOf(false) }

    val normalizedUsername = username.trim()
    val validUsername = normalizedUsername.length in 4..32 &&
            normalizedUsername.all { it.isLetterOrDigit() || it == '_' || it == '-' }
    val validPassword = password.length >= 6
    val confirmationMatches = !isRegistration || passwordConfirmation == password
    val canSubmit = validUsername && validPassword && confirmationMatches && !loading

    LandscapeScaffold(title = "Mosquito") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
                .verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Bottom
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
                shape = RoundedCornerShape(24.dp, 24.dp, 24.dp, 4.dp)
            ) {
                Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (isRegistration) "Регистрация" else "Вход",
                        style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(16.dp))
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Никнейм (от 4 символов)") },
                        singleLine = true,
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)
                    )

                    Spacer(Modifier.height(12.dp))

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Пароль (от 6 символов)") },
                        singleLine = true,
                        enabled = !loading,
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (passwordVisible) "Скрыть пароль" else "Показать пароль",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)
                    )

                    if (isRegistration) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = passwordConfirmation,
                            onValueChange = { passwordConfirmation = it },
                            label = { Text("Повторите пароль") },
                            singleLine = true,
                            enabled = !loading,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)
                        )
                    }

                    if (!error.isNullOrBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Text(error, color = MaterialTheme.colorScheme.error)
                    }
                    if (isRegistration && passwordConfirmation.isNotEmpty() && !confirmationMatches) {
                        Text("Пароли не совпадают", color = MaterialTheme.colorScheme.error)
                    }

                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = { onSubmit(normalizedUsername, password, isRegistration) },
                        enabled = canSubmit,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = mint, contentColor = ink),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text(
                            when {
                                loading -> "Подключение..."
                                isRegistration -> "Зарегистрироваться"
                                else -> "Войти"
                            }
                        )
                    }

                    TextButton(
                        onClick = {
                            isRegistration = !isRegistration
                            passwordConfirmation = ""
                        },
                        enabled = !loading,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text(if (isRegistration) "Уже есть аккаунт? Войти" else "Создать аккаунт")
                    }
                }
            }
        }
    }
}
