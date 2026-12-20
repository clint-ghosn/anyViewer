package io.github.clintghosn.viewany;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.TextView;
import android.widget.VideoView;

/** Plays audio and video with Android's built-in player and playback controls. */
final class Player {
    final FrameLayout view;
    private final Activity activity;
    private final LinearLayout audioInfo;
    private final TextView audioName;
    private final TextView message;
    private VideoView video;
    private MediaController controls;
    private boolean audio;

    Player(Activity a) {
        activity = a;
        float d = a.getResources().getDisplayMetrics().density;
        view = new FrameLayout(a);
        view.setBackgroundColor(Color.BLACK);
        view.setVisibility(View.GONE);

        audioInfo = new LinearLayout(a);
        audioInfo.setOrientation(LinearLayout.VERTICAL);
        audioInfo.setGravity(Gravity.CENTER_HORIZONTAL);
        android.widget.ImageView note = new android.widget.ImageView(a);   // the eye emblem
        note.setImageResource(R.drawable.emblem);
        audioInfo.addView(note, new LinearLayout.LayoutParams((int) (220 * d), (int) (220 * d)));
        audioName = new TextView(a);
        audioName.setTextSize(17);
        audioName.setTextColor(0xFFF3E6C8);
        audioName.setTypeface(Typeface.create("serif", Typeface.BOLD));
        audioName.setGravity(Gravity.CENTER);
        audioName.setPadding((int) (24 * d), (int) (8 * d), (int) (24 * d), (int) (120 * d));
        audioInfo.addView(audioName);
        audioInfo.setVisibility(View.GONE);
        view.addView(audioInfo, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        message = new TextView(a);
        message.setTextColor(0xFFE6E6E6);
        message.setTextSize(16);
        message.setGravity(Gravity.CENTER);
        message.setPadding((int) (24 * d), 0, (int) (24 * d), 0);
        message.setVisibility(View.GONE);
        view.addView(message, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // Tapping anywhere shows the controls again.
        view.setOnClickListener(v -> { if (controls != null) controls.show(audio ? 0 : 3000); });
    }

    /** Where to start, in ms (resume from the recent list); 0 = from the beginning. */
    int startAt;

    int duration() {
        try { return video == null ? -1 : video.getDuration(); } catch (Exception e) { return -1; }
    }

    void play(Uri uri, boolean isAudio, String name) {
        stop();
        audio = isAudio;
        view.setVisibility(View.VISIBLE);
        message.setVisibility(View.GONE);
        audioName.setText(name);
        audioInfo.setVisibility(isAudio ? View.VISIBLE : View.GONE);
        // Audio plays over dark parchment; video over black.
        if (isAudio) {
            android.graphics.drawable.BitmapDrawable tile = new android.graphics.drawable.BitmapDrawable(activity.getResources(),
                    android.graphics.BitmapFactory.decodeResource(activity.getResources(), R.drawable.parchment));
            tile.setTileModeXY(android.graphics.Shader.TileMode.REPEAT, android.graphics.Shader.TileMode.REPEAT);
            tile.setColorFilter(new android.graphics.PorterDuffColorFilter(0xFF6A5A48, android.graphics.PorterDuff.Mode.MULTIPLY));
            view.setBackground(tile);
        } else {
            view.setBackgroundColor(Color.BLACK);
        }

        video = new VideoView(activity);
        // Audio still needs a (tiny) surface for VideoView to start.
        FrameLayout.LayoutParams lp = isAudio
                ? new FrameLayout.LayoutParams(1, 1, Gravity.CENTER)
                // Fills the screen; VideoView keeps the video's shape inside that space.
                : new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER);
        view.addView(video, 0, lp);

        controls = new MediaController(activity);
        controls.setAnchorView(view);
        video.setMediaController(controls);
        final VideoView v = video;
        final MediaController c = controls;
        video.setOnPreparedListener(mp -> {
            if (v != video) return;
            int d = mp.getDuration();
            if (startAt > 5000 && (d <= 0 || startAt < d - 5000)) v.seekTo(startAt);
            startAt = 0;
            v.start();
            c.show(audio ? 0 : 3000);
        });
        video.setOnCompletionListener(mp -> { if (v == video) c.show(0); });
        video.setOnErrorListener((mp, what, extra) -> {
            Log.w(MainActivity.TAG, "Playback error " + what + "/" + extra + " for " + uri);
            if (v != video) return true;
            c.hide();
            audioInfo.setVisibility(View.GONE);
            message.setText("This file can't be played on this device.\nIts format or codec isn't supported by Android.");
            message.setVisibility(View.VISIBLE);
            return true;   // handled: no system error dialog
        });
        video.setVideoURI(uri);
    }

    boolean isPlaying() {
        return video != null && video.isPlaying();
    }

    int position() {
        return video == null ? 0 : video.getCurrentPosition();
    }

    void pause() {
        if (video != null && video.isPlaying()) video.pause();
    }

    void stop() {
        if (controls != null) controls.hide();
        if (video != null) {
            video.stopPlayback();
            view.removeView(video);
        }
        video = null;
        controls = null;
        view.setVisibility(View.GONE);
    }
}
