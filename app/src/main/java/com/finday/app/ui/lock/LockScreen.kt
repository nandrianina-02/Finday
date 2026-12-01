package com.finday.app.ui.lock

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
// Ébauche provisoire : remplacée par l'implémentation complète.
@Composable
fun LockScreen(onUnlocked: () -> Unit) { Button(onClick = onUnlocked) { Text("Déverrouiller") } }
