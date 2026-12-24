package com.safi.files;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;

/** صوت الحذف مثل صوت الفيديو: يتبع صوت الوسائط حتى مع الصامت والاهتزاز، ويوقف من «تفضيلات». */
final class Sounds {
    private static MediaPlayer player;   // مرجع ثابت حتى لا يُجمع قبل أن ينتهي

    static boolean on(Context c) {
        return c.getSharedPreferences("view", Context.MODE_PRIVATE).getBoolean("sound", true);
    }

    static void set(Context c, boolean on) {
        c.getSharedPreferences("view", Context.MODE_PRIVATE).edit().putBoolean("sound", on).apply();
    }

    static void deleted(Context c) {
        AudioManager audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        if (!on(c) || audio == null) return;
        if (player != null) player.release();
        player = MediaPlayer.create(c.getApplicationContext(), R.raw.deleted, new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(), audio.generateAudioSessionId());
        if (player == null) return;
        player.setOnCompletionListener(p -> {
            p.release();
            if (player == p) player = null;
        });
        player.setVolume(0.5f, 0.5f);   // نصف صوت الوسائط
        player.start();
    }
}
