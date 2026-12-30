package tv.nature.home;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Build;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.EditorInfo;
import android.content.Context;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class WallpaperLibraryActivity extends LocalizedActivity {
    private static WeakReference<WallpaperLibraryActivity> current = new WeakReference<>(null);
    private static boolean windowVisible;
    private String[] builtinNames;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WallpaperLibrary library;
    private WallpaperPreviews previews;
    private boolean started;
    private int panelWidth;
    private FrameLayout root;
    private LinearLayout rows;
    private TextView subtitle;
    private File currentDirectory;
    private File sourceRoot;
    private boolean refreshBrowser;
    private boolean permissionDenied;
    private View storageRow;
    private final ExecutorService browser = Executors.newSingleThreadExecutor();
    private boolean busy;
    private int screen;
    private Runnable cancelDelete;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        builtinNames = new String[] {
                getString(R.string.ui_forest), getString(R.string.ui_mountains), getString(R.string.ui_valley),
                getString(R.string.ui_tent), getString(R.string.ui_ocean), null, getString(R.string.ui_rivendell_video)
        };
        current = new WeakReference<>(this);
        windowVisible = true;
        MainActivity.setWallpaperLibraryVisible(true);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        library = new WallpaperLibrary(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        setContentView(root);
        showLibrary();
    }

    static boolean isOpen() {
        WallpaperLibraryActivity activity = current.get();
        return windowVisible && activity != null && !activity.isFinishing();
    }

    static boolean closeForTimer() {
        WallpaperLibraryActivity activity = current.get();
        if (!isOpen()) return false;
        MainActivity.setTimerOverlayPending(true);
        activity.finish();
        return true;
    }

    @Override public void finish() {
        if (current.get() == this) {
            windowVisible = false;
            current.clear();
            MainActivity.setWallpaperLibraryVisible(false);
        }
        super.finish();
    }

    @Override protected void onDestroy() {
        if (previews!=null) previews.close();
        browser.shutdownNow();
        if (current.get() == this) {
            windowVisible = false;
            current.clear();
            MainActivity.setWallpaperLibraryVisible(false);
        }
        super.onDestroy();
    }

    @Override protected void onStart() {
        super.onStart();
        started=true;
        if (previews!=null) previews.start();
        windowVisible = true;
        MainActivity.setWallpaperLibraryVisible(true);
    }

    @Override protected void onPause() {
        refreshBrowser = Build.VERSION.SDK_INT >= 34 && (screen == 1 || screen == 2);
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        // Android can replace the selected set while all permission bits stay unchanged.
        if (refreshBrowser && !busy) {
            refreshBrowser = false;
            WallpaperFiles.Access access = new WallpaperFiles.Access(this);
            permissionDenied = !access.granted() && (permissionDenied || screen == 2);
            if (screen == 2 && access.granted()) browseSource(access);
            else if (screen == 1 || screen == 2) showSources();
        }
    }

    @Override protected void onStop() {
        windowVisible = false;
        MainActivity.setWallpaperLibraryVisible(false);
        started=false;
        if (previews!=null) previews.stop();
        super.onStop();
    }

    private int previousScreen=-1;
    private int libraryFocus;
    private void frame(String title, String description) {
        cancelDelete=null;
        if (previousScreen==0 && screen!=0 && rows!=null) {
            libraryFocus=Math.max(0,rows.indexOfChild(rows.getFocusedChild()));
        }
        boolean entering=previousScreen>=0 && previousScreen!=screen;
        boolean returning=screen==0 || screen==1 && previousScreen==2 || screen==3 && previousScreen==4;
        previousScreen=screen;
        root.removeAllViews();
        if (previews!=null) {
            if (screen==3 || screen==4 || screen==6) previews.reattach(root);
            else {
                previews.close();
                previews=null;
            }
        }
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(22), dp(22), dp(22), dp(22));
        panelWidth=510;
        int available=getResources().getConfiguration().screenWidthDp;
        if (available>=640 && (screen==0 || previews!=null)) panelWidth=Math.min(510,available*53/100);
        FrameLayout.LayoutParams box = new FrameLayout.LayoutParams(dp(panelWidth), -1, Gravity.START | Gravity.TOP);
        box.leftMargin = dp(30);
        box.topMargin = dp(24);
        box.bottomMargin = dp(24);
        SoftLight.menu(root,panel,box);
        TextView heading = label(title, 27, SoftLight.TEXT);
        SoftLight.type(heading,700);
        if (screen==4) ServiceUi.icon(heading,R.drawable.service_warning,SoftLight.GOLD,25);
        panel.addView(heading);
        subtitle = label(description, 14, SoftLight.SOFT);
        LinearLayout.LayoutParams sub = new LinearLayout.LayoutParams(-1, -2);
        sub.topMargin = dp(3);
        sub.bottomMargin = dp(14);
        panel.addView(subtitle, sub);
        ScrollView scroll = new MenuScrollView(this);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(true);
        SoftLight.scrollGap(scroll);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        if (screen==4) TvMotion.pop(scroll);
        else if (entering) TvMotion.slide(scroll,returning);
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setClipChildren(false);
        rows.setClipToPadding(false);
        rows.setPadding(dp(5), dp(5), dp(5), dp(5));
        scroll.addView(rows);
    }

    private void showLibrary() {
        screen = 0;
        library.reload();
        int selected = library.validIndex(getSharedPreferences("MainActivity", MODE_PRIVATE)
                .getInt("wallpaper_index", library.fallbackIndex()));
        frame(UiLanguage.text(R.string.ui_wallpapers,"Обои"), UiLanguage.text(R.string.ui_adjust_ok_select,"← →  Изменить значение   ·   OK  Выбрать"));
        SceneCatalog.Scene scene=new SceneStore(this).forRole(SceneStore.HOME);
        builtinNames[library.fallbackIndex()]=scene==null?getString(R.string.ui_rivendell_photo):scene.displayTitle()+" "+getString(R.string.ui_video);
        boolean weather=getSharedPreferences("MainActivity",MODE_PRIVATE).getBoolean("auto_weather_wallpaper",false);
        previews=new WallpaperPreviews(root,scene,weather?-1:selected,30+panelWidth);
        previews.watch((ScrollView)rows.getParent());
        addRow(UiLanguage.text(R.string.ui_next_wallpaper,"Следующий фон"), "→", () -> {
            int next = library.nextVisible(selected);
            if (next == selected && !getSharedPreferences("MainActivity", MODE_PRIVATE)
                    .getBoolean("auto_weather_wallpaper", false)) {
                subtitle.setText(UiLanguage.text(R.string.ui_only_one_wallpaper_add_more,"Доступен один фон. Добавьте обои или верните скрытые."));
                return;
            }
            saveSelection(next);
            showLibrary();
        });
        addOption(UiLanguage.text(R.string.ui_dimming,"Затемнение"), WallpaperOptions.DIM);
        addOption(UiLanguage.text(R.string.ui_wallpaper_rotation,"Смена обоев"), WallpaperOptions.MINUTES);
        storageRow = addRow(getString(R.string.ui_add_from_storage_or_usb), "+", this::showSources);
        addRow(UiLanguage.text(R.string.ui_add_via_https,"Добавить по ссылке HTTPS"), "+", this::showUrl);
        addHeading(UiLanguage.text(R.string.ui_built_in,"ВСТРОЕННЫЕ"));
        for (int i = 0; i < WallpaperLibrary.BUILTIN_COUNT; i++) {
            final int index = i;
            if (library.isBuiltinVisible(i))
                previews.bind(addRow(builtinNames[i], "", () -> showBuiltin(index),true),i,null,selected);
        }
        List<WallpaperLibrary.Entry> entries = library.list();
        if (!entries.isEmpty()) addHeading(UiLanguage.text(R.string.ui_custom_ok_to_select,"СВОИ · OK — ВЫБРАТЬ"));
        for (int i = 0; i < entries.size(); i++) {
            WallpaperLibrary.Entry entry = entries.get(i);
            int index = WallpaperLibrary.BUILTIN_COUNT + i;
            String name=entry.name+(entry.video ? " "+UiLanguage.text(R.string.ui_video,"· видео") : "");
            previews.bind(addRow(name,"",()->showCustom(entry,index),true),index,entry,selected);
        }
        boolean hiddenHeading = false;
        for (int i = 0; i < WallpaperLibrary.BUILTIN_COUNT - 1; i++) {
            if (builtinNames[i] != null && !library.isBuiltinVisible(i)) {
                if (!hiddenHeading) { addHeading(UiLanguage.text(R.string.ui_hidden_restorable,"СКРЫТЫЕ · МОЖНО ВЕРНУТЬ")); hiddenHeading = true; }
                final int index = i;
                previews.bind(addRow(builtinNames[i], "+", () -> {
                    library.setBuiltinVisible(index, true);
                    showLibrary();
                },true),i,null,selected);
            }
        }
        View target=rows.getChildAt(libraryFocus);
        if (target==null || !target.isFocusable()) target=rows.getChildAt(0);
        target.requestFocusFromTouch();
        libraryFocus=0;
        if (started) previews.start();
    }

    private void showBuiltin(int index) {
        if (previews!=null) previews.showIndex(index);
        screen = 6;
        frame(builtinNames[index], index == library.fallbackIndex()
                ? UiLanguage.text(R.string.ui_always_in_library,"Этот фон всегда остаётся в библиотеке")
                : UiLanguage.text(R.string.ui_built_in_wallpapers_can_be,"Встроенные обои можно скрыть и вернуть позже"));
        addRow(UiLanguage.text(R.string.ui_set_on_home,"Установить на главный экран"), "→", () -> select(index));
        if (index != library.fallbackIndex()) addRow(UiLanguage.text(R.string.ui_exclude_from_rotation,"Скрыть из смены фонов"), "×", () -> {
            int selected = getSharedPreferences("MainActivity", MODE_PRIVATE)
                    .getInt("wallpaper_index", library.fallbackIndex());
            if (selected == index) getSharedPreferences("MainActivity", MODE_PRIVATE).edit()
                    .putInt("wallpaper_index", library.fallbackIndex()).apply();
            library.setBuiltinVisible(index, false);
            if (selected == index) MainActivity.wallpaperSelectionChanged();
            showLibrary();
        });
        addBackRow(this::showLibrary);
        rows.getChildAt(0).requestFocus();
    }

    private void showCustom(WallpaperLibrary.Entry entry, int index) {
        if (previews!=null) previews.showIndex(index);
        screen = 3;
        frame(entry.name, entry.video ? UiLanguage.text(R.string.ui_video_wallpaper,"Видеообои") : UiLanguage.text(R.string.ui_photo_wallpaper,"Фотообои"));
        addRow(UiLanguage.text(R.string.ui_set_on_home,"Установить на главный экран"), "→", () -> select(index));
        deleteRow(UiLanguage.text(R.string.ui_remove_from_library,"Удалить из библиотеки"), () -> confirmDelete(entry, index));
        addBackRow(this::showLibrary);
        rows.getChildAt(0).requestFocus();
    }

    private void confirmDelete(WallpaperLibrary.Entry entry, int index) {
        screen = 4;
        frame(UiLanguage.text(R.string.ui_delete_wallpaper,"Удалить обои?"), entry.name);
        cancelDelete=() -> showCustom(entry, index);
        LinearLayout keep=addRow(UiLanguage.text(R.string.ui_keep,"Оставить"), "", cancelDelete);
        SoftLight.leading((TextView)keep.getChildAt(0),R.drawable.quick_close);
        deleteRow(UiLanguage.text(R.string.ui_delete_my_file,"Удалить свой файл"), () -> {
            int selected = getSharedPreferences("MainActivity", MODE_PRIVATE)
                    .getInt("wallpaper_index", library.fallbackIndex());
            boolean affectsSelection = selected >= index;
            if (selected == index) selected = library.fallbackIndex();
            else if (selected > index) selected--;
            getSharedPreferences("MainActivity", MODE_PRIVATE).edit()
                    .putInt("wallpaper_index", selected).apply();
            library.remove(entry.id);
            if (affectsSelection) MainActivity.wallpaperSelectionChanged();
            showLibrary();
        });
        rows.getChildAt(0).requestFocus();
    }

    private void select(int index) {
        saveSelection(index);
        finish();
    }

    private void addOption(String title, String key) {
        android.content.SharedPreferences prefs = getSharedPreferences("MainActivity", MODE_PRIVATE);
        LinearLayout row = addRow(title, "", () -> {});
        TextView value = (TextView) row.getChildAt(1);
        value.setText(WallpaperOptions.label(key, WallpaperOptions.read(prefs, key)));
        row.setOnClickListener(v -> { if (!busy) adjustOption(key, value, 1, true); });
        row.setOnKeyListener((v, code, event) -> {
            if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            if (!busy && event.getAction() == KeyEvent.ACTION_DOWN)
                adjustOption(key, value, code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1, false);
            return true;
        });
        if (WallpaperOptions.MINUTES.equals(key) && prefs.getBoolean("auto_weather_wallpaper", false)) {
            row.setOnFocusChangeListener((v, focused) -> {
                subtitle.setText(focused ? UiLanguage.text(R.string.ui_turn_off_weather_scenes_to,"Смена начнётся после отключения пейзажа по погоде")
                        : UiLanguage.text(R.string.ui_adjust_ok_select,"← →  Изменить значение   ·   OK  Выбрать"));
            });
        }
    }

    private void adjustOption(String key, TextView label, int direction, boolean wrap) {
        int next = WallpaperOptions.step(getSharedPreferences("MainActivity", MODE_PRIVATE),
                key, direction, wrap);
        label.setText(WallpaperOptions.label(key, next));
        if (WallpaperOptions.DIM.equals(key)) MainActivity.previewWallpaperDim(next);
    }

    private void saveSelection(int index) {
        getSharedPreferences("MainActivity", MODE_PRIVATE).edit()
                .putBoolean("auto_weather_wallpaper", false)
                .putInt("wallpaper_index", index)
                .putLong("wallpaper_changed_at", System.currentTimeMillis()).apply();
        MainActivity.wallpaperSelectionChanged();
    }

    private int accessLabel(WallpaperFiles.Access access) {
        if (permissionDenied) return Build.VERSION.SDK_INT >= 34
                ? R.string.photo_access_denied : R.string.ui_allow_tv_file_access_to;
        if (access.selected) return R.string.photo_access_limited;
        if (access.limited()) return access.images ? R.string.photo_access_images : R.string.photo_access_videos;
        return R.string.ui_images_and_videos_up_to;
    }

    private void showSources() {
        screen = 1;
        currentDirectory = null;
        frame(getString(R.string.ui_choose_file), getString(R.string.ui_finding_drives));
        LinearLayout target = rows;
        browser.execute(() -> {
            Map<File, String> sources = WallpaperFiles.removable(this);
            boolean noUsb = sources.isEmpty();
            WallpaperFiles.addTvFolders(this, sources);
            handler.post(() -> {
                if (rows != target || isFinishing() || isDestroyed()) return;
                WallpaperFiles.Access access = new WallpaperFiles.Access(this);
                boolean selectionOnly = access.selected && !access.images && !access.videos;
                subtitle.setText(accessLabel(access));
                if (noUsb && !selectionOnly && !permissionDenied) {
                    subtitle.append("\n");
                    subtitle.append(getString(R.string.ui_connect_a_usb_drive_and));
                }
                View focus = null;
                if (access.selected) {
                    View selected = addRow(getString(R.string.photo_access_selection), "→", () -> showFiles(null, null));
                    if (currentDirectory == null) focus = selected;
                }
                if (access.limited()) addAccessRow();
                if (!selectionOnly) {
                    for (Map.Entry<File, String> entry : sources.entrySet()) {
                        File folder = entry.getKey();
                        View row = addRow(entry.getValue(), "→", () -> openSource(folder));
                        if (folder.equals(sourceRoot)) focus = row;
                    }
                    addRow(getString(R.string.ui_refresh_list) + " · USB", "↻", this::showSources);
                }
                if (picker(Intent.ACTION_OPEN_DOCUMENT) != null || picker(Intent.ACTION_GET_CONTENT) != null)
                    addRow(getString(R.string.ui_choose_file) + " · Android", "→", this::openPicker);
                addBackRow(this::onBackPressed);
                (focus != null ? focus : rows.getChildAt(0)).requestFocus();
            });
        });
    }

    private Intent picker(String action) {
        Intent intent = new Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"})
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return intent.resolveActivity(getPackageManager()) == null ? null : intent;
    }

    private void openPicker() {
        for (String action : new String[]{Intent.ACTION_OPEN_DOCUMENT, Intent.ACTION_GET_CONTENT}) {
            try {
                Intent intent = picker(action);
                if (intent == null) continue;
                startActivityForResult(intent, 11);
                return;
            } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
                // Some TV firmwares have a disabled or non-exported picker.
            }
        }
        DiagnosticLog.add(this, "Document picker unavailable; using local browser");
        subtitle.setText(R.string.ui_no_file_picker_installed);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != 11) return;
        Uri uri = data == null ? null : data.getData();
        if (resultCode == RESULT_OK && uri != null) {
            runImport(() -> library.importUri(uri));
        } else {
            // Some TVs return RESULT_CANCELED immediately even though the intent resolved.
            DiagnosticLog.add(this, "Wallpaper browser picker empty");
            if (screen != 1) showSources();
        }
    }

    private void openSource(File folder) {
        sourceRoot = folder;
        currentDirectory = folder;
        WallpaperFiles.Access access = new WallpaperFiles.Access(this);
        if (access.granted()) browseSource(access);
        else requestMedia();
    }

    private void addAccessRow() {
        addRow(getString(R.string.photo_access_change), "→", this::requestMedia);
    }

    private void requestMedia() {
        if (Build.VERSION.SDK_INT >= 34)
            requestPermissions(new String[]{Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED}, 10);
        else if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(new String[]{Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO}, 10);
        else requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, 10);
    }

    private void browseSource(WallpaperFiles.Access access) {
        if (access.selected && (currentDirectory == null || (!access.images && !access.videos)))
            showFiles(null, null);
        else if (currentDirectory != null) showFiles(currentDirectory, null);
        else showSources();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != 10 || isFinishing() || isDestroyed()) return;
        refreshBrowser = false;
        WallpaperFiles.Access access = new WallpaperFiles.Access(this);
        permissionDenied = !access.granted();
        if (!permissionDenied) {
            browseSource(access);
            return;
        }
        DiagnosticLog.add(this, "Wallpaper browser permission denied");
        if (screen == 1 && Build.VERSION.SDK_INT < 34) subtitle.setText(R.string.ui_allow_tv_file_access_to);
        else showSources();
    }

    private void showFiles(File directory, File returningFrom) {
        screen = 2;
        currentDirectory = directory;
        WallpaperFiles.Access access = new WallpaperFiles.Access(this);
        frame(getString(directory == null ? R.string.photo_access_selection : R.string.ui_files),
                directory == null ? getString(R.string.photo_access_limited) : directory.getAbsolutePath());
        if (directory != null && access.limited()) {
            subtitle.append(" · ");
            subtitle.append(getString(accessLabel(access)));
        }
        addBackRow(this::onBackPressed);
        if (access.limited()) addAccessRow();
        rows.getChildAt(0).requestFocus();
        LinearLayout target = rows;
        browser.execute(() -> {
            List<WallpaperFiles.Item> files = directory == null
                    ? WallpaperFiles.selection(this, access) : WallpaperFiles.list(directory, access);
            handler.post(() -> {
                if (rows != target || isFinishing() || isDestroyed()) return;
                if (files == null) {
                    DiagnosticLog.add(this, "Wallpaper browser folder unavailable");
                    if (directory == null) subtitle.setText(R.string.ui_cannot_open_file);
                    else {
                        subtitle.setText(R.string.ui_cannot_open_folder);
                        subtitle.append(" ");
                        subtitle.append(directory.getAbsolutePath());
                    }
                    addRow(getString(R.string.ui_refresh_list), "↻", this::showSources);
                    return;
                }
                if (files.isEmpty()) addHeading(getString(R.string.ui_no_supported_files_here));
                else appendFiles(files, 0, returningFrom);
            });
        });
    }

    private void appendFiles(List<WallpaperFiles.Item> files, int start, File returningFrom) {
        int end = Math.min(start + 50, files.size());
        for (int i = start; i < end; i++) {
            WallpaperFiles.Item item = files.get(i);
            View row = addRow(item.name, item.folder ? "→" : "+", () -> {
                if (item.folder) showFiles(item.file, null);
                else if (item.uri != null) runImport(() -> library.importUri(item.uri));
                else importFile(item.file);
            });
            TextView filename=(TextView)((LinearLayout)row).getChildAt(0);
            SoftLight.leading(filename,item.folder ? R.drawable.soft_folder
                    : WallpaperLibrary.isVideo(item.name) ? R.drawable.quick_play : R.drawable.quick_pic);
            if ((returningFrom != null && returningFrom.equals(item.file)) || (start > 0 && i == start)) row.requestFocus();
        }
        if (end < files.size()) {
            addRow("…", end + " / " + files.size(), () -> {
                rows.removeViewAt(rows.getChildCount() - 1);
                appendFiles(files, end, null);
            });
        }
    }

    private void importFile(File file) {
        runImport(() -> library.importFile(file));
    }

    private void showUrl() {
        screen = 5;
        frame(UiLanguage.text(R.string.ui_add_from_url,"Добавить по ссылке"), UiLanguage.text(R.string.ui_direct_https_link_to_jpg,"Прямая ссылка HTTPS на JPG, PNG, WebP, MP4 или WebM"));
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("https://…/wallpaper.mp4");
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(0xFFC5D6E8);
        input.setBackgroundResource(R.drawable.soft_field);
        SoftLight.type(input,500);
        input.setPadding(dp(16), 0, dp(16), 0);
        input.setTextSize(16);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(56));
        params.bottomMargin = dp(12);
        rows.addView(input, params);
        View download = addRow(UiLanguage.text(R.string.ui_download_and_add,"Скачать и добавить"), "↓", () -> {
            String address = input.getText().toString().trim();
            if (address.isEmpty()) { subtitle.setText(UiLanguage.text(R.string.ui_enter_file_url,"Введите адрес файла")); return; }
            ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(input.getWindowToken(), 0);
            runImport(() -> library.importUrl(address));
        });
        input.setNextFocusDownId(download.getId());
        input.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE
                    || event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER) {
                ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE))
                        .hideSoftInputFromWindow(input.getWindowToken(), 0);
                download.requestFocus();
                return true;
            }
            return false;
        });
        input.setOnKeyListener((view, key, event) -> {
            if (key == KeyEvent.KEYCODE_DPAD_DOWN && event.getAction() == KeyEvent.ACTION_DOWN) {
                ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE))
                        .hideSoftInputFromWindow(input.getWindowToken(), 0);
                download.requestFocus();
                return true;
            }
            return false;
        });
        addBackRow(this::showLibrary);
        input.requestFocus();
    }

    private interface Importer { WallpaperLibrary.Entry run() throws Exception; }
    private void runImport(Importer importer) {
        if (busy || isFinishing() || isDestroyed()) return;
        busy = true;
        subtitle.setText(UiLanguage.text(R.string.ui_adding_wallpaper,"Добавляю обои…"));
        browser.execute(() -> {
            try {
                WallpaperLibrary.Entry entry = importer.run();
                handler.post(() -> {
                    busy = false;
                    if (isFinishing() || isDestroyed()) return;
                    int index = WallpaperLibrary.BUILTIN_COUNT + library.list().indexOf(entry);
                    // Entry is newly added at the end; selection applies after the file is complete.
                    select(index >= WallpaperLibrary.BUILTIN_COUNT ? index : library.count() - 1);
                });
            } catch (Exception error) {
                DiagnosticLog.add(getApplicationContext(), "Wallpaper import failed: "
                        + error.getClass().getSimpleName());
                handler.post(() -> {
                    busy = false;
                    if (isFinishing() || isDestroyed()) return;
                    String detail = error.getMessage();
                    if (detail == null || error instanceof SecurityException) detail = getString(R.string.ui_cannot_open_file);
                    subtitle.setText(getString(R.string.photo_import_error, getString(R.string.ui_could_not_add), detail));
                });
            }
        });
    }

    private void addHeading(String text) {
        TextView heading = label(text, 11, SoftLight.SOFT);
        heading.setPadding(dp(15), dp(15), 0, dp(7));
        rows.addView(heading);
    }

    private void addBackRow(Runnable click) {
        addRow(getString(R.string.ui_back),null,click);
    }

    private void deleteRow(String title, Runnable click) {
        LinearLayout row=addRow(title,"",click);
        ServiceUi.destructive((TextView)row.getChildAt(0));
    }

    private LinearLayout addRow(String title, String value, Runnable click) {
        return addRow(title,value,click,false);
    }

    private LinearLayout addRow(String title,String value,Runnable click,boolean poster) {
        LinearLayout row = poster ? new LinearLayout(this) : new SoftLight.Pair(this);
        row.setId(View.generateViewId());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(16), 0);
        row.setBackground(SoftLight.row(this,SoftLight.FOCUS));
        row.setDefaultFocusHighlightEnabled(false);
        row.setFocusable(true);
        row.setClickable(true);
        row.setOnClickListener(v -> { if (!busy) click.run(); });
        TextView left = label(title, 15, Color.WHITE);
        SoftLight.child(left,false);
        row.setMinimumHeight(getResources().getDimensionPixelSize(R.dimen.glass_menu_row_height));
        row.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
        if (value==null) {
            left.setGravity(Gravity.CENTER);
        } else {
            TextView right = label(value, 15, 0xFFD0E4F9);
            SoftLight.child(right,true);
            right.setPadding(dp(10), 0, 0, 0);
            row.addView(right);
        }
        LinearLayout.LayoutParams item = new LinearLayout.LayoutParams(-1,-2);
        item.bottomMargin = dp(screen==0 ? 3 : 8);
        if (screen==0 && rows.getChildCount()<5) {
            row.setMinimumHeight(dp(40));
            int[] icons={R.drawable.quick_pic,R.drawable.quick_dim,R.drawable.soft_refresh,
                    R.drawable.soft_folder,R.drawable.soft_link};
            SoftLight.leading(left,icons[rows.getChildCount()]);
        }
        rows.addView(row, item);
        return row;
    }

    private TextView label(String text, int size, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        SoftLight.type(view,500);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @Override public void onBackPressed() {
        if (busy) return;
        if (cancelDelete!=null) cancelDelete.run();
        else if (screen == 2) {
            File parent = currentDirectory == null ? null : currentDirectory.getParentFile();
            if (parent != null && !currentDirectory.equals(sourceRoot)) showFiles(parent, currentDirectory);
            else showSources();
        } else if (screen == 1) {
            sourceRoot = null;
            currentDirectory = null;
            permissionDenied = false;
            showLibrary();
            storageRow.requestFocus();
        } else if (screen == 0) finish();
        else showLibrary();
    }
}
