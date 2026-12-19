package com.gullycricket.app

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal fun activityTime(raw:String,zone:ZoneId=ZoneId.systemDefault()):String {
    if(raw.isBlank() || raw=="null")return "—"
    return runCatching{
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM,FormatStyle.SHORT)
            .withZone(zone).format(Instant.parse(raw))
    }.getOrDefault(raw)
}
