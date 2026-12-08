package com.naufalseblak.reelclipper.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.naufalseblak.reelclipper.settings.ApiKeyStore

/**
 * Layar Pengaturan v2 — satu-satunya tempat API key Gemini dimasukkan.
 *
 * Key disimpan HANYA di HP ini (EncryptedSharedPreferences), tidak pernah
 * di-hardcode dan tidak pernah dikirim ke mana pun kecuali Google AI Studio
 * saat user menekan "Buat Subtitle". Key gratis didapat di
 * aistudio.google.com (Google AI Studio).
 */
@Composable
fun SettingsScreen(viewModel: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val hasKey by viewModel.hasGeminiKey.collectAsState()
    var keyText by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Pengaturan", style = MaterialTheme.typography.headlineMedium)

        Text("API Key Gemini (Google AI Studio)", style = MaterialTheme.typography.titleMedium)
        Text(
            "Dipakai hanya untuk membuat subtitle otomatis dari suara video. " +
                "Key gratis: buka aistudio.google.com, buat API key, lalu tempel di sini. " +
                "Key tersimpan terenkripsi di HP ini dan tidak pernah diunggah ke repo.",
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            if (hasKey) "Status: API key sudah tersimpan di HP ini."
            else "Status: belum ada API key. Fitur subtitle nonaktif.",
            style = MaterialTheme.typography.bodyMedium
        )

        OutlinedTextField(
            value = keyText,
            onValueChange = { keyText = it },
            label = { Text("API key Gemini") },
            placeholder = { Text("AIza...") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )

        Button(
            onClick = {
                if (keyText.isBlank()) {
                    message = "Tempel dulu API key-nya."
                } else {
                    ApiKeyStore.saveKey(context, keyText)
                    keyText = ""
                    viewModel.refreshGeminiKey(context)
                    message = "API key tersimpan di HP ini."
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Simpan API Key") }

        if (hasKey) {
            OutlinedButton(
                onClick = {
                    ApiKeyStore.clearKey(context)
                    viewModel.refreshGeminiKey(context)
                    message = "API key dihapus dari HP ini."
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Hapus API Key") }
        }

        if (message.isNotBlank()) Text(message)

        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Kembali") }
    }
}
