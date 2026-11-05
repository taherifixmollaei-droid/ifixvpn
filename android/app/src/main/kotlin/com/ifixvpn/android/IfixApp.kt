package com.ifixvpn.android

import android.app.Application
import com.ifixvpn.android.data.Api
import com.ifixvpn.android.data.Prefs
import com.ifixvpn.android.data.Repository

class IfixApp : Application() {
    lateinit var repo: Repository
        private set

    override fun onCreate() {
        super.onCreate()
        val prefs = Prefs(this)
        repo = Repository(prefs, Api(prefs))
    }
}
