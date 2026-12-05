package com.nkjeff.quill;

import android.bluetooth.*;
import android.content.Context;
import android.os.Build;
import org.json.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

final class BluetoothSync {
    interface Callback { void done(String message); }
    static final UUID SERVICE = UUID.fromString("8a7d3c10-5e21-4a9b-9c33-2a6e7d410001");
    private static final String SERVICE_NAME = "QuillSecureSync";
    private final Context context;
    private final NotesDb db;
    BluetoothSync(Context c, NotesDb d) { context=c.getApplicationContext(); db=d; }

    void listen(String pin, Callback cb) {
        new Thread(() -> {
            BluetoothServerSocket server=null; BluetoothSocket socket=null;
            try {
                BluetoothAdapter a=BluetoothAdapter.getDefaultAdapter();
                if(a==null || !a.isEnabled()) throw new IOException("请先开启蓝牙");
                server=a.listenUsingRfcommWithServiceRecord(SERVICE_NAME,SERVICE);
                socket=server.accept();
                exchange(socket,pin);
                cb.done("同步完成");
            } catch(Exception e) { cb.done("同步失败："+safe(e)); }
            finally { try { if(socket!=null) socket.close(); } catch(Exception ignored){} try { if(server!=null) server.close(); } catch(Exception ignored){} }
        }).start();
    }

    void connect(BluetoothDevice device,String pin,Callback cb) {
        new Thread(() -> {
            BluetoothSocket socket=null;
            try {
                socket=device.createRfcommSocketToServiceRecord(SERVICE);
                socket.connect();
                exchange(socket,pin);
                cb.done("同步完成");
            } catch(Exception e) { cb.done("同步失败："+safe(e)); }
            finally { try { if(socket!=null) socket.close(); } catch(Exception ignored){} }
        }).start();
    }

    private static String safe(Exception e) {
        String m=e.getMessage(); return m==null?e.getClass().getSimpleName():m;
    }

    private void exchange(BluetoothSocket socket,String pin) throws Exception {
        if(pin==null || !pin.matches("[0-9]{6}")) throw new IOException("配对码必须是6位数字");
        DataInputStream in=new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        DataOutputStream out=new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));

        KeyPairGenerator gen=KeyPairGenerator.getInstance("EC");
        gen.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair pair=gen.generateKeyPair();
        byte[] nonce=new byte[32]; new SecureRandom().nextBytes(nonce);
        byte[] pub=pair.getPublic().getEncoded();
        writeFrame(out,join(pub,nonce));
        byte[] peer=readFrame(in,2048);
        if(peer.length<33) throw new IOException("无效握手数据");
        byte[] peerPub=Arrays.copyOf(peer,peer.length-32);
        byte[] peerNonce=Arrays.copyOfRange(peer,peer.length-32,peer.length);
        PublicKey remote=KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(peerPub));
        KeyAgreement ka=KeyAgreement.getInstance("ECDH");
        ka.init(pair.getPrivate()); ka.doPhase(remote,true);
        byte[] shared=ka.generateSecret();
        byte[] first=compare(nonce,peerNonce)<=0?nonce:peerNonce;\n        byte[] second=first==nonce?peerNonce:nonce;\n        byte[] salt=join(first,second);
        PBEKeySpec ps=new PBEKeySpec(pin.toCharArray(),salt,200000,256);
        byte[] pinKey=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(ps).getEncoded();
        byte[] material=hkdf(shared,pinKey,"Quill Bluetooth sync v1".getBytes(StandardCharsets.UTF_8),64);
        byte[] enc=Arrays.copyOfRange(material,0,32), auth=Arrays.copyOfRange(material,32,64);
        byte[] transcript=join(pub,peerPub,nonce,peerNonce);
        byte[] proof=hmac(auth,transcript);
        writeFrame(out,proof);
        byte[] remoteProof=readFrame(in,64);
        byte[] expected=hmac(auth,join(peerPub,pub,peerNonce,nonce));
        if(!MessageDigest.isEqual(remoteProof,expected)) throw new SecurityException("配对码错误或设备认证失败");

        byte[] local=serialize(db.snapshot());
        writeFrame(out,encrypt(enc,local));
        byte[] remoteData=decrypt(enc,readFrame(in,8*1024*1024));
        db.merge(new JSONArray(new String(remoteData,StandardCharsets.UTF_8)));
    }

    private static int compare(byte[] a,byte[] b) { for(int i=0;i<Math.min(a.length,b.length);i++){ int x=a[i]&255,y=b[i]&255; if(x!=y)return x-y; } return a.length-b.length; }\n    private static byte[] serialize(JSONArray a) throws Exception { return a.toString().getBytes(StandardCharsets.UTF_8); }
    private static byte[] encrypt(byte[] key,byte[] data) throws Exception {
        byte[] iv=new byte[12]; new SecureRandom().nextBytes(iv);
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));
        return join(iv,c.doFinal(data));
    }
    private static byte[] decrypt(byte[] key,byte[] data) throws Exception {
        if(data.length<28) throw new IOException("加密数据长度错误");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,Arrays.copyOf(data,12)));
        return c.doFinal(Arrays.copyOfRange(data,12,data.length));
    }
    private static byte[] hkdf(byte[] ikm,byte[] salt,byte[] info,int len) throws Exception {
        byte[] prk=hmac(salt,ikm), out=new byte[0], t=new byte[0];
        for(int i=1;out.length<len;i++){ t=hmac(prk,join(t,info,new byte[]{(byte)i})); out=join(out,t); }
        return Arrays.copyOf(out,len);
    }
    private static byte[] hmac(byte[] key,byte[] data) throws Exception {
        Mac m=Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(key,"HmacSHA256")); return m.doFinal(data);
    }
    private static byte[] join(byte[]... arrays) throws IOException {
        ByteArrayOutputStream b=new ByteArrayOutputStream(); for(byte[] a:arrays)b.write(a); return b.toByteArray();
    }
    private static void writeFrame(DataOutputStream out,byte[] b) throws IOException {
        if(b.length>8*1024*1024) throw new IOException("数据过大");
        out.writeInt(b.length); out.write(b); out.flush();
    }
    private static byte[] readFrame(DataInputStream in,int max) throws IOException {
        int n=in.readInt(); if(n<1 || n>max) throw new IOException("数据帧长度非法");
        byte[] b=new byte[n]; in.readFully(b); return b;
    }
}