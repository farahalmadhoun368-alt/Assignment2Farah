package com.example.youtubevideosearch;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private static final String API_KEY = "AIzaSyAEk7F_bbhTFUWxwJXDn5fzxviwCJYk7EY";
    private static final int MAX_RESULTS = 15;

    private EditText etSearch;
    private Button btnSearch;
    private Spinner spOrder;
    private ProgressBar progressBar;
    private TextView tvStatus;
    private RecyclerView rvVideos;

    private final List<VideoItem> videoList = new ArrayList<>();
    private VideoAdapter adapter;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        etSearch = findViewById(R.id.etSearch);
        btnSearch = findViewById(R.id.btnSearch);
        spOrder = findViewById(R.id.spOrder);
        progressBar = findViewById(R.id.progressBar);
        tvStatus = findViewById(R.id.tvStatus);
        rvVideos = findViewById(R.id.rvVideos);

        String[] orderOptions = {"relevance", "viewCount", "rating", "date"};
        ArrayAdapter<String> spinnerAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, orderOptions);
        spinnerAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spOrder.setAdapter(spinnerAdapter);

        adapter = new VideoAdapter(this, videoList);
        rvVideos.setLayoutManager(new LinearLayoutManager(this));
        rvVideos.setAdapter(adapter);

        btnSearch.setOnClickListener(v -> triggerSearch());

        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                triggerSearch();
                return true;
            }
            return false;
        });
    }

    private void triggerSearch() {
        String query = etSearch.getText().toString().trim();
        if (TextUtils.isEmpty(query)) {
            etSearch.setError("Please enter a search query");
            showStatus("Enter a keyword to search YouTube.");
            return;
        }

        if (TextUtils.isEmpty(API_KEY) || API_KEY.equals("YOUR_API_KEY")) {
            showStatus("Missing or invalid API key.");
            return;
        }

        String order = spOrder.getSelectedItem().toString();
        searchVideos(query, order);
    }

    private void searchVideos(String query, String order) {
        progressBar.setVisibility(View.VISIBLE);
        tvStatus.setVisibility(View.GONE);
        rvVideos.setVisibility(View.GONE);

        executor.execute(() -> {
            HttpURLConnection connection = null;
            try {
                String encodedQuery = URLEncoder.encode(query, StandardCharsets.UTF_8.name());
                String urlStr = "https://www.googleapis.com/youtube/v3/search?part=snippet&type=video"
                        + "&q=" + encodedQuery
                        + "&maxResults=" + MAX_RESULTS
                        + "&order=" + order
                        + "&key=" + API_KEY;

                URL url = new URL(urlStr);
                connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(15000);

                int code = connection.getResponseCode();
                InputStream stream = (code >= 200 && code < 300)
                        ? connection.getInputStream()
                        : connection.getErrorStream();

                String responseText = readStream(stream);

                if (code == 400 || code == 403) {
                    String apiError = parseApiError(responseText);
                    mainHandler.post(() -> {
                        progressBar.setVisibility(View.GONE);
                        showStatus("API Error (" + code + "): " + apiError);
                    });
                    return;
                }

                if (code != 200) {
                    mainHandler.post(() -> {
                        progressBar.setVisibility(View.GONE);
                        showStatus("Request failed with code: " + code);
                    });
                    return;
                }

                List<VideoItem> parsed = parseVideos(responseText);
                mainHandler.post(() -> {
                    progressBar.setVisibility(View.GONE);
                    videoList.clear();
                    if (parsed.isEmpty()) {
                        showStatus("No videos found for \"" + query + "\".");
                    } else {
                        videoList.addAll(parsed);
                        adapter.notifyDataSetChanged();
                        rvVideos.setVisibility(View.VISIBLE);
                        tvStatus.setVisibility(View.GONE);
                    }
                });

            } catch (IOException e) {
                mainHandler.post(() -> {
                    progressBar.setVisibility(View.GONE);
                    showStatus("Network error. Check your internet connection.");
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    progressBar.setVisibility(View.GONE);
                    showStatus("Unexpected error: " + e.getMessage());
                });
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        });
    }

    private String readStream(InputStream stream) throws IOException {
        if (stream == null) return "";
        BufferedReader reader = new BufferedReader(new InputStreamReader(stream));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            sb.append(line);
        }
        reader.close();
        return sb.toString();
    }

    private String parseApiError(String json) {
        try {
            JSONObject root = new JSONObject(json);
            JSONObject error = root.optJSONObject("error");
            if (error != null) {
                return error.optString("message", "Invalid API key or quota exceeded.");
            }
        } catch (Exception ignored) {
        }
        return "Invalid or missing API key.";
    }

    private List<VideoItem> parseVideos(String json) throws Exception {
        List<VideoItem> result = new ArrayList<>();
        JSONObject root = new JSONObject(json);
        JSONArray items = root.optJSONArray("items");
        if (items == null) return result;

        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            JSONObject idObj = item.optJSONObject("id");
            String videoId = (idObj != null) ? idObj.optString("videoId", "") : "";

            JSONObject snippet = item.optJSONObject("snippet");
            if (snippet == null) continue;

            String title = snippet.optString("title", "No title");
            String description = snippet.optString("description", "");
            String publishedAt = snippet.optString("publishedAt", "");
            String channelTitle = snippet.optString("channelTitle", "Unknown channel");

            String thumbnailUrl = "";
            JSONObject thumbnails = snippet.optJSONObject("thumbnails");
            if (thumbnails != null) {
                JSONObject high = thumbnails.optJSONObject("high");
                JSONObject medium = thumbnails.optJSONObject("medium");
                JSONObject def = thumbnails.optJSONObject("default");
                if (high != null) thumbnailUrl = high.optString("url", "");
                else if (medium != null) thumbnailUrl = medium.optString("url", "");
                else if (def != null) thumbnailUrl = def.optString("url", "");
            }

            result.add(new VideoItem(videoId, title, description, publishedAt, channelTitle, thumbnailUrl));
        }
        return result;
    }

    private void showStatus(String message) {
        tvStatus.setText(message);
        tvStatus.setVisibility(View.VISIBLE);
        rvVideos.setVisibility(View.GONE);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }
}