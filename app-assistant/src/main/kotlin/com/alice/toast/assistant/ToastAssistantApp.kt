package com.alice.toast.assistant

import android.app.Application
import com.alice.toast.assistant.privilege.PrivilegeManager
import org.conscrypt.Conscrypt
import java.security.Security

class ToastAssistantApp : Application() {
    lateinit var privilegeManager: PrivilegeManager
        private set

    override fun onCreate() {
        super.onCreate()
        if (Security.getProvider("Conscrypt") == null) {
            runCatching {
                Security.insertProviderAt(Conscrypt.newProvider(), 1)
            }
        }
        privilegeManager = PrivilegeManager(this)
    }
}
