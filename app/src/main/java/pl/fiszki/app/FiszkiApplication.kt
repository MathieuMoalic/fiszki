package pl.fiszki.app

import android.app.Application
import android.content.Context
import kotlinx.coroutines.launch

class FiszkiApplication : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base.inFrench())
    }

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.applicationScope.launch { container.runStartupTasks() }
    }
}

val Context.appContainer: AppContainer
    get() = (applicationContext as FiszkiApplication).container
