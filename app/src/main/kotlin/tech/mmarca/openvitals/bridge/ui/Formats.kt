package tech.mmarca.openvitals.bridge.ui

import android.content.Context
import android.text.format.DateUtils
import java.time.Instant

/** A time as short as it can be said: only the hour today, with its day otherwise. */
fun shortMoment(context: Context, at: Instant): String {
    val millis = at.toEpochMilli()
    val day = if (DateUtils.isToday(millis)) 0 else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
    return DateUtils.formatDateTime(context, millis, DateUtils.FORMAT_SHOW_TIME or day)
}
