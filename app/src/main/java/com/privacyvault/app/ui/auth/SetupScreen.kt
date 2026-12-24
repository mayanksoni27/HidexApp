package com.privacyvault.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.privacyvault.app.ui.components.PinField
import com.privacyvault.app.ui.util.appViewModel

private val QUESTIONS = listOf(
    "What was the name of your first pet?",
    "What city were you born in?",
    "What was your childhood nickname?",
    "What is your mother's maiden name?",
    "What was the name of your first school?"
)

@Composable
fun SetupScreen() {
    val vm = appViewModel<AuthViewModel>()
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var question by remember { mutableStateOf(QUESTIONS[0]) }
    var answer by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(24.dp))
        Icon(Icons.Filled.Shield, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
        Text("Set up your vault", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Choose a 4–6 digit PIN and a security question. The question is the only way to reset a forgotten PIN.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        PinField(pin, "PIN (4–6 digits)", { pin = it })
        PinField(confirm, "Confirm PIN", { confirm = it })

        QuestionPicker(question) { question = it }
        OutlinedTextField(
            value = answer, onValueChange = { answer = it }, label = { Text("Your answer") },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = {
                error = when {
                    pin.length !in 4..6 -> "PIN must be 4–6 digits"
                    pin != confirm -> "PINs don't match"
                    question.isBlank() -> "Please write your security question"
                    answer.trim().length < 3 -> "Answer must be at least 3 characters"
                    else -> null
                }
                if (error == null) vm.setup(pin, question.trim(), answer)
            },
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) { Text("Create vault") }
    }
}

/** Ready-made sawal ya apna khud ka sawal. */
@Composable
fun QuestionPicker(question: String, onChange: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
            Text(if (custom) "My own question" else question, maxLines = 1)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            QUESTIONS.forEach { q ->
                DropdownMenuItem(text = { Text(q) }, onClick = { custom = false; onChange(q); menu = false })
            }
            DropdownMenuItem(
                text = { Text("Write my own question") },
                onClick = { custom = true; onChange(""); menu = false }
            )
        }
        if (custom) {
            OutlinedTextField(
                value = question, onValueChange = onChange, label = { Text("Your question") },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
