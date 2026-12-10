package com.nexus.connect;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.JSONObject;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.security.cert.CertificateException;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.net.ssl.SSLContext;
import javax.net.ssl.X509TrustManager;
import javax.net.ssl.TrustManager;
import okhttp3.OkHttpClient;
import java.util.concurrent.TimeUnit;

final class Pairing {
    static final String ALIAS = "nexus.connect.pairing.v1";
    final String host, token, pin;
    Pairing(String host, String token, String pin) {
        this.host = host.trim(); this.token = token.trim(); this.pin = pin.replaceAll("[\\s:\\u200B\\uFEFF]", "").toLowerCase(java.util.Locale.ROOT);
        if (!this.host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) throw new IllegalArgumentException("Informe o IPv4 do PC, sem porta.");
        for (String s : this.host.split("\\.")) if (Integer.parseInt(s)>255 || (s.length()>1 && s.startsWith("0"))) throw new IllegalArgumentException("IPv4 inválido.");
        if (!this.token.matches("[A-Za-z0-9_-]{32,128}")) throw new IllegalArgumentException("Token inválido: use somente letras, números, hífen e underline (32 a 128 caracteres).");
        if (!this.pin.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("SHA-256 precisa de 64 caracteres hexadecimais.");
    }
    private static SecretKey key() throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore"); ks.load(null);
        if (!ks.containsAlias(ALIAS)) {
            KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
            g.generateKey();
        }
        return (SecretKey)ks.getKey(ALIAS,null);
    }
    void save(Context c) throws Exception {
        Cipher enc=Cipher.getInstance("AES/GCM/NoPadding"); enc.init(Cipher.ENCRYPT_MODE,key());
        byte[] data=enc.doFinal(new JSONObject().put("host",host).put("token",token).put("pin",pin).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if(!c.getSharedPreferences("pairing",0).edit().putString("iv",Base64.encodeToString(enc.getIV(),Base64.NO_WRAP)).putString("data",Base64.encodeToString(data,Base64.NO_WRAP)).commit()) throw new IllegalStateException("Falha ao salvar.");
    }
    static Pairing load(Context c) throws Exception {
        android.content.SharedPreferences p=c.getSharedPreferences("pairing",0);
        String data=p.getString("data",null); if(data==null) return null;
        Cipher dec=Cipher.getInstance("AES/GCM/NoPadding"); dec.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(p.getString("iv",""),Base64.NO_WRAP)));
        JSONObject j=new JSONObject(new String(dec.doFinal(Base64.decode(data,Base64.NO_WRAP)),java.nio.charset.StandardCharsets.UTF_8));
        return new Pairing(j.getString("host"),j.getString("token"),j.getString("pin"));
    }
    static void forget(Context c) throws Exception {
        c.getSharedPreferences("pairing",0).edit().clear().commit(); KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);ks.deleteEntry(ALIAS);
    }
    private boolean matches(X509Certificate cert) throws Exception {
        byte[] actual=MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
        byte[] wanted=new byte[32]; for(int i=0;i<32;i++)wanted[i]=(byte)Integer.parseInt(pin.substring(i*2,i*2+2),16);
        return MessageDigest.isEqual(actual,wanted);
    }
    OkHttpClient client() throws Exception {
        // Trust only the exact provisioned self-signed certificate. No global changes.
        X509TrustManager trust=new X509TrustManager(){
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            public void checkClientTrusted(X509Certificate[] chain,String auth) throws CertificateException {throw new CertificateException("Client certificates not supported");}
            public void checkServerTrusted(X509Certificate[] chain,String auth) throws CertificateException {
                try {if(chain==null||chain.length!=1||!matches(chain[0]))throw new CertificateException("Pin mismatch");chain[0].checkValidity();chain[0].verify(chain[0].getPublicKey());}
                catch(Exception e){throw new CertificateException("Invalid pinned certificate",e);}
            }
        };
        SSLContext ssl=SSLContext.getInstance("TLS");ssl.init(null,new TrustManager[]{trust},null);
        return new OkHttpClient.Builder().sslSocketFactory(ssl.getSocketFactory(),trust)
                .hostnameVerifier((name,session)->{try{return host.equals(name)&&matches((X509Certificate)session.getPeerCertificates()[0]);}catch(Exception e){return false;}})
                .followRedirects(false).followSslRedirects(false).connectTimeout(10,TimeUnit.SECONDS).readTimeout(0,TimeUnit.SECONDS).pingInterval(20,TimeUnit.SECONDS).build();
    }
}
