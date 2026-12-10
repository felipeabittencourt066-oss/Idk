package com.nexus.connect;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.*;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import org.json.*;
import okhttp3.*;
import java.util.UUID;

public final class ConnectService extends Service implements RtcCall.Events {
    static ConnectService instance;
    static Runnable changed;
    static final String BASE="nexus.connection", RING="nexus.calls";
    static final int FG=10, CALL=11;
    final Handler h=new Handler(Looper.getMainLooper());
    String status="Desconectado", state="idle", callId="", direction="", note="";
    String transcript="", pendingChat="";
    boolean online, chatSupported, micReady, muted, running;
    private Pairing pairing;
    private OkHttpClient client;
    private WebSocket ws;
    private RtcCall rtc;
    private int generation, retry=1;
    private long lastPong;
    private final Runnable heartbeat=new Runnable(){public void run(){if(!running)return;if(online){if(SystemClock.elapsedRealtime()-lastPong>60000){if(ws!=null)ws.cancel();lost("Conexão sem resposta",true);}else send("ping",null,null,null);}h.postDelayed(this,25000);}};
    private final Runnable reconnect=()->{if(running&&ws==null)connect();};
    private final Runnable callTimeout=()->{if(!state.equals("idle")&&!state.equals("active")){if(!callId.isEmpty())send("hangup",callId,null,null);resetCall("Tempo de chamada esgotado");}};
    private final Runnable chatTimeout=()->{if(!pendingChat.isEmpty()){pendingChat="";append("Sistema: Tempo de resposta esgotado.");update();}};
    @Override public void onCreate(){super.onCreate();instance=this;channels();}
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent i,int flags,int id){
        String action=i==null?"":i.getAction();
        if("STOP".equals(action)){disconnect();stopSelf();return START_NOT_STICKY;}
        if("REJECT".equals(action)){if(!callId.isEmpty()&&callId.equals(i.getStringExtra("call_id"))&&state.equals("ringing")&&direction.equals("desktop"))reject();return START_NOT_STICKY;}
        if("HANGUP".equals(action)){if(!callId.isEmpty()&&callId.equals(i.getStringExtra("call_id")))hangup();return START_NOT_STICKY;}
        if(!running){
            running=true;try {foreground(false);pairing=Pairing.load(this);if(pairing==null)throw new IllegalStateException();client=pairing.client();connect();h.postDelayed(heartbeat,25000);}catch(Exception e){status="Pareamento indisponível. Configure novamente.";running=false;update();stopSelf();}
        }
        return START_NOT_STICKY;
    }
    private void connect(){
        if(!running||client==null)return;
        status="Conectando…";update();int current=++generation;
        Request req=new Request.Builder().url("wss://"+pairing.host+":18766/v1/connect").header("Authorization","Bearer "+pairing.token).build();
        ws=client.newWebSocket(req,new WebSocketListener(){
            public void onOpen(WebSocket s,Response r){h.post(()->{if(generation==current){status="Autenticando…";update();}});}
            public void onMessage(WebSocket s,String message){h.post(()->{if(generation==current&&running)receive(message);});}
            public void onClosing(WebSocket s,int code,String reason){s.close(1000,null);}
            public void onClosed(WebSocket s,int code,String reason){h.post(()->{if(generation==current)lost("Conexão encerrada",true);});}
            public void onFailure(WebSocket s,Throwable t,Response r){boolean denied=r!=null&&(r.code()==401||r.code()==403);boolean tls=t instanceof javax.net.ssl.SSLException||t instanceof java.security.cert.CertificateException;h.post(()->{if(generation==current)lost(denied?(r.code()==401?"Autenticação recusada (401): confira o token.":"Conexão recusada (403): outro dispositivo ou cabeçalho proibido."):tls?"Falha TLS: confira o SHA-256 e a validade do certificado.":r!=null?"Servidor respondeu HTTP "+r.code():("PC indisponível: "+t.getClass().getSimpleName()),!denied&&!tls);});}
        });
    }
    private void lost(String reason,boolean again){++generation;if(ws!=null)ws.cancel();ws=null;online=false;chatSupported=false;pendingChat="";h.removeCallbacks(chatTimeout);resetCall("");status=reason;update();h.removeCallbacks(reconnect);if(again&&running){h.postDelayed(reconnect,retry*1000L);retry=Math.min(30,retry*2);}}
    void retryNow(){if(running&&!online){h.removeCallbacks(reconnect);if(ws!=null)ws.cancel();ws=null;++generation;connect();}}
    private boolean send(String type,String id,String key,String value){try{if(!online||ws==null)return false;JSONObject j=new JSONObject().put("v",1).put("type",type);if(id!=null)j.put("call_id",id);if(key!=null)j.put(key,value);return ws.send(j.toString());}catch(JSONException e){return false;}}
    private void receive(String text){
        if(text.length()>65536)return;
        try{
            JSONObject j=new JSONObject(text);if(j.optInt("v")!=1)return;String type=j.optString("type");
            if(type.equals("hello")){if(j.optInt("protocol")!=1){lost("Protocolo incompatível",false);return;}online=true;retry=1;lastPong=SystemClock.elapsedRealtime();status="Conectado ao Nexus";JSONArray caps=j.optJSONArray("capabilities");chatSupported=false;if(caps!=null)for(int k=0;k<caps.length();k++)if("chat".equals(caps.optString(k)))chatSupported=true;update();return;}
            if(!online)return;
            if(type.equals("pong")){lastPong=SystemClock.elapsedRealtime();return;}
            if(type.equals("chat_reply")||type.equals("chat_error")){if(!pendingChat.isEmpty()&&pendingChat.equals(j.optString("message_id"))){pendingChat="";h.removeCallbacks(chatTimeout);append(type.equals("chat_reply")?"Nexus: "+j.optString("text"):"Sistema: Não foi possível responder.");update();}return;}
            if(type.equals("error")){note="O Nexus recusou a solicitação.";if(state.equals("starting")||state.equals("negotiating")){if(!callId.isEmpty())send("hangup",callId,null,null);resetCall(note);}update();return;}
            String id=j.optString("call_id");if(!id.matches("[A-Za-z0-9_-]{1,80}"))return;
            if(type.equals("ringing")){
                String dir=j.optString("direction");if(dir.equals("desktop")&&state.equals("idle")){callId=id;direction=dir;state="ringing";h.removeCallbacks(callTimeout);h.postDelayed(callTimeout,45000);ringNotification();update();}
                else if(dir.equals("mobile")&&state.equals("starting")){callId=id;direction=dir;state="ringing";update();}
                else if(state.equals("idle")||state.equals("starting")){send("reject",id,null,null);resetCall("Chamada não disponível.");update();}
                return;
            }
            if(!id.equals(callId))return;
            switch(type){
                case "accepted":
                    if(!micReady||!(state.equals("ringing")||state.equals("negotiating"))){send("hangup",callId,null,null);resetCall("Microfone não autorizado.");break;}
                    if(rtc!=null)break;state="negotiating";cancelRing();try{rtc=new RtcCall(this,h,this);rtc.start();}catch(Exception e){send("hangup",callId,null,null);resetCall("Não foi possível iniciar WebRTC.");}break;
                case "answer": if(rtc!=null&&state.equals("negotiating"))rtc.answer(j.optString("sdp"));break;
                case "active": if(rtc!=null&&state.equals("negotiating")){state="active";h.removeCallbacks(callTimeout);cancelRing();}break;
                case "ended": resetCall("Chamada encerrada ("+j.optString("reason","ended")+").");break;
            }
            update();
        }catch(JSONException ignored){}
    }
    // Called only from a visible Activity after an explicit user gesture and permission.
    boolean prepareMic(){if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)return false;try{foreground(true);micReady=true;return true;}catch(SecurityException|IllegalStateException e){note="Abra o aplicativo e autorize o microfone.";update();return false;}}
    void startCall(){if(!online||!state.equals("idle")||!pendingChat.isEmpty()||!prepareMic())return;note="";state="starting";direction="mobile";h.postDelayed(callTimeout,45000);if(!send("start",null,null,null))resetCall("Não foi possível chamar.");update();}
    void accept(String id){if(!online||!state.equals("ringing")||!direction.equals("desktop")||!callId.equals(id)||!prepareMic())return;cancelRing();state="negotiating";if(!send("accept",callId,null,null))resetCall("Não foi possível atender.");update();}
    void reject(){if(state.equals("ringing")&&!callId.isEmpty()){send("reject",callId,null,null);resetCall("Chamada recusada.");update();}}
    void hangup(){if(!callId.isEmpty())send("hangup",callId,null,null);resetCall("Chamada encerrada.");update();}
    void mute(){muted=!muted;if(rtc!=null)rtc.mute(muted);update();}
    @Override public void offer(RtcCall r,String sdp){if(r==rtc&&state.equals("negotiating")){if(!send("offer",callId,"sdp",sdp))failed(r);}}
    @Override public void failed(RtcCall r){if(r!=rtc)return;send("hangup",callId,null,null);resetCall("Falha de áudio ou conexão WebRTC.");update();}
    private void resetCall(String message){h.removeCallbacks(callTimeout);cancelRing();RtcCall old=rtc;rtc=null;if(old!=null)old.close();state="idle";callId="";direction="";muted=false;micReady=false;if(!message.isEmpty())note=message;if(running)try{foreground(false);}catch(Exception ignored){}}
    void chat(String text){if(!online||!chatSupported||!state.equals("idle")||!pendingChat.isEmpty())return;text=text.trim();if(text.isEmpty()||text.length()>1000)return;try{String id=UUID.randomUUID().toString();JSONObject j=new JSONObject().put("v",1).put("type","chat").put("message_id",id).put("text",text);if(ws!=null&&ws.send(j.toString())){pendingChat=id;append("Você: "+text);h.postDelayed(chatTimeout,45000);update();}}catch(JSONException ignored){}}
    private void append(String s){transcript+= (transcript.isEmpty()?"":"\n\n")+s;if(transcript.length()>20000)transcript=transcript.substring(transcript.length()-20000);}
    private NotificationManager nm(){return getSystemService(NotificationManager.class);}
    private void channels(){NotificationChannel base=new NotificationChannel(BASE,"Conexão com o PC",NotificationManager.IMPORTANCE_LOW);nm().createNotificationChannel(base);NotificationChannel ring=new NotificationChannel(RING,"Chamadas do Nexus",NotificationManager.IMPORTANCE_HIGH);ring.enableVibration(true);ring.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build());nm().createNotificationChannel(ring);}
    private PendingIntent activity(String action,int code){Intent i=new Intent(this,MainActivity.class).setAction(action).putExtra("call_id",callId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);return PendingIntent.getActivity(this,code,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
    private PendingIntent service(String action,int code){return PendingIntent.getService(this,code,new Intent(this,ConnectService.class).setAction(action).putExtra("call_id",callId),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
    private Notification baseNotification(){Notification.Builder b=new Notification.Builder(this,BASE).setSmallIcon(R.drawable.ic_nexus).setContentTitle("Nexus Connect").setContentText(state.equals("idle")?status:"Chamada Nexus em andamento").setContentIntent(activity("OPEN",1)).setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE).addAction(new Notification.Action.Builder(null,"Desconectar",service("STOP",2)).build());if(!state.equals("idle"))b.addAction(new Notification.Action.Builder(null,"Desligar",service("HANGUP",6)).build());return b.build();}
    private void foreground(boolean microphone){Notification n=baseNotification();if(Build.VERSION.SDK_INT>=29){int types=ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;if(microphone&&Build.VERSION.SDK_INT>=30)types|=ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;startForeground(FG,n,types);}else startForeground(FG,n);}
    private void ringNotification(){
        PendingIntent open=activity("INCOMING",3),answer=activity("ANSWER",4),reject=service("REJECT",5);
        Notification.Builder b=new Notification.Builder(this,RING).setSmallIcon(R.drawable.ic_nexus).setContentTitle("Nexus").setContentText("Chamada recebida").setCategory(Notification.CATEGORY_CALL).setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open).setOngoing(true).setTimeoutAfter(45000);
        if(Build.VERSION.SDK_INT>=31)b.setStyle(Notification.CallStyle.forIncomingCall(new Person.Builder().setName("Nexus").setImportant(true).build(),reject,answer));else b.addAction(new Notification.Action.Builder(null,"Recusar",reject).build()).addAction(new Notification.Action.Builder(null,"Atender",answer).build());
        if(Build.VERSION.SDK_INT<34||nm().canUseFullScreenIntent())b.setFullScreenIntent(open,true);
        try{nm().notify(CALL,b.build());}catch(SecurityException ignored){}
    }
    private void cancelRing(){nm().cancel(CALL);}
    void update(){if(running)try{nm().notify(FG,baseNotification());}catch(SecurityException ignored){}if(changed!=null)changed.run();}
    private void disconnect(){running=false;online=false;++generation;h.removeCallbacksAndMessages(null);if(ws!=null)ws.cancel();ws=null;resetCall("");if(client!=null){client.dispatcher().executorService().shutdown();client.connectionPool().evictAll();}client=null;pairing=null;transcript="";pendingChat="";status="Desconectado";stopForeground(STOP_FOREGROUND_REMOVE);update();}
    @Override public void onDestroy(){disconnect();instance=null;if(changed!=null)changed.run();super.onDestroy();}
}
