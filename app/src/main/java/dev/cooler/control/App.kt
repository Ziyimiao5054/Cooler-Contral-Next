package dev.cooler.control

import android.app.Application
import dev.cooler.control.data.DeviceRepository
import dev.cooler.control.util.CrashGuard

/**
 * Process-scoped singletons. The repository is created eagerly because its constructor starts the
 * scanner plumbing; nothing connects until the user picks a device.
 */
class App : Application() {

    lateinit var device: DeviceRepository
        private set

    override fun onCreate() {
        super.onCreate()
        CrashGuard.install(this)
        device = DeviceRepository.get(this)
    }
}
