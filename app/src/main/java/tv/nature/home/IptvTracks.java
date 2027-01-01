package tv.nature.home;

import android.content.Context;
import android.graphics.Color;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** One instance per expandable player. A listener and all menu actions belong to one stream. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class IptvTracks {
    static final class Item {
        final String label,name;
        final int section;
        final boolean checked,playing;
        final Runnable action;

        Item(Context context,int section,String name,boolean checked,boolean playing,Runnable action) {
            this.section=section;
            this.name=name;
            this.checked=checked;
            this.playing=playing;
            this.action=action;
            label=context.getString(section)+" · "+name+(checked?"  ✓":playing?"  ▶":"");
        }
    }

    private final TextView captions;
    private final ImageView picture;
    private final int width,height;
    private boolean full;
    private Player player;
    private Player.Listener listener;

    IptvTracks(FrameLayout video,int width,int height) {
        this.width=width;
        this.height=height;
        Context c=video.getContext();
        captions=new TextView(c);
        captions.setTextColor(Color.WHITE);
        captions.setTextSize(TypedValue.COMPLEX_UNIT_PX,PhoneLayout.portrait(c)?width*.044f:height*.048f);
        captions.setShadowLayer(3,1,1,Color.BLACK);
        captions.setBackgroundColor(0xb807111e);
        captions.setGravity(Gravity.CENTER);
        captions.setMaxWidth(width*85/100);
        captions.setMaxLines(4);
        captions.setEllipsize(TextUtils.TruncateAt.END);
        captions.setPadding(width/90,0,width/90,0);
        picture=new ImageView(c);
        picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
        video.addView(picture);
        video.addView(captions);
        layout(false,false);
    }

    void layout(boolean full,boolean info) {
        this.full=full;
        int bottom=info?Math.max(height/12,width*14/100):height/12;
        int gravity=Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL;
        FrameLayout.LayoutParams text=new FrameLayout.LayoutParams(-2,-2,gravity);
        FrameLayout.LayoutParams image=new FrameLayout.LayoutParams(width*85/100,height/5,gravity);
        text.bottomMargin=image.bottomMargin=bottom;
        captions.setLayoutParams(text);
        picture.setLayoutParams(image);
        visibility();
    }

    private void visibility() {
        captions.setVisibility(full && captions.length()>0?View.VISIBLE:View.GONE);
        picture.setVisibility(full && picture.getDrawable()!=null?View.VISIBLE:View.GONE);
    }

    private void clear() {
        captions.setText("");
        picture.setImageDrawable(null);
        visibility();
    }

    void detach() {
        if(player!=null) player.removeListener(listener);
        player=null;
        listener=null;
        clear();
    }

    void attach(Player next) {
        detach();
        player=next;
        // IptvPanel reuses its decoder. TrackGroup equality can survive a source change.
        if(canSelect()) player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO).clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT,true).build());
        listener=new Player.Listener() {
            @Override public void onCues(CueGroup group) {
                if(listener!=this || player.getTrackSelectionParameters().disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) return;
                StringBuilder text=new StringBuilder();
                android.graphics.Bitmap image=null;
                for(Cue cue:group.cues) {
                    if(!TextUtils.isEmpty(cue.text)) {
                        if(text.length()>0) text.append('\n');
                        text.append(cue.text,0,Math.min(1024,cue.text.length()));
                    } else if(cue.bitmap!=null) image=cue.bitmap;
                    if(text.length()>=1024) break;
                }
                captions.setText(text.toString());
                if(text.length()==0 && image!=null) picture.setImageBitmap(image);
                else picture.setImageDrawable(null);
                visibility();
            }

            @Override public void onTracksChanged(Tracks tracks) {
                if(listener!=this || tracks.getGroups().isEmpty()) return;
                TrackSelectionParameters current=player.getTrackSelectionParameters();
                TrackSelectionParameters.Builder reset=null;
                for(TrackSelectionOverride choice:current.overrides.values()) {
                    int type=choice.mediaTrackGroup.type;
                    if((type==C.TRACK_TYPE_AUDIO || type==C.TRACK_TYPE_TEXT) &&
                            !choice.trackIndices.isEmpty() && !supported(tracks,choice.mediaTrackGroup,choice.trackIndices.get(0))) {
                        if(reset==null) reset=current.buildUpon();
                        reset.clearOverridesOfType(type);
                        if(type==C.TRACK_TYPE_TEXT) {
                            clear();
                            reset.setTrackTypeDisabled(type,true);
                        }
                    }
                }
                if(reset!=null && canSelect()) player.setTrackSelectionParameters(reset.build());
            }
        };
        player.addListener(listener);
    }

    private boolean canSelect() {
        return player!=null && player.isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS);
    }

    boolean available() {
        return full && canSelect() && (count(C.TRACK_TYPE_TEXT)>0 || count(C.TRACK_TYPE_AUDIO)>1);
    }

    private int count(int type) {
        int n=0;
        for(Tracks.Group group:player.getCurrentTracks().getGroups()) if(group.getType()==type)
            for(int i=0;i<group.length;i++) if(group.isTrackSupported(i)) n++;
        return n;
    }

    List<Item> items() {
        List<Item> rows=new ArrayList<>();
        if(!available()) return rows;
        if(count(C.TRACK_TYPE_AUDIO)>1) append(rows,C.TRACK_TYPE_AUDIO);
        if(count(C.TRACK_TYPE_TEXT)>0) append(rows,C.TRACK_TYPE_TEXT);
        return rows;
    }

    private void append(List<Item> rows,int type) {
        Context c=captions.getContext();
        boolean audio=type==C.TRACK_TYPE_AUDIO;
        Player.Listener owner=listener;
        int section=audio?R.string.ui_sound:R.string.iptv_subtitles;
        TrackSelectionParameters parameters=player.getTrackSelectionParameters();
        boolean manual=false;
        for(TrackGroup group:parameters.overrides.keySet()) if(group.type==type) manual=true;
        boolean off=parameters.disabledTrackTypes.contains(type);
        String label=c.getString(audio?R.string.iptv_tracks_auto:R.string.iptv_subtitles_off);
        rows.add(new Item(c,section,label,audio?!manual:off,false,()->select(owner,type,null,0)));
        Locale locale=c.getResources().getConfiguration().getLocales().get(0);
        int index=0;
        for(Tracks.Group group:player.getCurrentTracks().getGroups()) {
            if(group.getType()!=type) continue;
            for(int i=0;i<group.length;i++) {
                if(!group.isTrackSupported(i)) continue;
                int track=i;
                String name=describe(group.getTrackFormat(i),locale,++index);
                boolean current=!off && group.isTrackSelected(i);
                rows.add(new Item(c,section,name,current && manual,current && !manual,
                        ()->select(owner,type,group.getMediaTrackGroup(),track)));
            }
        }
    }

    private static String describe(Format format,Locale locale,int number) {
        String tag=format.language;
        String language=TextUtils.isEmpty(tag) || "und".equals(tag)?"":Locale.forLanguageTag(tag).getDisplayName(locale);
        String name=format.label==null?"":format.label.trim();
        if(!name.isEmpty() && !name.equalsIgnoreCase(language)) language+=language.isEmpty()?name:" · "+name;
        return number+(language.isEmpty()?"":"  "+language);
    }

    private static boolean supported(Tracks tracks,TrackGroup target,int index) {
        for(Tracks.Group group:tracks.getGroups())
            if(group.getMediaTrackGroup().equals(target)) return group.isTrackSupported(index);
        return false;
    }

    private void select(Player.Listener owner,int type,TrackGroup group,int index) {
        if(!full || owner!=listener || !canSelect() ||
                group!=null && !supported(player.getCurrentTracks(),group,index)) return;
        TrackSelectionParameters.Builder next=player.getTrackSelectionParameters().buildUpon()
                .clearOverridesOfType(type).setTrackTypeDisabled(type,type==C.TRACK_TYPE_TEXT && group==null);
        if(group!=null) next.setOverrideForType(new TrackSelectionOverride(group,index));
        if(type==C.TRACK_TYPE_TEXT) clear();
        player.setTrackSelectionParameters(next.build());
    }
}
