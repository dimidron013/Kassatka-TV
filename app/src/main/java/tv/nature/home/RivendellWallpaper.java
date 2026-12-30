package tv.nature.home;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;

import java.io.File;

/** Local, silent playback after IPTV has released the MiTV decoder. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class RivendellWallpaper implements Player.Listener {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable firstFrame, fallback;
    private ExoPlayer player;
    private boolean ready;

    RivendellWallpaper(Runnable firstFrame, Runnable fallback) {
        this.firstFrame = firstFrame;
        this.fallback = fallback;
    }

    void start(Context context, File file, Surface surface) {
        player = new ExoPlayer.Builder(context.getApplicationContext())
                .setLoadControl(new DefaultLoadControl.Builder()
                        .setBufferDurationsMs(500, 2400, 100, 250)
                        .setTargetBufferBytes(3 * 1024 * 1024).build())
                .build();
        player.addListener(this);
        // Muting alone would still start the AAC renderer and its playback clock.
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build());
        player.setVolume(0f);
        player.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF);
        player.setRepeatMode(Player.REPEAT_MODE_ONE);
        player.setVideoSurface(surface);
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)));
        main.postDelayed(fallback, 4000L);
        player.prepare();
        player.play();
    }

    @Override public void onRenderedFirstFrame() {
        if (player == null || ready) return;
        ready = true;
        main.removeCallbacks(fallback);
        firstFrame.run();
    }

    @Override public void onPlayerError(PlaybackException error) {
        if (player == null) return;
        main.removeCallbacks(fallback);
        main.post(fallback);
    }

    void hold(boolean hold) {
        if (player != null) player.setPlayWhenReady(!hold);
    }

    void release() {
        main.removeCallbacks(fallback);
        if (player == null) return;
        ExoPlayer old = player;
        player = null;
        old.removeListener(this);
        old.release();
    }
}
