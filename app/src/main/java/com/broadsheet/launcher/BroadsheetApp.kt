package com.broadsheet.launcher

import android.app.Application
import com.broadsheet.launcher.data.AppRepository
import com.broadsheet.launcher.data.CalendarRepository
import com.broadsheet.launcher.data.DeviceStatus
import com.broadsheet.launcher.data.MediaRepository
import com.broadsheet.launcher.data.Store
import com.broadsheet.launcher.data.WeatherRepository

class BroadsheetApp : Application() {
    lateinit var store: Store; private set
    lateinit var apps: AppRepository; private set
    lateinit var weather: WeatherRepository; private set
    lateinit var calendar: CalendarRepository; private set
    lateinit var device: DeviceStatus; private set
    lateinit var media: MediaRepository; private set

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
        apps = AppRepository(this, store)
        weather = WeatherRepository(this, store)
        calendar = CalendarRepository(this)
        device = DeviceStatus(this)
        media = MediaRepository(this)
    }
}

val android.content.Context.app get() = applicationContext as BroadsheetApp
