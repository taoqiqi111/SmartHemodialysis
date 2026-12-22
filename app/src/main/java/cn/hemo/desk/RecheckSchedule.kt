package cn.hemo.desk

import java.time.LocalDate
import java.time.LocalDateTime

/** Future rechecks do not generate daily notifications before their scheduled date. */
internal fun firstActiveRecheckDate(desk:Desk):LocalDate?{
    val activeIds=desk.people.asSequence().filterNot{it.archived}.map{it.id}.toSet()
    return desk.records.asSequence()
        .filter{it.kind=="复查"&&!it.done&&it.owner in activeIds}
        .mapNotNull{runCatching{LocalDate.parse(it.date)}.getOrNull()}
        .minOrNull()
}

internal fun nextRecheckReminder(now:LocalDateTime,earliestDue:LocalDate):LocalDateTime{
    val startDate=maxOf(now.toLocalDate(),earliestDue)
    val candidate=startDate.atTime(8,30)
    return if(candidate.isAfter(now))candidate else candidate.plusDays(1)
}
