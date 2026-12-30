package tv.nature.home;

import android.content.Context;
import android.content.ComponentCallbacks2;
import android.content.SharedPreferences;
import android.widget.Toast;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;

/** Occupies the existing space above the apps without moving the dock. */
final class ResumeShelf extends FrameLayout {
    private static final long PREVIEW_FADE_MS=125L;
    private static final int[] DEMO_ART = {R.drawable.weather_cloud_day, R.drawable.weather_rain_night,
            R.drawable.weather_snow, R.drawable.ocean_sunset};
    private final ExecutorService worker = IdleWorkers.pool(1);
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable openClient;
    private List<WatchNext.Item> items = Collections.emptyList();
    private SharedPreferences watch;
    private final ExecutorService images = IdleWorkers.pool(2);
    private final ShelfArtwork artwork=new ShelfArtwork();
    private String profile;
    private EmbyServer server;
    private boolean loading;
    private int selection;
    private volatile int generation;
    private volatile int artEpoch;
    private volatile int focusEpoch;
    private HomeTile owner;
    private LinearLayout contextRow;
    private TextView hint;
    private Runnable delayed;
    private final java.util.Map<String,List<WatchNext.Item>> cached=new java.util.HashMap<>();
    private View caller;
    private View selectedCard;
    private java.util.concurrent.Future<?> pending;
    private int playbackRequest;
    private Runnable resetLabel;

    void trimMemory(int level) {
        if(level<ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) return;
        artwork.clear();
        cached.clear();
    }

    void cancelResume() {
        playbackRequest++;
        if (pending!=null) pending.cancel(true);
        pending=null;
        if (resetLabel!=null) resetLabel.run();
        resetLabel=null;
    }

    private void playMovie(WatchNext.Item item,View tile,TextView subtitle,Runnable manual) {
        if (pending!=null) return;
        final int request=++playbackRequest;
        final int shelf=generation;
        CharSequence original=subtitle.getText();
        resetLabel=()->subtitle.setText(original);
        subtitle.setText(UiLanguage.text(R.string.ui_checking_torrserver,"Проверяем TorrServer…"));
        Context app=getContext().getApplicationContext();
        pending=worker.submit(()->{
            android.content.Intent player=TorrResume.resolve(app,item);
            ui.post(()->{
                if (request!=playbackRequest) return;
                cancelResume();
                if (generation!=shelf || !tile.isShown() || !tile.hasFocus() || !tile.hasWindowFocus()
                        || !WatchNext.granted(app)) return;
                if (player!=null) try {
                    dispatch(player);
                    return;
                } catch (RuntimeException unavailable) { }
                Toast.makeText(app,UiLanguage.text(R.string.ui_direct_launch_unavailable_opening_lampa,"Прямой запуск недоступен. Открываем Lampa"),Toast.LENGTH_SHORT).show();
                manual.run();
            });
        });
    }

    ResumeShelf(Context context, Runnable openClient) {
        super(context);
        this.openClient = openClient;
        setClipChildren(false);
        setClipToPadding(false);
    }

    void bindWatch(SharedPreferences preferences) {
        bind(WatchNext.granted(getContext()) ? "watch" : null,null,preferences);
    }

    void bind(String next, EmbyResume.Source source) { bind(next,source,null); }

    private void bind(String next, EmbyResume.Source source, SharedPreferences preferences) {
        clearPreview(false);
        cached.clear();
        watch=preferences;
        boolean same = next != null && next.equals(profile);
        if (same && watch==null && !(source instanceof EmbyServer) && !items.isEmpty()) return;
        artwork.clear();
        if (!same) {
            dismiss();
            items = Collections.emptyList();
            selection = 0;
        }
        profile = next;
        server = source instanceof EmbyServer ? (EmbyServer)source : null;
        int request = ++generation;
        loading = false;
        if (next == null || (source == null && preferences==null)) return;
        loading = true;
        worker.execute(() -> {
            if (request!=generation) return;
            List<WatchNext.Item> loaded = new java.util.ArrayList<>();
            if (preferences!=null) {
                loaded.addAll(WatchNext.read(getContext(),preferences));
                loaded.addAll(LampaChannels.read(getContext(),preferences));
            }
            else for (EmbyResume video : EmbyResume.read(source,next)) loaded.add(new WatchNext.Item(video));
            ui.post(() -> {
                if (generation != request) return;
                loading = false;
                String chosen = items.isEmpty() ? "" : items.get(selection).id;
                View previous = caller;
                boolean visible = getVisibility()==VISIBLE;
                // Refresh the general list without replacing a focused app row on return from playback.
                boolean keepContext=owner!=null && previous!=null && previous.isAttachedToWindow()
                        && preferences!=null && preferences.getBoolean(ContextShelf.ENABLED,true)
                        && WatchNext.included(preferences,(String)owner.getTag());
                if (previous != null && !keepContext) dismiss();
                items = loaded;
                selection = 0;
                for (int i=0;i<items.size();i++) if (items.get(i).id.equals(chosen)) selection=i;
                if (keepContext) hint.setText(items.isEmpty() ? UiLanguage.text(R.string.ui_apps_160,"↓  К приложениям") : UiLanguage.text(R.string.ui_main_shelf,"↑  Общая полка"));
                else if (previous!=null && visible && previous.isAttachedToWindow() && !items.isEmpty()) show(previous);
            });
        });
    }

    void destroy() {
        focusEpoch++;
        artEpoch++;
        cached.clear();
        artwork.clear();
        cancelResume();
        generation++;
        worker.shutdownNow();
        images.shutdownNow();
        ui.removeCallbacksAndMessages(null);
        removeAllViews();
        caller = null;
        selectedCard = null;
        items = Collections.emptyList();
    }

    boolean isOpen() { return caller != null; }

    private Runnable above;
    private boolean live;
    void liveAvailable(boolean available){live=available;}
    private String aboveLabel(){
        return live?"↑  IPTV":UiLanguage.text(R.string.ui_control_center_163,"↑  Центр управления");
    }
    void onTop(Runnable action) { above=action; }
    boolean hasContent(View tile) {
        return owner==tile || !items.isEmpty();
    }

    void dwell(HomeTile tile) {
        if (isOpen() || tile==owner) return;
        clearPreview(true);
        if (watch==null || !watch.getBoolean(ContextShelf.ENABLED,true)
                || !(tile.getTag() instanceof String)) return;
        String pkg=(String)tile.getTag();
        if (!WatchNext.included(watch,pkg)) return;
        int token=focusEpoch;
        delayed=()->loadPreview(tile,pkg,token);
        ui.postDelayed(delayed,1500);
    }

    private boolean current(HomeTile tile,int token) {
        return token==focusEpoch && !isOpen() && tile.isFocused() && tile.isShown()
                && watch!=null && WatchNext.granted(getContext());
    }

    private void loadPreview(HomeTile tile,String pkg,int token) {
        if (!current(tile,token)) return;
        if (loading) {
            ui.postDelayed(delayed,100);
            return;
        }
        delayed=null;
        if (cached.containsKey(pkg)) {
            preview(tile,cached.get(pkg));
            return;
        }
        SharedPreferences prefs=watch;
        List<WatchNext.Item> snapshot=items;
        worker.execute(()->{
            if (token!=focusEpoch) return;
            List<WatchNext.Item> result=ContextShelf.read(getContext(),prefs,pkg,snapshot);
            ui.post(()->{
                if (!current(tile,token)) return;
                cached.put(pkg,result);
                preview(tile,result);
            });
        });
    }

    private void preview(HomeTile tile,List<WatchNext.Item> row) {
        if (row.isEmpty()) return;
        owner=tile;
        render(row,0);
    }

    void holdPreview() {
        focusEpoch++;
        if (delayed!=null) ui.removeCallbacks(delayed);
        delayed=null;
        if (owner!=null && !isOpen()) artEpoch++;
    }

    // Keep the spacer measured while another activity owns the screen.
    // The next bind (or a new focus) discards the old preview.
    void suspendPreview() {
        holdPreview();
        if (owner==null || isOpen()) return;
        View panel=getChildAt(getChildCount()-1);
        panel.animate().cancel();
        panel.setVisibility(INVISIBLE);
    }

    boolean clearPreview(boolean animate) {
        holdPreview();
        if (owner==null || isOpen()) return false;
        owner=null;
        contextRow=null;
        hint=null;
        View panel=getChildAt(getChildCount()-1);
        panel.animate().cancel();
        if (animate && android.animation.ValueAnimator.areAnimatorsEnabled())
            panel.animate().alpha(0f).translationY(dp(6)).setDuration(PREVIEW_FADE_MS)
                    .withEndAction(()->{
                        // The preview occupies a fixed spacer. Keep its now transparent
                        // view out of input and defer the layout pass past the focus zoom.
                        panel.setVisibility(INVISIBLE);
                        ui.postDelayed(()->{
                            if (panel.getParent()==this) removeView(panel);
                        },TvMotion.FOCUS_MS-PREVIEW_FADE_MS+48L);
                    }).start();
        else removeView(panel);
        return true;
    }

    private void dispatch(android.content.Intent intent) {
        ExitContext.begin("launch");
        boolean sent=false;
        try {
            getContext().startActivity(intent);
            sent=true;
        } finally {ExitContext.sent("launch",sent);}
    }

    void restoreFocus() {
        if (selectedCard != null && !hasFocus()) selectedCard.requestFocusFromTouch();
    }

    boolean dismiss() {
        cancelResume();
        if (caller == null) return clearPreview(false);
        artEpoch++;
        owner=null;
        contextRow=null;
        hint=null;
        generation++;
        loading=false;
        View previous = caller;
        caller = null;
        ExitContext.screen("home");
        selectedCard = null;
        removeAllViews();
        previous.requestFocusFromTouch();
        return true;
    }

    boolean show(View previous) {
        if (watch!=null && !WatchNext.granted(getContext())) {
            Toast.makeText(getContext(),UiLanguage.text(R.string.ui_allow_tv_listings_access_in,"Разрешите доступ к телепрограмме в настройках полки"),Toast.LENGTH_SHORT).show();
            return true;
        }
        if (caller!=null) return false;
        if (owner!=null && previous==owner) {
            caller=previous;
            ExitContext.screen("resume");
            // Focused cards can grow beyond the bounds of the preview texture.
            ((View)contextRow.getParent()).setLayerType(LAYER_TYPE_NONE,null);
            contextRow.setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
            hint.setText(items.isEmpty() ? aboveLabel() : UiLanguage.text(R.string.ui_main_shelf,"↑  Общая полка"));
            if (!contextRow.getChildAt(0).requestFocusFromTouch()) dismiss();
            return true;
        }
        if (watch!=null && (loading || items.isEmpty())) {
            Toast.makeText(getContext(),loading ? UiLanguage.text(R.string.ui_updating_list,"Обновляем список…") : UiLanguage.text(R.string.ui_no_items_for_this_period,"Нет записей за выбранный период"),
                    Toast.LENGTH_SHORT).show();
            if (!loading) bindWatch(watch);
            return true;
        }
        if (loading && server!=null) {
            android.widget.Toast.makeText(getContext(),UiLanguage.text(R.string.ui_loading_emby,"Получаем список Emby…"),android.widget.Toast.LENGTH_SHORT).show();
            return true;
        }
        if (items.isEmpty() && server!=null && profile!=null) {
            android.widget.Toast.makeText(getContext(),UiLanguage.text(R.string.ui_no_items_or_emby_unavailable,"Нет записей или сервер Emby недоступен"),
                    android.widget.Toast.LENGTH_SHORT).show();
            bind(profile,server);
            return true;
        }
        if (items.isEmpty()) return false;
        clearPreview(false);
        caller = previous;
        ExitContext.screen("resume");
        return render(items,selection);
    }

    private boolean render(List<WatchNext.Item> entries,int selected) {
        boolean contextual=owner!=null;
        setVisibility(VISIBLE);
        int request = ++artEpoch;
        LinearLayout panel = new LinearLayout(getContext());
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClipChildren(false);
        panel.setClipToPadding(false);
        panel.setPadding(dp(6),0,dp(6),dp(15));
        addView(panel,new LayoutParams(-1,-2,Gravity.BOTTOM));
        LinearLayout header = new LinearLayout(getContext());
        header.setGravity(Gravity.CENTER_VERTICAL);
        String section=entries.get(selected).section;
        int start=selected,limit=contextual ? entries.size() : selected+1;
        while(start>0 && TextUtils.equals(entries.get(start-1).section,section)) start--;
        while(limit<entries.size() && TextUtils.equals(entries.get(limit).section,section)) limit++;
        String title=contextual ? entries.get(0).source : section==null ? UiLanguage.text(R.string.ui_continue_watching,"Продолжить просмотр") : section;
        header.addView(label(title,20,true),
                new LinearLayout.LayoutParams(0,-2,1));
        int first=start+(selected-start)/4*4;
        int end=Math.min(first+4,limit);
        int nextSection=limit==entries.size() ? 0 : limit;
        String page=limit-start>4 ? (first-start+1)+"–"+(end-start)+(" " + UiLanguage.text(R.string.ui_of,"из") + " ")+(limit-start) : "";
        if (nextSection==0 && above!=null) {
            page=aboveLabel()+(page.isEmpty()?"":"     "+page);
        } else if (limit-start<entries.size()) {
            String next=entries.get(nextSection).section;
            page="↑  "+(next==null ? UiLanguage.text(R.string.ui_continue_watching,"Продолжить просмотр") : next)+(page.isEmpty()?"":"     "+page);
        }
        if (contextual) {
            hint=label(UiLanguage.text(R.string.ui_select,"↑  Выбрать"),14,false);
            header.addView(hint);
        } else header.addView(label(watch!=null ? page : server==null ? UiLanguage.text(R.string.ui_emby_demo,"Emby  ·  Демо") : "Emby",14,false));
        panel.addView(header,-1,dp(38));
        LinearLayout row = new LinearLayout(getContext());
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(row,-1,dp(123));
        if (contextual) {
            contextRow=row;
            row.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        }
        boolean hasProgress=false;
        for (int i=first; i<end; i++) {
            if (entries.get(i).percent>0) {
                hasProgress=true;
                break;
            }
        }
        for (int i=first; i<end; i++) {
            LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0,dp(111),1);
            cell.setMargins(dp(4),0,dp(4),0);
            row.addView(card(entries.get(i),i,request,first,end,nextSection,contextual,hasProgress),cell);
        }
        // Keep one-item and partial rows at the same width as a full shelf.
        row.setWeightSum(4f);
        if (contextual) {
            // Reuse the small, already composed strip during the fade out. Do not
            // build a new layer on the frame that handles the next D-pad press.
            if (isHardwareAccelerated() && getWidth()>0 && getWidth()<=2048
                    && (long)getWidth()*dp(176)<=800_000L)
                panel.setLayerType(LAYER_TYPE_HARDWARE,null);
            panel.setAlpha(0f);
            panel.setTranslationY(dp(8));
            panel.animate().alpha(1f).translationY(0).setDuration(210).start();
            return true;
        }
        if (!row.getChildAt(selected-first).requestFocus()) {
            dismiss();
            return false;
        }
        return true;
    }

    private FrameLayout card(WatchNext.Item item, int index, int request,int first,int end,int nextSection,boolean contextual,boolean hasProgress) {
        FrameLayout tile = new FrameLayout(getContext());
        tile.setFocusable(true);
        tile.setFocusableInTouchMode(true);
        tile.setDefaultFocusHighlightEnabled(false);
        tile.setClickable(true);
        String left=item.percent>0 ? item.minutesLeft+(" " + UiLanguage.text(R.string.ui_min,"мин")) : "";
        tile.setContentDescription(item.name + (left.isEmpty() ? "" : (UiLanguage.text(R.string.ui_remaining,", осталось") + " ")+left) + (UiLanguage.text(R.string.ui_open,". Открыть") + " ")+item.source);
        GradientDrawable edge = new GradientDrawable();
        int line = dp(2);
        int stroke = line + Math.max(1, dp(1));
        edge.setColor(Color.TRANSPARENT);
        edge.setCornerRadius(dp(10) + stroke - line / 2f);
        tile.setBackground(edge);
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF28505B,0xFF162B40,0xFF122034});
        FrameLayout scene = new TileSurface(getContext(), dp(10), fill);
        LayoutParams inset = new LayoutParams(-1,-1);
        inset.setMargins(stroke,stroke,stroke,stroke);
        tile.addView(scene,inset);
        ImageView art = new ImageView(getContext());
        scene.addView(art,new LayoutParams(-1,-1));
        EmbyServer remote = server;
        boolean system = watch!=null;
        ImageView badge = new ImageView(getContext());
        if (system) {
            badge.setScaleType(ImageView.ScaleType.FIT_CENTER);
            badge.setBackground(SoftLight.plate(getContext(),0xB307121E,6));
            badge.setVisibility(INVISIBLE);
            badge.setPadding(dp(2),dp(2),dp(2),dp(2));
            LayoutParams icon = new LayoutParams(dp(23),dp(23),Gravity.TOP|Gravity.END);
            icon.setMargins(0,dp(6),dp(6),0);
            scene.addView(badge,icon);
        }
        int epoch=artwork.epoch();
        Bitmap icon=system ? artwork.get(item.pkg) : null;
        if(icon!=null) {
            badge.setImageBitmap(icon);
            badge.setVisibility(VISIBLE);
        }
        Bitmap known=artwork.get(item.artKey);
        if(known!=null) showArtwork(art,item,known);
        else {
            art.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            art.setImageResource(R.drawable.shelf_placeholder);
        }
        if(known==null || (system && icon==null)) (system ? images : worker).execute(() -> {
            if (request != artEpoch) return;
            if (system && icon==null) try {
                int size=dp(23);
                Bitmap logo=AppIconLoader.render(getContext().getPackageManager().getApplicationIcon(item.pkg),size,size);
                ui.post(()->{
                    if(request!=artEpoch) return;
                    artwork.put(epoch,item.pkg,logo);
                    badge.setImageBitmap(logo);
                    if (logo!=null) badge.setVisibility(VISIBLE);
                });
            } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException ignored) { }
            if(known!=null || request!=artEpoch) return;
            Bitmap bitmap;
            if(system) bitmap=WatchNext.cover(getContext(),item);
            else if(remote!=null) bitmap=remote.cover(item.emby);
            else {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = 4;
                bitmap=BitmapFactory.decodeResource(getResources(),DEMO_ART[index],options);
            }
            if(bitmap==null || request!=artEpoch) return;
            bitmap.prepareToDraw();
            ui.post(() -> {
                if (request!=artEpoch) return;
                artwork.put(epoch,item.artKey,bitmap);
                showArtwork(art,item,bitmap);
            });
        });

        LinearLayout details = new LinearLayout(getContext());
        details.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                contextual ? new int[]{0x00040C17,0x08040C17,0x70040C17,0xDC040C17,0xF5040C17,0xFA040C17}
                        : new int[]{0x0007121E,0x1207121E,0x97050E19,0xE7050E19,0xF5050E19}));
        // Align captions only within the visible page, including cards with no known position.
        int barHeight=dp(3),barGap=dp(7);
        int reserve=hasProgress && item.percent<=0 ? barHeight+barGap : 0;
        details.setPadding(dp(11),dp(8),dp(11),dp(10)+reserve);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setGravity(Gravity.BOTTOM);
        details.addView(label(item.name,16,true));
        String info=contextual ? item.section==null ? left.isEmpty() ? UiLanguage.text(R.string.ui_continue_watching,"Продолжить просмотр") : (UiLanguage.text(R.string.ui_remaining_174,"Осталось") + " ")+left
                : item.section.replace("Lampa · ","")
                : system ? item.source+(left.isEmpty() ? "" : ("  " + UiLanguage.text(R.string.ui_left,"·  осталось") + " ")+left) : (UiLanguage.text(R.string.ui_remaining_174,"Осталось") + " ")+left;
        TextView subtitle = label(info,12,false);
        details.addView(subtitle);
        if (item.percent>0) {
            LinearLayout track = new LinearLayout(getContext());
            track.setBackground(SoftLight.plate(getContext(),0x55D4E1F0,2));
            track.setWeightSum(100);
            View progress = new View(getContext());
            progress.setBackground(SoftLight.plate(getContext(),SoftLight.MINT,2));
            track.addView(progress,new LinearLayout.LayoutParams(0,-1,item.percent));
            LinearLayout.LayoutParams bar = new LinearLayout.LayoutParams(-1,barHeight);
            bar.topMargin=barGap;
            details.addView(track,bar);
        }
        scene.addView(details,new LayoutParams(-1,-1));
        Runnable manual=()->{
            if (system) {
                try {
                    if (WatchNext.granted(getContext()) && WatchNext.resolves(getContext(),item.open)) {
                        dispatch(item.open);
                        return;
                    }
                } catch (RuntimeException unavailable) { }
                Toast.makeText(getContext(),UiLanguage.text(R.string.ui_cannot_open,"Не удалось открыть «")+item.source+"»",Toast.LENGTH_SHORT).show();
                return;
            }
            if (remote!=null) {
                try {
                    dispatch(item.open);
                    return;
                } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
                    android.widget.Toast.makeText(getContext(),UiLanguage.text(R.string.ui_direct_launch_unavailable,"Прямое открытие недоступно"),
                            android.widget.Toast.LENGTH_SHORT).show();
                }
            }
            openClient.run();
        };
        boolean quick=system && watch.getBoolean(TorrResume.KEY,false)
                && TorrResume.configured(getContext()) && TorrResume.history(item);
        if (quick) tile.setOnLongClickListener(v->{
            cancelResume();
            manual.run();
            return true;
        });
        tile.setOnClickListener(v->{
            if (quick && WatchNext.granted(getContext())) playMovie(item,tile,subtitle,manual);
            else manual.run();
        });
        tile.setOnFocusChangeListener((v,focused) -> {
            if (!focused && selectedCard==v) cancelResume();
            if (focused) {
                if (!contextual) selection=index;
                selectedCard=v;
            }
            edge.setColor(focused ? SoftLight.INK : Color.TRANSPARENT);
            edge.setStroke(line,focused ? Color.WHITE : Color.TRANSPARENT);
            float scale=focused ? 1.035f : 1f;
            v.animate().scaleX(scale).scaleY(scale).setDuration(150).start();
            subtitle.setText(focused && !system ? left+("  " + UiLanguage.text(R.string.ui_open_emby,"·  Открыть Emby")) : info);
        });
        tile.setOnKeyListener((v,key,e) -> {
            if (key == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (e.getAction() == KeyEvent.ACTION_DOWN) dismiss();
                return true;
            }
            if (key==KeyEvent.KEYCODE_DPAD_UP && above!=null && (contextual ? items.isEmpty() : nextSection==0)) {
                if (e.getAction()==KeyEvent.ACTION_DOWN && e.getRepeatCount()==0) above.run();
                return true;
            }
            int next=key==KeyEvent.KEYCODE_DPAD_LEFT ? index-1 : key==KeyEvent.KEYCODE_DPAD_RIGHT ? index+1 : index;
            if (contextual) {
                if (key==KeyEvent.KEYCODE_DPAD_UP) {
                    if (e.getAction()==KeyEvent.ACTION_DOWN && e.getRepeatCount()==0 && !items.isEmpty()) {
                        View previous=caller;
                        dismiss();
                        show(previous);
                    }
                    return true;
                }
                return next<first || next>=end;
            }
            if (key==KeyEvent.KEYCODE_DPAD_UP) {
                if (e.getRepeatCount()!=0 || TextUtils.equals(items.get(nextSection).section,item.section)) return true;
                next=nextSection;
            } else if (next!=index && (next<0 || next>=items.size()
                    || !TextUtils.equals(items.get(next).section,item.section))) return true;
            if (next<first || next>=end) {
                if (e.getAction()==KeyEvent.ACTION_DOWN && caller!=null) {
                    View previous=caller;
                    dismiss();
                    selection=next;
                    show(previous);
                }
                return true;
            }
            return key == KeyEvent.KEYCODE_DPAD_UP
                    || (key == KeyEvent.KEYCODE_DPAD_LEFT && index==0)
                    || (key == KeyEvent.KEYCODE_DPAD_RIGHT && index==items.size()-1);
        });
        return tile;
    }

    private void showArtwork(ImageView art,WatchNext.Item item,Bitmap bitmap) {
        if (WatchNext.embyDrawable(item.pkg,item.image)) {
            art.setScaleType(ImageView.ScaleType.FIT_CENTER);
            art.setPadding(dp(6),dp(6),dp(6),dp(51));
        } else if (EmbyResume.CLIENT.equals(item.pkg) && bitmap.getWidth()<bitmap.getHeight())
            art.setScaleType(ImageView.ScaleType.FIT_CENTER);
        else art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setImageBitmap(bitmap);
    }

    private TextView label(String text,int size,boolean bold) {
        TextView label = new TextView(getContext());
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(bold ? SoftLight.TEXT : SoftLight.SOFT);
        label.setShadowLayer(dp(4),0,dp(1),Color.BLACK);
        SoftLight.type(label,bold ? 650 : 500);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        return label;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
