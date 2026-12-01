package com.finday.app.sms

import android.app.Service
import android.content.Intent
import android.os.IBinder
// Ébauche provisoire : remplacée par l'implémentation complète.
class HeadlessSmsSendService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
