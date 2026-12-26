package com.jefz.yt;

import android.app.*;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import androidx.media3.common.C;

import androidx.media3.common.ForwardingPlayer;
import androidx.media3.common.Player;
import androidx.media3.ui.PlayerNotificationManager;

import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;

/** Foreground service: notifikasi kontrol + putar di latar / layar mati. */
public class PlaybackService extends Service {
    private static final String CH = "play";
    private static final int ID = 7;
    private PlayerNotificationManager nm;
    private MediaSession ms;
    private String lastMeta = "";
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Player.Listener ml = new Player.Listener() {
        @Override public void onIsPlayingChanged(boolean b) { syncSession(); }
        @Override public void onPlaybackStateChanged(int st) { syncSession(); }
        @Override public void onPositionDiscontinuity(Player.PositionInfo o, Player.PositionInfo n, int r) { syncSession(); }
        @Override public void onMediaItemTransition(androidx.media3.common.MediaItem m, int r) { syncSession(); }
        @Override public void onPlaybackParametersChanged(androidx.media3.common.PlaybackParameters pp) { syncSession(); }
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() { syncSession(); h.postDelayed(this, 5000); }
    };

    /** Sesi media: membuat notifikasi menampilkan slider waktu (bisa digeser) + posisi/durasi. */
    private void syncSession() {
        if (ms == null) return;
        Player p = PlayerHolder.player;
        if (p == null) return;
        long du = p.getDuration() == C.TIME_UNSET ? -1 : p.getDuration();
        long pos = Math.max(0, p.getCurrentPosition());
        MediaMetadata.Builder mb = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, PlayerHolder.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, PlayerHolder.channel);
        if (du > 0) mb.putLong(MediaMetadata.METADATA_KEY_DURATION, du);
        String key = PlayerHolder.title + '|' + PlayerHolder.channel + '|' + du;
        if (!key.equals(lastMeta)) { lastMeta = key; ms.setMetadata(mb.build()); }
        int st = p.getPlaybackState() == Player.STATE_BUFFERING ? PlaybackState.STATE_BUFFERING
                : (p.getPlayWhenReady() && p.getPlaybackState() != Player.STATE_ENDED ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED);
        ms.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SEEK_TO
                        | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                .setState(st, pos, st == PlaybackState.STATE_PLAYING ? p.getPlaybackParameters().speed : 0f).build());
    }

    @Override public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(CH, getString(R.string.channel_play), NotificationManager.IMPORTANCE_LOW);
            getSystemService(NotificationManager.class).createNotificationChannel(c);
        }
        nm = new PlayerNotificationManager.Builder(this, ID, CH)
            .setMediaDescriptionAdapter(new PlayerNotificationManager.MediaDescriptionAdapter() {
                public CharSequence getCurrentContentTitle(Player p) { return PlayerHolder.title; }
                public PendingIntent createCurrentContentIntent(Player p) {
                    Intent i = new Intent(PlaybackService.this, PlayerActivity.class)
                            .setData(Uri.parse(PlayerHolder.url)).putExtra("selfTake", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);   // dari notifikasi: video dipasang setelah animasi (halus)
                    return PendingIntent.getActivity(PlaybackService.this, 0, i,
                            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                }
                public CharSequence getCurrentContentText(Player p) { return PlayerHolder.channel; }
                public Bitmap getCurrentLargeIcon(Player p, PlayerNotificationManager.BitmapCallback cb) {
                    Glide.with(getApplicationContext()).asBitmap().load(PlayerHolder.thumb).into(new CustomTarget<Bitmap>() {
                        @Override public void onResourceReady(Bitmap b, Transition<? super Bitmap> t) { cb.onBitmap(b); }
                        @Override public void onLoadCleared(Drawable d) { }
                    });
                    return null;
                }
            })
            .setNotificationListener(new PlayerNotificationManager.NotificationListener() {
                public void onNotificationPosted(int id, Notification n, boolean ongoing) {
                    if (ongoing) startForeground(id, n); else stopForeground(false);
                }
                public void onNotificationCancelled(int id, boolean byUser) {
                    stopForeground(true); stopSelf();
                }
            }).build();
        ms = new MediaSession(this, "JefzYT");
        ms.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { if (PlayerHolder.player != null) PlayerHolder.player.play(); }
            @Override public void onPause() { if (PlayerHolder.player != null) PlayerHolder.player.pause(); }
            @Override public void onSeekTo(long pos) { if (PlayerHolder.player != null) { PlayerHolder.player.seekTo(pos); syncSession(); } }
            @Override public void onSkipToNext() { PlayerHolder.skip(PlaybackService.this, 1); }
            @Override public void onSkipToPrevious() { PlayerHolder.skip(PlaybackService.this, -1); }
        });
        ms.setActive(true);
        nm.setMediaSessionToken(android.support.v4.media.session.MediaSessionCompat.Token.fromToken(ms.getSessionToken()));
        nm.setUseChronometer(true);   // Android lama: info waktu berjalan di notifikasi
        PlayerHolder.get(this).addListener(ml);
        h.post(tick);
        nm.setSmallIcon(android.R.drawable.ic_media_play);
        nm.setUseStopAction(true);
        nm.setUseNextAction(true);
        nm.setUsePreviousAction(true);
        final PlaybackService me = this;
        nm.setPlayer(new ForwardingPlayer(PlayerHolder.get(this)) {
            @Override public Commands getAvailableCommands() {
                return super.getAvailableCommands().buildUpon()
                        .add(COMMAND_SEEK_TO_NEXT).add(COMMAND_SEEK_TO_PREVIOUS)
                        .add(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM).add(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM).build();
            }
            @Override public boolean isCommandAvailable(int c) {
                if (c == COMMAND_SEEK_TO_NEXT || c == COMMAND_SEEK_TO_PREVIOUS
                        || c == COMMAND_SEEK_TO_NEXT_MEDIA_ITEM || c == COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM) return true;
                return super.isCommandAvailable(c);
            }
            @Override public void seekToNext() { PlayerHolder.skip(me, 1); }
            @Override public void seekToNextMediaItem() { PlayerHolder.skip(me, 1); }
            @Override public void seekToPrevious() { PlayerHolder.skip(me, -1); }
            @Override public void seekToPreviousMediaItem() { PlayerHolder.skip(me, -1); }
        });
    }

    @Override public int onStartCommand(Intent i, int f, int s) {
        // wajib memanggil startForeground cepat; notifikasi asli menggantikannya
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        startForeground(ID, b.setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(PlayerHolder.title).build());
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (PlayerHolder.player != null) PlayerHolder.player.removeListener(ml);
        if (nm != null) nm.setPlayer(null);
        if (ms != null) { ms.setActive(false); ms.release(); ms = null; }
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent i) { return null; }
}
