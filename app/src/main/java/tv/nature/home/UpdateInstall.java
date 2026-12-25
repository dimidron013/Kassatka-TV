package tv.nature.home;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.*;
import android.os.Build;
import android.os.SystemClock;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class UpdateInstall extends BroadcastReceiver {
    // SHA-256 of DER certificates, never of the APK. Only this one rotation is trusted.
    private static final String PREVIOUS_CERT="4cd3a6c6c5c91d21760f5cff08c96c85d2b54b0cd53d965357ad4271535492dc";
    private static final String RELEASE_CERT="2feb46914b58db9ffddadaeaadec754d8c921a3057670780e51446061b4a4ddc";
    static final class Failure extends IOException {
        Failure(String message) { super(message); }
    }

    interface Cancel { boolean cancelled(); }

    static void active(Cancel cancel) throws InterruptedIOException {
        if (cancel.cancelled()) throw new InterruptedIOException();
    }

    static void download(UpdateFeed.Transport transport, UpdateFeed.Release r, File dest, Cancel cancel)
            throws Exception {
        active(cancel);
        if (dest.getParentFile().getUsableSpace()<2*r.bytes+8L*1024*1024)
            throw new Failure(UiLanguage.text(R.string.ui_not_enough_space_to_download,"Не хватает места для загрузки и установки"));
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        long size=0;
        long start=SystemClock.elapsedRealtime();
        try (InputStream input=transport.open(r.url); FileOutputStream output=new FileOutputStream(dest)) {
            byte[] buf=new byte[65536];
            while (true) {
                active(cancel);
                int n=input.read(buf);
                if (n<0) break;
                if (SystemClock.elapsedRealtime()-start>300000) throw new InterruptedIOException();
                if (n==0 || size+n>r.bytes || size+n>UpdateFeed.MAX_APK)
                    throw new Failure(UiLanguage.text(R.string.ui_wrong_apk_size,"Неверный размер APK"));
                output.write(buf,0,n);
                sha.update(buf,0,n);
                size+=n;
            }
        }
        active(cancel);
        if (size!=r.bytes) throw new Failure(UiLanguage.text(R.string.ui_download_interrupted_try_again,"Загрузка прервана. Попробуйте ещё раз."));
        StringBuilder hex=new StringBuilder();
        for (byte b : sha.digest()) hex.append(String.format(Locale.ROOT,"%02x",b&255));
        if (!r.sha.contentEquals(hex)) throw new Failure(UiLanguage.text(R.string.ui_apk_checksum_mismatch,"Контрольная сумма APK не совпала"));
    }

    @SuppressWarnings("deprecation")
    static void verify(PackageInfo current, PackageInfo archive, UpdateFeed.Release r) throws Failure {
        if (current==null || archive==null || !"tv.nature.home".equals(archive.packageName)
                || !archive.packageName.equals(current.packageName))
            throw new Failure(UiLanguage.text(R.string.ui_not_a_kassatka_tv_update,"Файл не является обновлением Кассатка-ТВ"));
        long installed=Build.VERSION.SDK_INT>=28 ? current.getLongVersionCode() : current.versionCode;
        long next=Build.VERSION.SDK_INT>=28 ? archive.getLongVersionCode() : archive.versionCode;
        if (next!=r.code || next<=installed || !r.name.equals(archive.versionName)
                || r.name.equals(current.versionName))
            throw new Failure(UiLanguage.text(R.string.ui_apk_version_mismatch,"Версия APK не соответствует обновлению"));
        if (archive.applicationInfo==null || archive.applicationInfo.minSdkVersion>Build.VERSION.SDK_INT
                || (archive.splitNames!=null && archive.splitNames.length>0))
            throw new Failure(UiLanguage.text(R.string.ui_update_incompatible_with_this_tv,"Обновление несовместимо с этим ТВ"));
        Signature[] known=signers(current), offered=signers(archive);
        if (known==null || offered==null || known.length==0 || offered.length==0
                || known[0]==null || offered[0]==null)
            throw new Failure(UiLanguage.text(R.string.ui_cannot_read_app_or_apk,"Не удалось прочитать подпись приложения или APK"));
        if (known.length!=1 || offered.length!=1)
            throw new Failure(UiLanguage.text(R.string.ui_expected_one_apk_signature,"Ожидалась одна подпись APK"));
        if (!known[0].equals(offered[0]) && !trustedRotation(known[0],offered[0],archive))
            throw new Failure(UiLanguage.text(R.string.ui_apk_signature_does_not_match,"Подпись APK не совпала с установленным приложением"));
    }

    private static String certificateHash(Signature signer) throws Failure {
        try {
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(signer.toByteArray());
            StringBuilder hex=new StringBuilder(64);
            for (byte b:digest) hex.append(String.format(Locale.ROOT,"%02x",b&255));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new Failure(UiLanguage.text(R.string.ui_cannot_verify_apk_certificate,"Не удалось проверить сертификат APK"));
        }
    }

    private static boolean trustedRotation(Signature installed,Signature next,PackageInfo archive)
            throws Failure {
        if (Build.VERSION.SDK_INT<28 || !PREVIOUS_CERT.equals(certificateHash(installed))
                || !RELEASE_CERT.equals(certificateHash(next))) return false;
        // Use only Android's verified signing history, never metadata from the feed.
        SigningInfo signing=archive.signingInfo;
        if (signing==null || signing.hasMultipleSigners() || !signing.hasPastSigningCertificates())
            return false;
        Signature[] history=signing.getSigningCertificateHistory();
        return history!=null && history.length==2
                && installed.equals(history[0]) && next.equals(history[1]);
    }

    @SuppressWarnings("deprecation")
    private static Signature[] signers(PackageInfo info) {
        if (Build.VERSION.SDK_INT<28) return info.signatures;
        return info.signingInfo==null ? null : info.signingInfo.getApkContentsSigners();
    }

    @SuppressWarnings("deprecation")
    static int archiveFlags(int sdk) {
        // Android 9/10 collect archive certificates only with GET_SIGNATURES.
        // Request both on API 28+, but trust only the current signers in SigningInfo.
        return PackageManager.GET_SIGNATURES
                | (sdk>=28 ? PackageManager.GET_SIGNING_CERTIFICATES : 0);
    }

    @SuppressWarnings("deprecation")
    static void verifyArchive(Context c,File file,UpdateFeed.Release r) throws Exception {
        PackageManager pm=c.getPackageManager();
        int flags=Build.VERSION.SDK_INT>=28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        verify(pm.getPackageInfo(c.getPackageName(),flags),
                pm.getPackageArchiveInfo(file.getPath(),archiveFlags(Build.VERSION.SDK_INT)),r);
        try (ZipFile apk=new ZipFile(file)) {
            Enumeration<? extends ZipEntry> files=apk.entries();
            boolean nativeCode=false, matches=false;
            while (files.hasMoreElements()) {
                String name=files.nextElement().getName();
                if (!name.startsWith("lib/") || !name.endsWith(".so")) continue;
                nativeCode=true;
                for (String abi : Build.SUPPORTED_ABIS)
                    if (name.startsWith("lib/"+abi+"/")) matches=true;
            }
            if (nativeCode && !matches) throw new Failure(UiLanguage.text(R.string.ui_unsupported_tv_processor,"APK не поддерживает процессор этого ТВ"));
        }
    }

    static PackageInstaller installer(Context c) { return c.getPackageManager().getPackageInstaller(); }

    static void abandon(Context c,int id) {
        if (id<0) return;
        try { installer(c).abandonSession(id); } catch (RuntimeException ignored) {}
    }

    static int stage(Context c,File file,Cancel cancel) throws IOException {
        PackageInstaller pi=installer(c);
        PackageInstaller.SessionParams params=new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName());
        params.setSize(file.length());
        if (Build.VERSION.SDK_INT>=31)
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
        active(cancel);
        int id=pi.createSession(params);
        try {
            try (PackageInstaller.Session session=pi.openSession(id);
                 InputStream input=new FileInputStream(file);
                 OutputStream output=session.openWrite("base.apk",0,file.length())) {
                byte[] buf=new byte[65536];
                int n;
                while ((n=input.read(buf))!=-1) {
                    active(cancel);
                    output.write(buf,0,n);
                }
                session.fsync(output);
            }
            return id;
        } catch (IOException | RuntimeException error) {
            abandon(c,id);
            throw error;
        }
    }

    static void commit(Context c,int id,String token) throws IOException {
        Intent status=new Intent(c,UpdateInstall.class).setAction(token);
        // PackageInstaller supplies the status and the system confirmation intent.
        int flags=PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT>=31) flags|=PendingIntent.FLAG_MUTABLE;
        PendingIntent callback=PendingIntent.getBroadcast(c,id,status,flags);
        try (PackageInstaller.Session session=installer(c).openSession(id)) {
            session.commit(callback.getIntentSender());
        }
    }

    @Override public void onReceive(Context c,Intent intent) {
        Updates.get(c).onStatus(intent);
    }
}
