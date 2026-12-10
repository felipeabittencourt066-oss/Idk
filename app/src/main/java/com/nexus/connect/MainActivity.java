package com.nexus.connect;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;

public final class MainActivity extends Activity {
    static final int GOLD=0xffd6b36b, BG=0xff101112, FG=0xfff2eee5, MUTED=0xffaaa69b;
    LinearLayout root, callPanel;
    TextView status, note, callState, transcript, chatHint;
    Button connect, retry, call, accept, reject, end, mute, send;
    EditText host, token, pin, message;
    ScrollView messages;
    String pendingAction="", pendingId="";
    boolean requestingMic;
    private final Runnable listener=()->render();
    int dp(int x){return Math.round(getResources().getDisplayMetrics().density*x);}
    @Override public void onCreate(Bundle state){super.onCreate(state);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE,WindowManager.LayoutParams.FLAG_SECURE);build();restore();capture(getIntent());}
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);capture(i);if(hasWindowFocus())performPending();render();}
    @Override protected void onResume(){super.onResume();ConnectService.changed=listener;render();}
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus)performPending();}
    @Override protected void onPause(){if(ConnectService.changed==listener)ConnectService.changed=null;super.onPause();}
    private void capture(Intent i){if(i==null)return;String action=i.getAction();if("ANSWER".equals(action)){pendingAction="accept";pendingId=i.getStringExtra("call_id");i.setAction("OPEN");}if("INCOMING".equals(action)||"ANSWER".equals(action)){if(Build.VERSION.SDK_INT>=27){setShowWhenLocked(true);setTurnScreenOn(true);}else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED|WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);}}
    private void performPending(){if(!requestingMic&&!pendingAction.isEmpty()&&hasWindowFocus()){ConnectService s=ConnectService.instance;if(s==null||!s.state.equals("ringing")||!s.callId.equals(pendingId)||!s.direction.equals("desktop")){pendingAction="";pendingId="";return;}requestMic("accept",pendingId);}}
    private TextView label(String text,int size,int color){TextView t=new TextView(this);t.setText(text);t.setTextSize(size);t.setTextColor(color);t.setPadding(0,dp(5),0,dp(5));return t;}
    private GradientDrawable bg(int fill,int stroke){GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(12));d.setStroke(dp(1),stroke);return d;}
    private Button button(String text,Runnable fn){Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextColor(GOLD);b.setBackground(bg(0xff1b1c1e,0xff5d5138));b.setPadding(dp(12),dp(8),dp(12),dp(8));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(48));p.setMargins(0,dp(5),0,dp(5));b.setLayoutParams(p);b.setOnClickListener(v->fn.run());return b;}
    private EditText field(String hint,boolean secret){EditText e=new EditText(this);e.setSingleLine(true);e.setHint(hint);e.setTextColor(FG);e.setHintTextColor(MUTED);e.setTextSize(15);e.setPadding(dp(12),dp(10),dp(12),dp(10));e.setBackground(bg(0xff171819,0xff454139));e.setInputType(InputType.TYPE_CLASS_TEXT|(secret?InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(49));p.setMargins(0,dp(4),0,dp(4));e.setLayoutParams(p);return e;}
    private void build(){
        ScrollView outer=new ScrollView(this);outer.setFillViewport(true);root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(22),dp(18),dp(22),dp(24));root.setBackgroundColor(BG);outer.addView(root);setContentView(outer);
        ImageView eye=new ImageView(this);eye.setImageResource(R.drawable.ic_nexus);LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(dp(80),dp(80));ep.gravity=Gravity.CENTER;root.addView(eye,ep);
        TextView title=label("NEXUS CONNECT",23,GOLD);title.setGravity(Gravity.CENTER);title.setLetterSpacing(.12f);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);root.addView(title);
        TextView sub=label("Seu assistente, na sua rede.",14,MUTED);sub.setGravity(Gravity.CENTER);root.addView(sub);status=label("Desconectado",16,GOLD);status.setGravity(Gravity.CENTER);root.addView(status);note=label("",13,MUTED);root.addView(note);
        root.addView(label("PAREAMENTO",13,GOLD));host=field("IPv4 do PC (ex.: 192.168.1.20)",false);token=field("Token privado",true);pin=field("SHA-256 do certificado",false);root.addView(host);root.addView(token);root.addView(pin);
        connect=button("Salvar e conectar",()->saveConnect());root.addView(connect);retry=button("Reconectar agora",()->{ConnectService s=ConnectService.instance;if(s!=null)s.retryNow();});root.addView(retry);
        root.addView(button("Esquecer pareamento",()->{stop();try{Pairing.forget(this);}catch(Exception e){toast("Não foi possível apagar a chave.");}host.setText("");token.setText("");pin.setText("");render();}));
        root.addView(button("Permitir chamadas na tela bloqueada",()->permissionsSettings()));
        root.addView(label("CHAMADAS",13,GOLD));callPanel=new LinearLayout(this);callPanel.setOrientation(LinearLayout.VERTICAL);callPanel.setPadding(dp(14),dp(10),dp(14),dp(10));callPanel.setBackground(bg(0xff171819,0xff55472d));root.addView(callPanel);callState=label("Nenhuma chamada",19,FG);callPanel.addView(callState);
        call=button("Ligar para o Nexus",()->requestMic("start",""));callPanel.addView(call);accept=button("Atender",()->{ConnectService s=ConnectService.instance;if(s!=null)requestMic("accept",s.callId);});callPanel.addView(accept);reject=button("Recusar",()->{ConnectService s=ConnectService.instance;if(s!=null)s.reject();});callPanel.addView(reject);end=button("Desligar",()->{ConnectService s=ConnectService.instance;if(s!=null)s.hangup();});callPanel.addView(end);mute=button("Silenciar microfone",()->{ConnectService s=ConnectService.instance;if(s!=null)s.mute();});callPanel.addView(mute);
        root.addView(label("MENSAGENS",13,GOLD));chatHint=label("",13,MUTED);root.addView(chatHint);messages=new ScrollView(this);transcript=label("",15,FG);transcript.setTextIsSelectable(true);messages.addView(transcript);root.addView(messages,new LinearLayout.LayoutParams(-1,dp(150)));message=field("Escreva para o Nexus…",false);message.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(1000)});root.addView(message);send=button("Enviar",()->{ConnectService s=ConnectService.instance;if(s!=null&&s.chatSupported&&s.online&&s.state.equals("idle")&&s.pendingChat.isEmpty()){s.chat(message.getText().toString());if(!s.pendingChat.isEmpty())message.setText("");}});root.addView(send);
        root.addView(label("LAN • Sem nuvem • Áudio somente durante chamada. A conexão em segundo plano mantém uma notificação visível.",12,MUTED));
    }
    private void restore(){try{Pairing p=Pairing.load(this);if(p!=null){host.setText(p.host);token.setText(p.token);pin.setText(p.pin);}}catch(Exception e){toast("Pareie novamente.");}}
    private void saveConnect(){ConnectService s=ConnectService.instance;if(s!=null&&s.running){stop();return;}try{new Pairing(host.getText().toString(),token.getText().toString(),pin.getText().toString()).save(this);}catch(Exception e){toast("Confira IP, token e SHA-256 do certificado.");return;}if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},201);return;}start();}
    private void start(){try{startForegroundService(new Intent(this,ConnectService.class).setAction("CONNECT"));}catch(Exception e){toast("Não foi possível iniciar a conexão.");}}
    private void stop(){stopService(new Intent(this,ConnectService.class));}
    private void requestMic(String action,String id){ConnectService s=ConnectService.instance;if(s==null||!s.online)return;pendingAction=action;pendingId=id;if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestingMic=true;requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},202);return;}finishMic();}
    private void finishMic(){String action=pendingAction,id=pendingId;pendingAction="";pendingId="";ConnectService s=ConnectService.instance;if(s==null)return;if("start".equals(action))s.startCall();else if("accept".equals(action))s.accept(id);}
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){super.onRequestPermissionsResult(request,permissions,results);boolean ok=results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED;if(request==201){if(ok)start();else toast("Notificações são necessárias para chamadas em segundo plano.");}if(request==202){requestingMic=false;if(ok)finishMic();else{pendingAction="";pendingId="";toast("Microfone não autorizado.");}}}
    private void permissionsSettings(){try{if(Build.VERSION.SDK_INT>=34&&!getSystemService(NotificationManager.class).canUseFullScreenIntent())startActivity(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,Uri.parse("package:"+getPackageName())));else startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));}catch(Exception e){toast("Confira as notificações nas configurações do Android.");}}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private void show(View v,boolean yes){v.setVisibility(yes?View.VISIBLE:View.GONE);}
    private void render(){ConnectService s=ConnectService.instance;boolean running=s!=null&&s.running,online=running&&s.online;String st=running?s.state:"idle";boolean incoming=st.equals("ringing")&&s.direction.equals("desktop");status.setText(running?s.status:"Desconectado");note.setText(running?s.note:"");connect.setText(running?"Desconectar":"Salvar e conectar");host.setEnabled(!running);token.setEnabled(!running);pin.setEnabled(!running);show(retry,running&&!online);show(call,st.equals("idle"));call.setEnabled(online&&s.pendingChat.isEmpty());show(accept,incoming);show(reject,incoming);show(end,!st.equals("idle")&&!incoming);show(mute,st.equals("active"));if(running)mute.setText(s.muted?"Reativar microfone":"Silenciar microfone");callState.setText(incoming?"Nexus está ligando…":st.equals("starting")||st.equals("ringing")?"Aguardando autorização no PC…":st.equals("negotiating")?"Conectando áudio seguro…":st.equals("active")?"Chamada em andamento":"Nenhuma chamada");boolean chat=online&&s.chatSupported;chatHint.setText(!online?"Conecte o PC para conversar.":!chat?"O servidor v1 não oferece mensagens. Veja o complemento opcional.":!s.pendingChat.isEmpty()?"Nexus está respondendo…":"Conversa local, sem comandos remotos.");message.setEnabled(chat);send.setEnabled(chat&&st.equals("idle")&&s.pendingChat.isEmpty());String t=running?s.transcript:"";if(!t.contentEquals(transcript.getText())){transcript.setText(t);messages.post(()->messages.fullScroll(View.FOCUS_DOWN));}for(int i=5;i<root.getChildCount();i++){if(i<13||i>14)show(root.getChildAt(i),st.equals("idle"));}show(retry,st.equals("idle")&&running&&!online);if(st.equals("idle")){if(Build.VERSION.SDK_INT>=27){setShowWhenLocked(false);setTurnScreenOn(false);}else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED|WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);}}
}
