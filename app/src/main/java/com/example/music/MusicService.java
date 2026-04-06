package com.example.music;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import java.io.File;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class MusicService extends Service {
    private static final String TAG = "MusicService";
    private static final String CHANNEL_ID = "MusicPlayerChannel";
    private static final int NOTIFICATION_ID = 1;

    private MediaPlayer mediaPlayer;
    private android.media.session.MediaSession mediaSession;
    private List<File> playlist = new ArrayList<>();
    private int currentIndex = -1;
    private boolean isShuffle = false;
    private boolean isRepeat = false;
    private List<Integer> shuffleOrder = new ArrayList<>();
    private int shuffleIndex = -1;

    private android.os.Handler progressHandler = new android.os.Handler();
    private Runnable progressRunnable = new Runnable() {
        @Override
        public void run() {
            if (mediaPlayer != null && mediaPlayer.isPlaying()) {
                int pos = mediaPlayer.getCurrentPosition();
                int dur = mediaPlayer.getDuration();
                Intent intent = new Intent("MUSIC_PROGRESS");
                intent.putExtra("position", pos);
                intent.putExtra("duration", dur);
                sendBroadcast(intent);
                updatePlaybackState();
            }
            progressHandler.postDelayed(this, 1000);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        setupMediaSession();
        progressHandler.post(progressRunnable);
    }

    private void setupMediaSession() {
        mediaSession = new android.media.session.MediaSession(this, "MusicService");
        mediaSession.setCallback(new android.media.session.MediaSession.Callback() {
            @Override
            public void onPlay() { resumePlayback(); }
            @Override
            public void onPause() { pausePlayback(); }
            @Override
            public void onSkipToNext() { playNext(); }
            @Override
            public void onSkipToPrevious() { playPrev(); }
            @Override
            public void onStop() { stopSelf(); }
            @Override
            public void onSeekTo(long pos) {
                if (mediaPlayer != null) mediaPlayer.seekTo((int)pos);
            }
        });
        mediaSession.setActive(true);
    }

    private void updatePlaybackState() {
        if (mediaSession == null || mediaPlayer == null) return;
        int state = mediaPlayer.isPlaying() ? android.media.session.PlaybackState.STATE_PLAYING : android.media.session.PlaybackState.STATE_PAUSED;
        mediaSession.setPlaybackState(new android.media.session.PlaybackState.Builder()
                .setActions(android.media.session.PlaybackState.ACTION_PLAY | android.media.session.PlaybackState.ACTION_PAUSE |
                        android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT | android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS |
                        android.media.session.PlaybackState.ACTION_STOP | android.media.session.PlaybackState.ACTION_SEEK_TO)
                .setState(state, mediaPlayer.getCurrentPosition(), 1.0f)
                .build());
    }

    private String serverIP = "100.94.149.1";

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String action = intent.getAction();
            String newIP = intent.getStringExtra("IP");
            if (newIP != null && !newIP.equals(serverIP)) {
                serverIP = newIP;
                loadPlaylist();
            }
            
            if ("PLAY".equals(action)) {
                resumePlayback();
            } else if ("PLAY_PATH".equals(action)) {
                String path = intent.getStringExtra("PATH");
                if (path != null) {
                    playSpecificPath(path);
                }
            } else if ("PAUSE".equals(action)) {
                pausePlayback();
            } else if ("NEXT".equals(action)) {
                playNext();
            } else if ("PREV".equals(action)) {
                playPrev();
            } else if ("STOP".equals(action)) {
                stopSelf();
            } else if ("TOGGLE_SHUFFLE".equals(action)) {
                isShuffle = !isShuffle;
                if (isShuffle) generateShuffleOrder();
                broadcastStatus();
            } else if ("TOGGLE_REPEAT".equals(action)) {
                isRepeat = !isRepeat;
                broadcastStatus();
            } else if ("SEEK".equals(action)) {
                int pos = intent.getIntExtra("POSITION", 0);
                if (mediaPlayer != null) mediaPlayer.seekTo(pos);
            } else if ("GET_STATUS".equals(action)) {
                broadcastStatus();
            }
        }
        return START_STICKY;
    }

    private void broadcastStatus() {
        Intent intent = new Intent("MUSIC_STATUS");
        intent.putExtra("shuffle", isShuffle);
        intent.putExtra("repeat", isRepeat);
        intent.putExtra("playing", mediaPlayer != null && mediaPlayer.isPlaying());
        sendBroadcast(intent);
        if (currentIndex != -1 && !playlist.isEmpty()) {
            updateNotification(playlist.get(currentIndex).getName());
        }
    }

    private void generateShuffleOrder() {
        shuffleOrder.clear();
        for (int i = 0; i < playlist.size(); i++) shuffleOrder.add(i);
        Collections.shuffle(shuffleOrder);
        shuffleIndex = shuffleOrder.indexOf(currentIndex);
    }

    private void loadPlaylist() {
        new Thread(() -> {
            try {
                String apiUrl = "http://" + serverIP + ":9877/api/playlist?path=/home/w/files";
                java.net.URL url = new java.net.URL(apiUrl);
                java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                
                java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(conn.getInputStream()));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) sb.append(line);
                reader.close();

                org.json.JSONArray array = new org.json.JSONArray(sb.toString());
                playlist.clear();
                for (int i = 0; i < array.length(); i++) {
                    org.json.JSONObject obj = array.getJSONObject(i);
                    playlist.add(new File(obj.getString("path")));
                }
                if (isShuffle) generateShuffleOrder();
            } catch (Exception e) {
                Log.e(TAG, "Error loading playlist in service: " + e.getMessage());
            }
        }).start();
    }

    private void playSpecificPath(String path) {
        new Thread(() -> {
            try {
                String parentDir = path.substring(0, path.lastIndexOf("/"));
                String apiUrl = "http://" + serverIP + ":9877/api/playlist?path=" + URLEncoder.encode(parentDir, "UTF-8");
                
                URL url = new URL(apiUrl);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) sb.append(line);
                reader.close();

                JSONArray array = new JSONArray(sb.toString());
                playlist.clear();
                int newIdx = -1;
                for (int i = 0; i < array.length(); i++) {
                    JSONObject obj = array.getJSONObject(i);
                    String p = obj.getString("path");
                    playlist.add(new File(p));
                    if (p.equals(path)) newIdx = i;
                }
                
                if (newIdx == -1) {
                    playStandaloneFile(new File(path));
                    return;
                }
                
                if (isShuffle) generateShuffleOrder();
                
                int finalIdx = newIdx;
                playTrack(finalIdx);
                
            } catch (Exception e) {
                Log.e(TAG, "Error in playSpecificPath: " + e.getMessage());
            }
        }).start();
    }

    private void playStandaloneFile(File file) {
        currentIndex = -1;
        playFileInternal(file);
    }

    private void playTrack(int index) {
        if (index < 0 || index >= playlist.size()) return;
        currentIndex = index;
        playFileInternal(playlist.get(currentIndex));
    }

    private void playFileInternal(File file) {
        String streamUrl = "";
        try {
            streamUrl = "http://" + serverIP + ":9877/api/file?path=" + java.net.URLEncoder.encode(file.getAbsolutePath(), "UTF-8");
            
            if (mediaPlayer == null) {
                mediaPlayer = new MediaPlayer();
            } else {
                mediaPlayer.reset();
            }
            mediaPlayer.setDataSource(streamUrl);
            mediaPlayer.prepareAsync();
            mediaPlayer.setOnPreparedListener(mp -> {
                mp.start();
                long duration = mp.getDuration();
                if (duration <= 0) duration = 3600000; // 1h dummy if unknown
                
                String displayName = file.getName();
                try {
                    displayName = java.net.URLDecoder.decode(displayName, "UTF-8");
                } catch (Exception e) {}

                mediaSession.setMetadata(new android.media.MediaMetadata.Builder()
                        .putString(android.media.MediaMetadata.METADATA_KEY_TITLE, displayName)
                        .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, "Antigravity Streamer")
                        .putLong(android.media.MediaMetadata.METADATA_KEY_DURATION, duration)
                        .build());
                broadcastStatus();
                updatePlaybackState();
            });
            mediaPlayer.setOnErrorListener((mp, what, extra) -> {
                Log.e(TAG, "MediaPlayer error: " + what + ", " + extra);
                broadcastStatus();
                return true; // handled
            });
            mediaPlayer.setOnCompletionListener(mp -> {
                if (isRepeat) {
                    playTrack(currentIndex);
                } else {
                    playNext();
                }
            });
            
            updateNotification(file.getName());
            
            Intent intent = new Intent("MUSIC_UPDATE");
            intent.putExtra("track", file.getName());
            sendBroadcast(intent);
            
        } catch (Exception e) {
            Log.e(TAG, "Error streaming file: " + streamUrl, e);
        }
    }

    private void resumePlayback() {
        if (mediaPlayer != null && !mediaPlayer.isPlaying()) {
            mediaPlayer.start();
            updateNotification(playlist.get(currentIndex).getName());
            broadcastStatus();
            updatePlaybackState();
        } else if (currentIndex == -1 && !playlist.isEmpty()) {
            playTrack(0);
        }
    }

    private void pausePlayback() {
        if (mediaPlayer != null && mediaPlayer.isPlaying()) {
            mediaPlayer.pause();
            updateNotification(playlist.get(currentIndex).getName());
            broadcastStatus();
            updatePlaybackState();
        }
    }

    private void playNext() {
        if (playlist.isEmpty()) return;
        if (isShuffle) {
            shuffleIndex = (shuffleIndex + 1) % shuffleOrder.size();
            playTrack(shuffleOrder.get(shuffleIndex));
        } else {
            int current = Math.max(0, currentIndex);
            if (currentIndex == -1) current = -1;
            int next = (current + 1) % playlist.size();
            playTrack(next);
        }
    }

    private void playPrev() {
        if (playlist.isEmpty()) return;
        if (isShuffle) {
            shuffleIndex = (shuffleIndex - 1 + shuffleOrder.size()) % shuffleOrder.size();
            playTrack(shuffleOrder.get(shuffleIndex));
        } else {
            int current = Math.max(0, currentIndex);
            if (currentIndex == -1) current = 0;
            int prev = (current - 1 + playlist.size()) % playlist.size();
            playTrack(prev);
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Music Player Service", NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private void updateNotification(String text) {
        Intent notificationIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, notificationIntent, PendingIntent.FLAG_IMMUTABLE);

        // Actions for notification
        PendingIntent prevIntent = PendingIntent.getService(this, 0, new Intent(this, MusicService.class).setAction("PREV"), PendingIntent.FLAG_IMMUTABLE);
        String playPauseAction = (mediaPlayer != null && mediaPlayer.isPlaying()) ? "PAUSE" : "PLAY";
        int playPauseIcon = (mediaPlayer != null && mediaPlayer.isPlaying()) ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play;
        PendingIntent playPauseIntent = PendingIntent.getService(this, 0, new Intent(this, MusicService.class).setAction(playPauseAction), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent nextIntent = PendingIntent.getService(this, 0, new Intent(this, MusicService.class).setAction("NEXT"), PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }

        builder.setContentTitle("Antigravity Player")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(pendingIntent)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_previous, "Prev", prevIntent).build())
                .addAction(new Notification.Action.Builder(playPauseIcon, playPauseAction, playPauseIntent).build())
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_next, "Next", nextIntent).build());

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            builder.setStyle(new android.app.Notification.MediaStyle()
                    .setMediaSession(mediaSession.getSessionToken())
                    .setShowActionsInCompactView(0, 1, 2));
        }

        startForeground(NOTIFICATION_ID, builder.build());
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        progressHandler.removeCallbacks(progressRunnable);
        if (mediaSession != null) {
            mediaSession.release();
        }
        if (mediaPlayer != null) {
            mediaPlayer.release();
            mediaPlayer = null;
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
