package com.nexus.connect;

import android.content.Context;
import android.os.Handler;
import android.media.AudioManager;
import org.webrtc.*;
import org.webrtc.audio.JavaAudioDeviceModule;
import java.util.Collections;

final class RtcCall {
    interface Events { void offer(RtcCall source,String sdp); void failed(RtcCall source); }
    private final Handler main;
    private final Events events;
    private final AudioManager audio;
    private final int oldMode;
    private final boolean oldSpeaker;
    private PeerConnectionFactory factory;
    private JavaAudioDeviceModule adm;
    private PeerConnection pc;
    private AudioSource source;
    private AudioTrack track;
    private boolean closed, localSet, sent;
    private static boolean initialized;
    RtcCall(Context context,Handler main,Events events) {
        this.main=main;this.events=events;
        audio=(AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
        oldMode=audio.getMode();oldSpeaker=audio.isSpeakerphoneOn();
        try {
            audio.setMode(AudioManager.MODE_IN_COMMUNICATION); audio.setSpeakerphoneOn(true);
            if(!initialized){PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context.getApplicationContext()).createInitializationOptions());initialized=true;}
            adm=JavaAudioDeviceModule.builder(context).setUseHardwareAcousticEchoCanceler(true).setUseHardwareNoiseSuppressor(true).createAudioDeviceModule();
            factory=PeerConnectionFactory.builder().setAudioDeviceModule(adm).createPeerConnectionFactory();
            PeerConnection.RTCConfiguration config=new PeerConnection.RTCConfiguration(Collections.emptyList());
            config.sdpSemantics=PeerConnection.SdpSemantics.UNIFIED_PLAN;
            pc=factory.createPeerConnection(config,new PeerConnection.Observer(){
                public void onSignalingChange(PeerConnection.SignalingState s){}
                public void onIceConnectionChange(PeerConnection.IceConnectionState s){if(s==PeerConnection.IceConnectionState.FAILED||s==PeerConnection.IceConnectionState.CLOSED)fail();}
                public void onIceConnectionReceivingChange(boolean b){}
                public void onIceGatheringChange(PeerConnection.IceGatheringState s){if(s==PeerConnection.IceGatheringState.COMPLETE)main.post(()->maybeOffer());}
                public void onIceCandidate(IceCandidate c){} // non-trickle
                public void onIceCandidatesRemoved(IceCandidate[] c){}
                public void onAddStream(MediaStream s){}
                public void onRemoveStream(MediaStream s){}
                public void onDataChannel(DataChannel c){c.close();}
                public void onRenegotiationNeeded(){}
                public void onAddTrack(RtpReceiver r,MediaStream[] s){if(r.track()!=null)r.track().setEnabled(true);}
            });
            if(pc==null)throw new IllegalStateException();
            MediaConstraints constraints=new MediaConstraints();
            for(String k:new String[]{"googEchoCancellation","googNoiseSuppression","googAutoGainControl"})constraints.mandatory.add(new MediaConstraints.KeyValuePair(k,"true"));
            source=factory.createAudioSource(constraints);track=factory.createAudioTrack("nexus_microphone",source);
            pc.addTransceiver(track,new RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV));
        }catch(Exception|LinkageError e){close();throw new IllegalStateException("WebRTC indisponível",e);}
    }
    private abstract class Observer implements SdpObserver {
        public void onCreateSuccess(SessionDescription d){}
        public void onSetSuccess(){}
        public void onCreateFailure(String e){fail();}
        public void onSetFailure(String e){fail();}
    }
    void start(){pc.createOffer(new Observer(){public void onCreateSuccess(SessionDescription s){main.post(()->{if(!closed)pc.setLocalDescription(new Observer(){public void onSetSuccess(){main.post(()->{localSet=true;maybeOffer();});}},s);});}},new MediaConstraints());}
    private void maybeOffer(){if(closed||sent||!localSet||pc.iceGatheringState()!=PeerConnection.IceGatheringState.COMPLETE)return;SessionDescription d=pc.getLocalDescription();if(d==null||!valid(d.description)){fail();return;}sent=true;events.offer(this,d.description);}
    static boolean valid(String s){return s!=null&&s.length()<60000&&s.contains("a=fingerprint:sha-256 ")&&!s.contains("m=video ")&&!s.contains("m=application ")&&s.split("(?m)^m=audio ",-1).length==2;}
    void answer(String s){if(closed||!sent||!valid(s)){fail();return;}pc.setRemoteDescription(new Observer(){},new SessionDescription(SessionDescription.Type.ANSWER,s));}
    void mute(boolean value){if(!closed&&track!=null)track.setEnabled(!value);}
    private void fail(){main.post(()->{if(!closed)events.failed(this);});}
    void close(){if(closed)return;closed=true;if(track!=null)track.setEnabled(false);if(pc!=null){pc.close();pc.dispose();}if(track!=null)track.dispose();if(source!=null)source.dispose();if(factory!=null)factory.dispose();if(adm!=null)adm.release();audio.setSpeakerphoneOn(oldSpeaker);audio.setMode(oldMode);}
}
