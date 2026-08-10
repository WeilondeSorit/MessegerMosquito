package com.example.mssgr

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.mssgr.ui.theme.NeumorphicShapes
import com.example.mssgr.ui.theme.neumorphicElevated
import com.example.mssgr.ui.theme.neumorphicPressed

@Composable
fun LoginScreen(onLogin: (String) -> Unit) {
    var myLogin by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "MSSGR",
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.padding(bottom = 32.dp)
        )

        OutlinedTextField(
            value = myLogin,
            onValueChange = { myLogin = it },
            label = { Text("Ваш логин") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .neumorphicPressed(cornerRadius = NeumorphicShapes.medium),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                disabledBorderColor = Color.Transparent,
                focusedLabelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                unfocusedLabelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
            )
        )

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = {
                if (myLogin.isNotBlank()) {
                    onLogin(myLogin)
                }
            },
            enabled = myLogin.isNotBlank(),
            modifier = Modifier
                .height(50.dp)
                .fillMaxWidth()
                .neumorphicElevated(cornerRadius = NeumorphicShapes.medium),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.surface,
                disabledContainerColor = MaterialTheme.colorScheme.surface
            ),
            elevation = null,
            contentPadding = PaddingValues(0.dp)
        ) {
            Text(
                text = "Войти",
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
}