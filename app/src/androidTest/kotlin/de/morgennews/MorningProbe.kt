package de.morgennews

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.morgennews.core.MorningSettings
import java.time.LocalTime
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/** Stellt die Uhrzeit aus dem Argument „zeit“ ein (etwa 06:30). Danach lässt sich die Benachrichtigung mit gestellter Uhr und erzwungenem Ruhemodus beobachten. */
@RunWith(AndroidJUnit4::class)
class MorningProbe {
    @Test fun einstellen() {
        val time = LocalTime.parse(InstrumentationRegistry.getArguments().getString("zeit", "06:30"))
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as MorgenNewsApp
        runBlocking { app.settings.setWelcomed(); app.settings.setMorning(MorningSettings(weekday = time, weekend = time)) }
    }
}
