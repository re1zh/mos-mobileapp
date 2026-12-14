package ru.mos.food

import android.app.Application
import androidx.work.Configuration

// WorkManager can also request this configuration in a process with no Activity.
class FoodApplication : Application(), Configuration.Provider {
    override val workManagerConfiguration by lazy { Configuration.Builder().build() }
}
