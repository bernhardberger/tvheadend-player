package at.bernhardberger.tvhplayer.ui.screens

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en")
class TimerRecordingLabelsTest {
    @Test fun timerDaySummariesNameCommonSets() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        assertEquals("Every day", formatTimerRecordingDays(context, DayOfWeek.entries.toSet()))
        assertEquals("Weekdays", formatTimerRecordingDays(context, DayOfWeek.entries.take(5).toSet()))
        assertEquals("Weekends",
            formatTimerRecordingDays(context, setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)))
        assertEquals("Mon, Wed, Sun", formatTimerRecordingDays(context,
            setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY)))
        assertEquals("No day", formatTimerRecordingDays(context, emptySet()))
    }
}
