package br.com.timachado.vasos

import android.app.*
import android.content.*
import android.os.Build

class MeetingReminder: BroadcastReceiver(){
 override fun onReceive(context:Context,intent:Intent){
  if(Build.VERSION.SDK_INT>=33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)return
  val manager=context.getSystemService(NotificationManager::class.java)
  manager.createNotificationChannel(NotificationChannel("meetings","Cultos e ensaios",NotificationManager.IMPORTANCE_DEFAULT))
  val open=PendingIntent.getActivity(context,0,Intent(context,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
  val notification=Notification.Builder(context,"meetings").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Vasos de Bênção").setContentText("Você tem um encontro programado. Confira a agenda.").setContentIntent(open).setAutoCancel(true).build()
  manager.notify(intent.dataString.hashCode(),notification)
 }
 companion object{
  fun schedule(context:Context,set:WorshipSet):Boolean{
   val time=java.time.LocalDate.parse(set.date).atTime(8,0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
   if(time<=System.currentTimeMillis())return false
   val intent=Intent(context,MeetingReminder::class.java).setData(android.net.Uri.parse("vasos://reminder/"+set.id))
   val pending=PendingIntent.getBroadcast(context,0,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
   context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,time,pending)
   return true
  }
 }
}
