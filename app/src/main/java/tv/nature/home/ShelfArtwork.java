package tv.nature.home;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/** UI-owned cache for the current shelf binding. Never recycle a bitmap held by an ImageView. */
final class ShelfArtwork {
    private final LruCache<Object,Bitmap> images=new LruCache<Object,Bitmap>(4*1024*1024) {
        @Override protected int sizeOf(Object key,Bitmap image) {
            return image.getAllocationByteCount();
        }
    };
    private int epoch;

    Bitmap get(Object key) {return images.get(key);}
    int epoch() {return epoch;}
    void put(int request,Object key,Bitmap image) {
        if(request==epoch && image.getAllocationByteCount()<=images.maxSize()) images.put(key,image);
    }
    void clear() {
        epoch++;
        images.evictAll();
    }

    // Keep the original byte limit for chunked responses. Decode the same buffer twice
    // (bounds and pixels) instead of copying the compressed body into a second array.
    static Bitmap decode(MediaResponse response,int limit,int maxWidth,int maxHeight,
                         int width,int height,boolean fitPortrait) throws IOException {
        InputStream input=response.stream;
        if(response.status!=200 || response.length>limit || input==null) return null;
        byte[] data=new byte[response.length>0?(int)response.length:Math.min(16384,limit)];
        int used=0;
        while(true) {
            if(Thread.currentThread().isInterrupted()) return null;
            if(used==data.length) {
                if(response.length>=0 || used==limit) {
                    if(input.read()!=-1) return null;
                    break;
                }
                data=Arrays.copyOf(data,Math.min(limit,used*2));
            }
            int n=input.read(data,used,data.length-used);
            if(n<0) break;
            if(n==0) return null;
            used+=n;
        }
        if(used==0 || response.length>=0 && used!=response.length) return null;
        BitmapFactory.Options size=new BitmapFactory.Options();
        size.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(data,0,used,size);
        int w=size.outWidth,h=size.outHeight;
        if(w<=0 || h<=0 || w>maxWidth || h>maxHeight) return null;
        // Match the card's crop, but bound extreme aspect ratios and fit Emby posters.
        float sx=(float)width/w,sy=(float)height/h;
        float scale=fitPortrait && w<h ? Math.min(sx,sy) : Math.min(Math.max(sx,sy),2*Math.min(sx,sy));
        size.inSampleSize=1;
        while(scale*size.inSampleSize<=.5f) size.inSampleSize*=2;
        size.inJustDecodeBounds=false;
        Bitmap sampled=BitmapFactory.decodeByteArray(data,0,used,size);
        if(sampled==null || scale*size.inSampleSize>=.9f) return sampled;
        Bitmap result=Bitmap.createScaledBitmap(sampled,Math.max(1,Math.round(w*scale)),
                Math.max(1,Math.round(h*scale)),true);
        if(result!=sampled) sampled.recycle();
        return result;
    }
}
