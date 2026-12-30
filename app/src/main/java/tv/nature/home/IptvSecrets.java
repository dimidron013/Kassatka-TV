package tv.nature.home;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.Base64;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** One non-exportable wrapping key per subscription. Keep only a few unwrapped
 * session keys in memory. Never call Android Keystore once per playlist row. */
final class IptvSecrets {
    private static final String PREFIX="tv.nature.home.iptv.v1.";
    private static KeyStore testStore;
    private static final LinkedHashMap<String,Key> cache=new LinkedHashMap<>(8,0.75f,true);
    static final class Locked extends IllegalStateException {}
    private static final class Key {
        final String envelope;
        final SecretKey data;
        Key(String envelope,SecretKey data){this.envelope=envelope;this.data=data;}
    }
    static synchronized void testKeys(KeyStore store){testStore=store;cache.clear();}
    private static KeyStore storage()throws Exception{
        if(testStore!=null)return testStore;
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        return store;
    }
    private static SecretKey fresh()throws Exception{
        KeyGenerator g=KeyGenerator.getInstance("AES");
        g.init(256);
        return g.generateKey();
    }
    private static SecretKey master(String owner,boolean create)throws Exception{
        String alias=PREFIX+owner;
        KeyStore store=storage();
        char[] password=testStore==null?null:new char[0];
        SecretKey key=(SecretKey)store.getKey(alias,password);
        if(key!=null)return key;
        if(!create)throw new Locked();
        if(testStore!=null){
            key=fresh();
            store.setKeyEntry(alias,key,password,null);
            return key;
        }
        KeyGenerator g=KeyGenerator.getInstance("AES","AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setKeySize(256)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }
    private static String seal(SecretKey key,String context,byte[] plain)throws Exception{
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key);
        cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
        byte[] iv=cipher.getIV(),body=cipher.doFinal(plain);
        if(iv.length!=12)throw new Locked();
        byte[] result=Arrays.copyOf(iv,iv.length+body.length);
        System.arraycopy(body,0,result,iv.length,body.length);
        return Base64.getEncoder().encodeToString(result);
    }
    private static byte[] open(SecretKey key,String context,String encrypted)throws Exception{
        byte[] raw=Base64.getDecoder().decode(encrypted);
        if(raw.length<28)throw new Locked();
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,raw,0,12));
        cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
        return cipher.doFinal(raw,12,raw.length-12);
    }
    private static Key key(String owner,String envelope)throws Exception{
        Key existing=cache.get(owner);
        if(existing!=null && (envelope==null || envelope.equals(existing.envelope)))return existing;
        SecretKey root=master(owner,envelope==null);
        Key key;
        if(envelope==null){
            SecretKey data=fresh();
            key=new Key(seal(root,owner,data.getEncoded()),data);
        }else key=new Key(envelope,new SecretKeySpec(open(root,owner,envelope),"AES"));
        cache.put(owner,key);
        if(cache.size()>8)cache.remove(cache.keySet().iterator().next());
        return key;
    }
    static synchronized String protect(String owner,String plain){
        try{
            Key k=key(owner,null);
            return k.envelope+"."+seal(k.data,owner,plain.getBytes(StandardCharsets.UTF_8));
        }catch(Exception invalid){throw new Locked();}
    }
    static synchronized String reveal(String owner,String encrypted){
        try{
            int pos=encrypted.indexOf('.');
            Key k=key(owner,encrypted.substring(0,pos));
            return new String(open(k.data,owner,encrypted.substring(pos+1)),StandardCharsets.UTF_8);
        }catch(Exception invalid){throw new Locked();}
    }
    static synchronized void forget(String owner){
        cache.remove(owner);
        try{storage().deleteEntry(PREFIX+owner);}catch(Exception unavailable){throw new Locked();}
    }
    static synchronized void forgetAll(){
        cache.clear();
        try{
            KeyStore store=storage();
            for(Enumeration<String> e=store.aliases();e.hasMoreElements();){
                String alias=e.nextElement();
                if(alias.startsWith(PREFIX))store.deleteEntry(alias);
            }
        }catch(Exception unavailable){
            if(testStore!=null)throw new Locked();
            // The provider database can still be removed on devices without a keystore.
        }
    }
}
