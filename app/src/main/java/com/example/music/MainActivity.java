package com.example.music;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.SeekBar;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class MainActivity extends Activity {
    private static final int PERMISSION_REQUEST_CODE = 101;
    private static final String MUSIC_DIR = "/files";

    private ListView fileListView;
    private TextView currentTrackText;
    private ImageButton playBtn, pauseBtn, nextBtn, prevBtn, shuffleBtn, repeatBtn, settingsBtn;
    private SeekBar seekBar;
    private TextView timeCurrent, timeTotal;
    private List<File> playlist = new ArrayList<>();
    private List<String> fileNames = new ArrayList<>();

    private BroadcastReceiver musicReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if ("MUSIC_UPDATE".equals(action)) {
                String trackName = intent.getStringExtra("track");
                if (trackName != null) {
                    currentTrackText.setText(trackName);
                }
            } else if ("MUSIC_PROGRESS".equals(action)) {
                int pos = intent.getIntExtra("position", 0);
                int dur = intent.getIntExtra("duration", 0);
                seekBar.setMax(dur);
                seekBar.setProgress(pos);
                timeCurrent.setText(formatTime(pos));
                timeTotal.setText(formatTime(dur));
            } else if ("MUSIC_STATUS".equals(action)) {
                boolean isPlaying = intent.getBooleanExtra("playing", false);
                boolean isShuffle = intent.getBooleanExtra("shuffle", false);
                boolean isRepeat = intent.getBooleanExtra("repeat", false);
                
                playBtn.setVisibility(isPlaying ? View.GONE : View.VISIBLE);
                pauseBtn.setVisibility(isPlaying ? View.VISIBLE : View.GONE);
                shuffleBtn.setColorFilter(isShuffle ? 0xFF00FF00 : 0xFF888888);
                repeatBtn.setColorFilter(isRepeat ? 0xFF00FF00 : 0xFF888888);
            }
        }
    };

    private String formatTime(int ms) {
        int seconds = (ms / 1000) % 60;
        int minutes = (ms / (1000 * 60)) % 60;
        return String.format("%d:%02d", minutes, seconds);
    }

    private String currentPath = "/home/w/files";
    private TextView currentPathText;
    private List<Boolean> isDirList = new ArrayList<>();
    private String serverIP = "100.94.149.1";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        fileListView = (ListView) findViewById(R.id.file_list);
        currentTrackText = (TextView) findViewById(R.id.current_track);
        currentPathText = (TextView) findViewById(R.id.current_path_text);
        
        playBtn = (ImageButton) findViewById(R.id.play_btn);
        pauseBtn = (ImageButton) findViewById(R.id.pause_btn);
        nextBtn = (ImageButton) findViewById(R.id.next_btn);
        prevBtn = (ImageButton) findViewById(R.id.prev_btn);
        shuffleBtn = (ImageButton) findViewById(R.id.shuffle_btn);
        repeatBtn = (ImageButton) findViewById(R.id.repeat_btn);
        settingsBtn = (ImageButton) findViewById(R.id.settings_btn);
        
        seekBar = (SeekBar) findViewById(R.id.seek_bar);
        timeCurrent = (TextView) findViewById(R.id.time_current);
        timeTotal = (TextView) findViewById(R.id.time_total);

        IntentFilter filter = new IntentFilter();
        filter.addAction("MUSIC_UPDATE");
        filter.addAction("MUSIC_PROGRESS");
        filter.addAction("MUSIC_STATUS");
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(musicReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(musicReceiver, filter);
        }

        // Load saved IP
        android.content.SharedPreferences prefs = getPreferences(Context.MODE_PRIVATE);
        serverIP = prefs.getString("server_ip", "100.94.149.1");

        settingsBtn.setOnClickListener(v -> showSettingsDialog(prefs));

        setupListeners();
        fetchTree();

        // Request current status
        Intent intent = new Intent(this, MusicService.class);
        intent.setAction("GET_STATUS");
        startService(intent);
    }

    private void showSettingsDialog(android.content.SharedPreferences prefs) {
        final EditText input = new EditText(this);
        input.setText(serverIP);
        input.setHint("Adres IP serwera (np. 100.94.149.1)");

        new android.app.AlertDialog.Builder(this)
                .setTitle("Settings")
                .setMessage("Adres IP serwera API:")
                .setView(input)
                .setPositiveButton("Save", (dialog, which) -> {
                    serverIP = input.getText().toString();
                    prefs.edit().putString("server_ip", serverIP).apply();
                    fetchTree();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void fetchTree() {
        new Thread(() -> {
            try {
                String apiUrl = "http://" + serverIP + ":9877/api/tree?path=" + java.net.URLEncoder.encode(currentPath, "UTF-8");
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
                fileNames.clear();
                isDirList.clear();

                // Add Back folder
                if (!currentPath.equals("/home/w/files")) {
                    String parent = currentPath.substring(0, currentPath.lastIndexOf("/"));
                    if (parent.isEmpty()) parent = "/";
                    playlist.add(new File(parent));
                    fileNames.add("📁 .. (W górę)");
                    isDirList.add(true);
                }

                for (int i = 0; i < array.length(); i++) {
                    org.json.JSONObject obj = array.getJSONObject(i);
                    String name = obj.getString("name");
                    String path = obj.getString("path");
                    boolean is_dir = obj.getBoolean("is_dir");
                    
                    if (!is_dir && (name.toLowerCase().endsWith(".mp4") || name.toLowerCase().endsWith(".mkv"))) continue;

                    playlist.add(new File(path));
                    String icon = "📄 ";
                    if (is_dir) icon = "📁 ";
                    else {
                        String lower = name.toLowerCase();
                        if (lower.endsWith(".mp3") || lower.endsWith(".wav") || lower.endsWith(".flac") || 
                            lower.endsWith(".ogg") || lower.endsWith(".m4a") || lower.endsWith(".webm") ||
                            lower.endsWith(".opus")) {
                            icon = "🎵 ";
                        }
                    }
                    String decodedName = name;
                    try {
                        decodedName = java.net.URLDecoder.decode(name, "UTF-8");
                    } catch (Exception e) {}
                    
                    fileNames.add(icon + decodedName);
                    isDirList.add(is_dir);
                }

                runOnUiThread(() -> {
                    currentPathText.setText(currentPath);
                    ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, fileNames);
                    fileListView.setAdapter(adapter);
                    fileListView.setOnItemClickListener((parent, view, position, id) -> {
                        boolean is_dir = isDirList.get(position);
                        String path = playlist.get(position).getAbsolutePath();
                        
                        if (is_dir) {
                            currentPath = path;
                            fetchTree();
                        } else {
                            Intent intent = new Intent(this, MusicService.class);
                            intent.setAction("PLAY_PATH");
                            intent.putExtra("PATH", path);
                            intent.putExtra("IP", serverIP);
                            startService(intent);
                        }
                    });
                });

            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Error fetching: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void setupListeners() {
        playBtn.setOnClickListener(v -> {
            Intent intent = new Intent(this, MusicService.class);
            intent.setAction("PLAY");
            intent.putExtra("IP", serverIP);
            startService(intent);
        });

        pauseBtn.setOnClickListener(v -> {
            Intent intent = new Intent(this, MusicService.class);
            intent.setAction("PAUSE");
            startService(intent);
        });

        nextBtn.setOnClickListener(v -> {
            Intent intent = new Intent(this, MusicService.class);
            intent.setAction("NEXT");
            startService(intent);
        });

        prevBtn.setOnClickListener(v -> {
            Intent intent = new Intent(this, MusicService.class);
            intent.setAction("PREV");
            startService(intent);
        });

        shuffleBtn.setOnClickListener(v -> {
            Intent intent = new Intent(this, MusicService.class);
            intent.setAction("TOGGLE_SHUFFLE");
            startService(intent);
        });

        repeatBtn.setOnClickListener(v -> {
            Intent intent = new Intent(this, MusicService.class);
            intent.setAction("TOGGLE_REPEAT");
            startService(intent);
        });

        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    timeCurrent.setText(formatTime(progress));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                Intent intent = new Intent(MainActivity.this, MusicService.class);
                intent.setAction("SEEK");
                intent.putExtra("POSITION", seekBar.getProgress());
                startService(intent);
            }
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(musicReceiver); } catch (Exception e) {}
    }
}
