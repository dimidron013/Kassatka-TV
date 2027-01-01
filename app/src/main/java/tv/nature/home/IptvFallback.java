package tv.nature.home;

import android.content.Context;
import android.os.SystemClock;
import android.util.LruCache;
import java.util.function.ToIntFunction;

/** Keep the playlist and EPG identity intact. Route hints only live in this process. */
final class IptvFallback {
    private static final String PREF="automatic_fallback";
    private static final long VALID_MS=5*60_000L;
    private static final int MIN_ADVANTAGE=10;
    private static final LruCache<String,Hint> recent=new LruCache<>(256);

    private static final class Hint {
        final int source;
        final long revision,expires;
        Hint(int source,long revision) {
            this.source=source;
            this.revision=revision;
            expires=SystemClock.elapsedRealtime()+VALID_MS;
        }
    }

    private final IptvStore.Channel channel;
    private final long revision=IptvStore.revision();
    private final int[] order;
    private final boolean ranked;
    private int cursor,count;

    static boolean enabled(Context context) {
        return context.getSharedPreferences("iptv",Context.MODE_PRIVATE).getBoolean(PREF,true);
    }

    static void setEnabled(Context context,boolean enabled) {
        if(!enabled) recent.evictAll();
        context.getSharedPreferences("iptv",Context.MODE_PRIVATE).edit().putBoolean(PREF,enabled).apply();
        if(!enabled)IptvAvailability.clearRemote();
    }

    IptvFallback(IptvStore.Channel channel,boolean allowBackup) {
        this(channel,allowBackup,false);
    }

    IptvFallback(IptvStore.Channel channel,boolean allowBackup,boolean useRatings) {
        this(channel,allowBackup,useRatings?IptvRatings::score:null);
    }

    IptvFallback(IptvStore.Channel channel,boolean allowBackup,ToIntFunction<String> scores) {
        this.channel=channel;
        int backups=allowBackup?channel.alternatives.size():0;
        order=new int[backups+2];
        count=backups+1;
        for(int i=0;i<count;i++) order[i]=i;
        if(backups>0 && scores!=null && !personal())
            rank(scores);
        Hint hint=recent.get(channel.id);
        boolean local=backups>0 && hint!=null && hint.revision==revision && hint.source<=backups
                && SystemClock.elapsedRealtime()<hint.expires;
        if(local) {
            for(int i=0;i<count;i++) if(order[i]==hint.source) {
                System.arraycopy(order,0,order,1,i);
                order[0]=hint.source;
                break;
            }
        }
        ranked=!local && order[0]!=0;
    }

    // Only promote comparable sources. Keep playlist order for ties and the unranked tail.
    private void rank(ToIntFunction<String> scores) {
        int primary=scores.applyAsInt(channel.url);
        if(primary<0 || primary>100-MIN_ADVANTAGE) return;
        int[] values=new int[count];
        for(int i=1;i<count;i++) {
            int score=scores.applyAsInt(channel.alternatives.get(i-1));
            if(score<primary+MIN_ADVANTAGE || score>100) continue;
            values[i]=score;
            int pos=i;
            while(pos>0 && values[order[pos-1]]<score) {
                order[pos]=order[pos-1];
                pos--;
            }
            order[pos]=i;
        }
    }

    // A local success, even on the primary, beats remote scores for a fixed five minutes.
    static void remember(IptvStore.Channel channel,int source,long revision) {
        if(revision!=IptvStore.revision() || channel.alternatives.isEmpty()) return;
        Hint hint=recent.get(channel.id);
        if(hint==null || hint.revision!=revision || hint.source!=source ||
                SystemClock.elapsedRealtime()>=hint.expires)
            recent.put(channel.id,new Hint(source,revision));
    }

    void rendered() {if(count>1) remember(channel,order[cursor],revision);}
    String url() {return isBackup()?channel.alternatives.get(order[cursor]-1):channel.url;}
    boolean isBackup() {return order[cursor]!=0;}
    boolean rankedFirst() {return ranked && cursor==0;}
    boolean hasNext() {return cursor+1<count;}
    boolean fastConnect() {return cursor==0 && !isBackup() && hasNext();}
    private boolean personal() {return channel.id.startsWith("p:") || channel.id.startsWith("hls:");}
    // A personal account may permit just one active connection. Only retry sequentially.
    String firstBackup() {return !personal() && fastConnect()?channel.alternatives.get(order[1]-1):null;}

    boolean advance(boolean timedOutBeforeFrame) {
        Hint hint=recent.get(channel.id);
        if(hint!=null && hint.revision==revision && hint.source==order[cursor]) recent.remove(channel.id);
        // A slow primary still gets its normal budget if all mirrors also fail.
        if(timedOutBeforeFrame && fastConnect()) order[count++]=0;
        if(!hasNext()) return false;
        cursor++;
        return true;
    }
}
