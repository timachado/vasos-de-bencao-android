package br.com.timachado.vasos

import android.app.*
import android.content.*
import android.os.Build

class MeetingReminder: BroadcastReceiver(){
 override fun onReceive(context:Context,intent:Intent){
  if(Build.VERSION.SDK_INT>=33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)return
  val id=intent.data?.lastPathSegment?:return
  val prefs=context.getSharedPreferences("meeting_reminders",Context.MODE_PRIVATE)
  if(!prefs.contains(id))return
  prefs.edit().remove(id).apply()
  val manager=context.getSystemService(NotificationManager::class.java)
  manager.createNotificationChannel(NotificationChannel("meetings","Cultos e ensaios",NotificationManager.IMPORTANCE_DEFAULT))
  val open=PendingIntent.getActivity(context,0,Intent(context,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
  val notification=Notification.Builder(context,"meetings").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Vasos de Bênção").setContentText("Você tem um encontro programado. Confira a agenda.").setContentIntent(open).setAutoCancel(true).build()
  manager.notify(intent.dataString.hashCode(),notification)
 }
 companion object{
  fun cancel(context:Context,id:String){
   val intent=Intent(context,MeetingReminder::class.java).setData(android.net.Uri.parse("vasos://reminder/"+id))
   PendingIntent.getBroadcast(context,0,intent,PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let{context.getSystemService(AlarmManager::class.java).cancel(it);it.cancel()}
   context.getSharedPreferences("meeting_reminders",Context.MODE_PRIVATE).edit().remove(id).apply()
   context.getSystemService(NotificationManager::class.java).cancel(intent.dataString.hashCode())
  }
  fun reconcile(context:Context,sets:List<WorshipSet>){
   val prefs=context.getSharedPreferences("meeting_reminders",Context.MODE_PRIVATE)
   prefs.all.forEach{(id,date)->val set=sets.find{it.id==id};if(set==null)cancel(context,id) else if(set.date!=date){cancel(context,id);runCatching{schedule(context,set)}}}
  }
  fun schedule(context:Context,set:WorshipSet):Boolean{
   val time=java.time.LocalDate.parse(set.date).atTime(8,0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
   if(time<=System.currentTimeMillis())return false
   val intent=Intent(context,MeetingReminder::class.java).setData(android.net.Uri.parse("vasos://reminder/"+set.id))
   val pending=PendingIntent.getBroadcast(context,0,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
   context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,time,pending)
   context.getSharedPreferences("meeting_reminders",Context.MODE_PRIVATE).edit().putString(set.id,set.date).apply()
   return true
  }
 }
}
