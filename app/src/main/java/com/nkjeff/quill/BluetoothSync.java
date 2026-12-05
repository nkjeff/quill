package com.nkjeff.quill;

import android.bluetooth.*;
import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import org.json.*;
import java.io.*;
import java.math.BigInteger;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import javax.net.ssl.*;
import javax.security.auth.x500.X500Principal;

final class BluetoothSync {
    interface Callback { void done(String message); }
    static final UUID SERVICE = UUID.fromString("8a7d3c10-5e21-4a9b-9c33-2a6e7d410001");
    private static final String SERVICE_NAME = "QuillSecureSync";
    private static final String IDENTITY_ALIAS = "quill-tls-identity";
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
                exchange(socket,pin,false);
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
                exchange(socket,pin,true);
                cb.done("同步完成");
            } catch(Exception e) { cb.done("同步失败："+safe(e)); }
            finally { try { if(socket!=null) socket.close(); } catch(Exception ignored){} }
        }).start();
    }

    private static String safe(Exception e) {
        String m=e.getMessage(); return m==null?e.getClass().getSimpleName():m;
    }

    private void exchange(BluetoothSocket raw,String pin,boolean client) throws Exception {
        if(pin==null || !pin.matches("[0-9]{8}")) throw new IOException("配对码必须是8位数字");
        String address=raw.getRemoteDevice().getAddress();
        PinTrustManager trust=new PinTrustManager(context,address);
        ensureIdentity();
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore"); ks.load(null);
        KeyManagerFactory kmf=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks,null);
        SSLContext tls=SSLContext.getInstance("TLSv1.2");
        tls.init(kmf.getKeyManagers(),new TrustManager[]{trust},new SecureRandom());
        SSLSocket ssl=(SSLSocket)tls.getSocketFactory().createSocket(new BluetoothSocketAdapter(raw),address,0,true);
        ssl.setUseClientMode(client);
        if(!client) ssl.setNeedClientAuth(true);
        ssl.setEnabledProtocols(new String[]{"TLSv1.2"});
        ssl.startHandshake();

        byte[] peerFingerprint=fingerprint((X509Certificate)ssl.getSession().getPeerCertificates()[0]);
        byte[] localFingerprint=fingerprint((X509Certificate)ks.getCertificate(IDENTITY_ALIAS));
        byte[] localNonce=new byte[32]; new SecureRandom().nextBytes(localNonce);
        DataInputStream in=new DataInputStream(new BufferedInputStream(ssl.getInputStream()));
        DataOutputStream out=new DataOutputStream(new BufferedOutputStream(ssl.getOutputStream()));
        writeFrame(out,localNonce);
        byte[] peerNonce=readFrame(in,64);
        if(peerNonce.length!=32) throw new IOException("配对握手数据无效");
        boolean localFirst=compare(localNonce,peerNonce)<=0;
        byte[] first=localFirst?localNonce:peerNonce;
        byte[] second=localFirst?peerNonce:localNonce;
        byte[] certFirst=localFirst?localFingerprint:peerFingerprint;
        byte[] certSecond=localFirst?peerFingerprint:localFingerprint;
        byte[] transcript=join("Quill TLS pairing v1".getBytes(StandardCharsets.UTF_8),first,second,certFirst,certSecond);
        byte[] salt=join(first,second);
        PBEKeySpec ps=new PBEKeySpec(pin.toCharArray(),salt,310000,256);
        byte[] authKey=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(ps).getEncoded();
        byte[] proof=hmac(authKey,transcript);
        writeFrame(out,proof);
        byte[] peerProof=readFrame(in,64);
        byte[] expected=hmac(authKey,transcript);
        if(!MessageDigest.isEqual(peerProof,expected)) throw new SecurityException("配对码错误或设备身份验证失败");
        trust.pinAfterSuccessfulPairing(peerFingerprint);

        writeFrame(out,serialize(db.snapshot()));
        byte[] remoteData=readFrame(in,8*1024*1024);
        db.merge(new JSONArray(new String(remoteData,StandardCharsets.UTF_8)));
        ssl.close();
    }

    private static final class BluetoothSocketAdapter extends Socket {
        private final BluetoothSocket delegate;
        private int timeout;
        BluetoothSocketAdapter(BluetoothSocket socket){delegate=socket;}
        @Override public InputStream getInputStream() throws IOException{return delegate.getInputStream();}
        @Override public OutputStream getOutputStream() throws IOException{return delegate.getOutputStream();}
        @Override public synchronized void close() throws IOException{delegate.close();}
        @Override public boolean isConnected(){return delegate.isConnected();}
        @Override public boolean isClosed(){return !delegate.isConnected();}
        @Override public boolean isBound(){return true;}
        @Override public boolean isInputShutdown(){return false;}
        @Override public boolean isOutputShutdown(){return false;}
        @Override public InetAddress getInetAddress(){return null;}
        @Override public InetAddress getLocalAddress(){return null;}
        @Override public int getPort(){return 0;}
        @Override public int getLocalPort(){return 0;}
        @Override public SocketAddress getRemoteSocketAddress(){return null;}
        @Override public SocketAddress getLocalSocketAddress(){return null;}
        @Override public synchronized void setSoTimeout(int value){timeout=value;}
        @Override public synchronized int getSoTimeout(){return timeout;}
        @Override public void shutdownInput() throws IOException{delegate.close();}
        @Override public void shutdownOutput() throws IOException{delegate.close();}
    }

    private void ensureIdentity() throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore"); ks.load(null);
        if(ks.containsAlias(IDENTITY_ALIAS)) return;
        KeyPairGenerator gen=KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC,"AndroidKeyStore");
        long now=System.currentTimeMillis();
        KeyGenParameterSpec spec=new KeyGenParameterSpec.Builder(IDENTITY_ALIAS,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
            .setAlgorithmParameterSpec(new java.security.spec.ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setCertificateSubject(new X500Principal("CN=Quill Bluetooth Device"))
            .setCertificateSerialNumber(BigInteger.ONE)
            .setCertificateNotBefore(new Date(now-86400000L))
            .setCertificateNotAfter(new Date(now+315360000000L))
            .build();
        gen.initialize(spec); gen.generateKeyPair();
    }

    private static final class PinTrustManager implements X509TrustManager {
        private final Context context; private final String address; private byte[] candidate;
        PinTrustManager(Context c,String a){context=c;address=a;}
        private void check(X509Certificate[] chain) throws CertificateException {
            if(chain==null || chain.length==0) throw new CertificateException("缺少设备证书");
            try {
                byte[] fp=fingerprint(chain[0]);
                String pinned=context.getSharedPreferences("bluetooth_pins",Context.MODE_PRIVATE).getString("peer_"+address,null);
                if(pinned!=null && !MessageDigest.isEqual(fp,hex(pinned))) throw new CertificateException("对端设备公钥指纹已变化，拒绝连接");
                candidate=fp;
            } catch(CertificateException e){throw e;} catch(Exception e){throw new CertificateException(e);}
        }
        @Override public void checkClientTrusted(X509Certificate[] chain,String authType) throws CertificateException {check(chain);}
        @Override public void checkServerTrusted(X509Certificate[] chain,String authType) throws CertificateException {check(chain);}
        @Override public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
        void pinAfterSuccessfulPairing(byte[] fingerprint) throws Exception {
            if(candidate==null || !MessageDigest.isEqual(candidate,fingerprint)) throw new SecurityException("证书指纹校验失败");
            String value=hex(fingerprint);
            context.getSharedPreferences("bluetooth_pins",Context.MODE_PRIVATE).edit().putString("peer_"+address,value).commit();
        }
    }

    private static byte[] fingerprint(X509Certificate cert) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(cert.getPublicKey().getEncoded());
    }
    private static byte[] serialize(JSONArray a) { return a.toString().getBytes(StandardCharsets.UTF_8); }
    private static int compare(byte[] a,byte[] b) { for(int i=0;i<Math.min(a.length,b.length);i++){int x=a[i]&255,y=b[i]&255;if(x!=y)return x-y;}return a.length-b.length; }
    private static byte[] hmac(byte[] key,byte[] data) throws Exception {
        Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(key,"HmacSHA256"));return m.doFinal(data);
    }
    private static byte[] join(byte[]... arrays) throws IOException {
        ByteArrayOutputStream b=new ByteArrayOutputStream();for(byte[] a:arrays)b.write(a);return b.toByteArray();
    }
    private static byte[] hex(String value) {
        byte[] out=new byte[value.length()/2];for(int i=0;i<out.length;i++)out[i]=(byte)Integer.parseInt(value.substring(i*2,i*2+2),16);return out;
    }
    private static String hex(byte[] value) {
        StringBuilder s=new StringBuilder();for(byte b:value)s.append(String.format(Locale.US,"%02x",b&255));return s.toString();
    }
    private static void writeFrame(DataOutputStream out,byte[] b) throws IOException {
        if(b.length>8*1024*1024) throw new IOException("数据过大");
        out.writeInt(b.length);out.write(b);out.flush();
    }
    private static byte[] readFrame(DataInputStream in,int max) throws IOException {
        int n=in.readInt();if(n<1||n>max)throw new IOException("数据帧长度非法");
        byte[] b=new byte[n];in.readFully(b);return b;
    }
}