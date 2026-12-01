package com.finday.app.ui.onboarding

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
// Ébauche provisoire : remplacée par l'implémentation complète.
@Composable
fun OnboardingScreen(onDone: () -> Unit) { Button(onClick = onDone) { Text("Commencer") } }
