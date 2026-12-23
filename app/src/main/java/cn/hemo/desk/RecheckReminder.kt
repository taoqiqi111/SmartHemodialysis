package cn.hemo.desk

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

object RecheckReminderScheduler{
    private const val channel="recheck-reminder"
    private const val requestCode=71021
    private fun pending(context:Context)=PendingIntent.getBroadcast(
        context,requestCode,Intent(context,RecheckReminderReceiver::class.java).setAction("cn.hemo.desk.RECHECK_REMINDER"),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    fun update(context:Context,desk:Desk){
        val firstDueDate=firstActiveRecheckDate(desk)?.toString()
        context.getSharedPreferences("recheck-reminder-state",Context.MODE_PRIVATE).edit()
            .putBoolean("enabled",desk.remindersEnabled).putString("firstDueDate",firstDueDate).apply()
        if(!desk.remindersEnabled||firstDueDate==null){cancel(context);return}
        schedule(context,firstDueDate)
    }
    fun restoreAfterBoot(context:Context){
        val p=context.getSharedPreferences("recheck-reminder-state",Context.MODE_PRIVATE)
        val firstDueDate=p.getString("firstDueDate",null)
        if(p.getBoolean("enabled",false)&&firstDueDate!=null)schedule(context,firstDueDate)
    }
    private fun cancel(context:Context){
        val alarm=context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.cancel(pending(context))
    }
    private fun schedule(context:Context,firstDueDate:String){
        val due=runCatching{LocalDate.parse(firstDueDate)}.getOrNull()?:run{cancel(context);return}
        val next=nextRecheckReminder(LocalDateTime.now(),due)
        val trigger=next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val alarm=context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.setInexactRepeating(AlarmManager.RTC_WAKEUP,trigger,AlarmManager.INTERVAL_DAY,pending(context))
    }
    fun show(context:Context){
        if(context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return
        val manager=context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if(Build.VERSION.SDK_INT>=26)manager.createNotificationChannel(NotificationChannel(channel,"复查提醒",NotificationManager.IMPORTANCE_DEFAULT))
        if(!manager.areNotificationsEnabled())return
        val open=PendingIntent.getActivity(context,requestCode,Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification=Notification.Builder(context,channel)
            .setSmallIcon(android.R.drawable.ic_menu_my_calendar)
            .setContentTitle("复查待办提醒")
            .setContentText("有复查项目待处理，请打开 SmartHemodialysis 查看今日与逾期事项。")
            .setContentIntent(open).setAutoCancel(true).build()
        runCatching{manager.notify(requestCode,notification)}
    }
}
class RecheckReminderReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent?){RecheckReminderScheduler.show(context)}
}
class RecheckBootReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent?){
        val action=intent?.action?:return
        if(action in setOf(Intent.ACTION_BOOT_COMPLETED,Intent.ACTION_TIME_CHANGED,Intent.ACTION_TIMEZONE_CHANGED,Intent.ACTION_MY_PACKAGE_REPLACED))
            RecheckReminderScheduler.restoreAfterBoot(context)
    }
}
