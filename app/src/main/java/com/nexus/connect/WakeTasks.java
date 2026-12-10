package com.nexus.connect;

import android.app.*;
import android.content.*;
import android.os.*;
import java.net.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** One explicit, persistent wake task; no arbitrary commands or remote endpoints. */
final class WakeTasks {
    static final String ACTION="com.nexus.connect.WAKE_TASK", CHANNEL="nexus.tasks";
    static android.content.SharedPreferences prefs(Context c){return c.getSharedPreferences("wake_tasks",0);}
    static String mac(Context c){return prefs(c).getString("mac","");}
    static String broadcast(Context c){return prefs(c).getString("broadcast","");}
    static long when(Context c){return prefs(c).getLong("when",0);}
    static String result(Context c){return prefs(c).getString("result","");}
    static void configure(Context c,String mac,String broadcast){mac=mac.trim().replace("-",":").toUpperCase(Locale.ROOT);broadcast=broadcast.trim();if(!mac.matches("[0-9A-F]{2}(:[0-9A-F]{2}){5}")||mac.equals("FF:FF:FF:FF:FF:FF")||mac.equals("00:00:00:00:00:00"))throw new IllegalArgumentException("MAC inválido (use AA:BB:CC:DD:EE:FF).");if(!broadcast.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))throw new IllegalArgumentException("Informe o IPv4 de broadcast da sua rede.");String[] parts=broadcast.split("\\.");int[] n=new int[4];for(int i=0;i<4;i++){n[i]=Integer.parseInt(parts[i]);if(n[i]>255)throw new IllegalArgumentException("Broadcast inválido.");}if(!(n[0]==10||n[0]==192&&n[1]==168||n[0]==172&&n[1]>=16&&n[1]<=31||broadcast.equals("255.255.255.255")))throw new IllegalArgumentException("Use apenas broadcast de rede privada local.");if(when(c)>0)throw new IllegalStateException("Cancele a tarefa existente antes de alterar o destino.");if(!prefs(c).edit().putString("mac",mac).putString("broadcast",broadcast).commit())throw new IllegalStateException("Não foi possível salvar.");}
    static PendingIntent pending(Context c){return PendingIntent.getBroadcast(c,31,new Intent(c,WakeReceiver.class).setAction(ACTION),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
    static boolean exact(Context c){return Build.VERSION.SDK_INT<31||c.getSystemService(AlarmManager.class).canScheduleExactAlarms();}
    static String schedule(Context c,long time){if(mac(c).isEmpty()||broadcast(c).isEmpty())throw new IllegalStateException("Configure o Wake-on-LAN primeiro.");if(time<=System.currentTimeMillis())throw new IllegalArgumentException("Escolha um horário futuro.");if(when(c)>0)throw new IllegalStateException("Cancele a tarefa anterior antes de criar outra.");if(!prefs(c).edit().putLong("when",time).putString("result","").commit())throw new IllegalStateException("Falha ao salvar tarefa.");try{return arm(c,time);}catch(RuntimeException e){prefs(c).edit().remove("when").commit();throw e;}}
    static String arm(Context c,long time){AlarmManager a=c.getSystemService(AlarmManager.class);if(exact(c)){try{a.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,time,pending(c));return "Horário exato solicitado";}catch(SecurityException ignored){}}a.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,time,pending(c));return "Horário aproximado (Android pode atrasar)";}
    static void cancel(Context c){prefs(c).edit().remove("when").putString("result","Tarefa cancelada.").commit();c.getSystemService(AlarmManager.class).cancel(pending(c));}
    static String describe(Context c){long time=when(c);return time==0?(result(c).isEmpty()?"Nenhuma tarefa agendada.":result(c)):"Ligar PC • "+Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy • HH:mm"))+(exact(c)?"":" (aproximado)");}
    static String send(Context c){try{String mac=mac(c),broadcast=broadcast(c);if(mac.isEmpty()||broadcast.isEmpty())return "Configure o Wake-on-LAN primeiro.";byte[] packet=new byte[102];Arrays.fill(packet,0,6,(byte)0xff);String[] octets=mac.split(":");for(int i=6;i<102;i++)packet[i]=(byte)Integer.parseInt(octets[(i-6)%6],16);try(DatagramSocket socket=new DatagramSocket()){socket.setBroadcast(true);socket.send(new DatagramPacket(packet,packet.length,InetAddress.getByName(broadcast),9));}return "Sinal Wake-on-LAN enviado. O PC ainda precisa confirmar que ligou.";}catch(Exception e){return "Falha ao enviar Wake-on-LAN: "+e.getClass().getSimpleName();}}
    static void notifyResult(Context c,String s){NotificationManager nm=c.getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Tarefas Nexus",NotificationManager.IMPORTANCE_DEFAULT));if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)return;PendingIntent open=PendingIntent.getActivity(c,32,new Intent(c,MainActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);nm.notify(33,new Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_nexus).setContentTitle("Nexus • Tarefa").setContentText(s).setStyle(new Notification.BigTextStyle().bigText(s)).setContentIntent(open).setAutoCancel(true).build());}
}
