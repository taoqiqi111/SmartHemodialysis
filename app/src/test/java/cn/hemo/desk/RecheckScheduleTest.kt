package cn.hemo.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class RecheckScheduleTest{
    @Test fun futureRecheckDoesNotNotifyBeforeItsDate(){
        assertEquals(LocalDateTime.of(2026,12,25,8,30),
            nextRecheckReminder(LocalDateTime.of(2026,12,22,20,0),LocalDate.of(2026,12,25)))
    }
    @Test fun overdueRecheckSchedulesTodayIfBeforeReminderTime(){
        assertEquals(LocalDateTime.of(2026,12,22,8,30),
            nextRecheckReminder(LocalDateTime.of(2026,12,22,7,0),LocalDate.of(2026,12,1)))
    }
    @Test fun overdueRecheckSchedulesTomorrowIfTodaysReminderPassed(){
        assertEquals(LocalDateTime.of(2026,12,23,8,30),
            nextRecheckReminder(LocalDateTime.of(2026,12,22,9,0),LocalDate.of(2026,12,1)))
    }
    @Test fun archivedAndCompletedRechecksDoNotScheduleNotifications(){
        val active=Patient(code="A",name="合成甲")
        val archived=Patient(code="B",name="合成乙",archived=true)
        val d=Desk(people=listOf(active,archived),records=listOf(
            Record(owner=archived.id,kind="复查",title="归档患者复查",date="2026-12-22"),
            Record(owner=active.id,kind="复查",title="已完成复查",date="2026-12-22",done=true)
        ))
        assertNull(firstActiveRecheckDate(d))
    }
    @Test fun earliestActiveOutstandingDateIsSelected(){
        val active=Patient(code="A",name="合成甲")
        val d=Desk(people=listOf(active),records=listOf(
            Record(owner=active.id,kind="复查",title="未来复查",date="2026-12-28"),
            Record(owner=active.id,kind="复查",title="近期复查",date="2026-12-24")
        ))
        assertEquals(LocalDate.of(2026,12,24),firstActiveRecheckDate(d))
    }
}
