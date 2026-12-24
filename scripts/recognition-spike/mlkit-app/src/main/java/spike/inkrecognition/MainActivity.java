package spike.inkrecognition;

import android.app.Activity;
import android.net.ConnectivityManager;
import android.os.Bundle;
import android.util.Log;
import android.view.WindowManager;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition;
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel;
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier;
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer;
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions;
import com.google.mlkit.vision.digitalink.recognition.Ink;
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext;
import com.google.mlkit.vision.digitalink.recognition.WritingArea;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

/**
 * Runs every JSON test set in files/in through ML Kit and writes files/out. Output names start with
 * "online" or "offline" according to the network state at launch.
 */
public class MainActivity extends Activity {
    private TextView view;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        view = new TextView(this);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(view);
        setContentView(scroll);
        new Thread(() -> {
            try {
                run();
            } catch (Throwable e) {
                log("FAILED " + Log.getStackTraceString(e));
            }
            log("DONE");
        }).start();
    }

    private void log(String text) {
        Log.i("inkspike", text);
        runOnUiThread(() -> view.append(text + "\n"));
    }

    private static long size(File f) {
        File[] children = f.listFiles();
        if (children == null) return f.length();
        long total = 0;
        for (File c : children) total += size(c);
        return total;
    }

    private void run() throws Exception {
        boolean online = getSystemService(ConnectivityManager.class).getActiveNetwork() != null;
        String run = online ? "online" : "offline";
        File in = new File(getExternalFilesDir(null), "in");
        File out = new File(getExternalFilesDir(null), "out");
        out.mkdirs();
        log("run: " + run);
        RemoteModelManager manager = RemoteModelManager.getInstance();
        for (String tag : new String[] {"en-US", "hi"}) {
            try {
                DigitalInkRecognitionModel model = DigitalInkRecognitionModel
                        .builder(DigitalInkRecognitionModelIdentifier.fromLanguageTag(tag)).build();
                if (!Tasks.await(manager.isModelDownloaded(model))) {
                    if (!online) {
                        log(tag + " model not on device and no network");
                        continue;
                    }
                    long before = size(getDataDir());
                    long start = System.nanoTime();
                    Tasks.await(manager.download(model, new DownloadConditions.Builder().build()), 5, TimeUnit.MINUTES);
                    log(String.format("%s model downloaded in %.1f s, app data grew %d bytes", tag,
                            (System.nanoTime() - start) / 1e9, size(getDataDir()) - before));
                }
                DigitalInkRecognizer recognizer =
                        DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model).build());
                File[] sets = in.listFiles();
                Arrays.sort(sets);
                for (File set : sets) {
                    for (boolean area : new boolean[] {false, true}) {
                        String name = run + "-" + tag + "-" + (area ? "area-" : "plain-") + set.getName();
                        JSONArray results = recognize(recognizer, set, area);
                        try (FileOutputStream f = new FileOutputStream(new File(out, name))) {
                            f.write(results.toString().getBytes(StandardCharsets.UTF_8));
                        }
                        log("wrote " + name);
                    }
                }
                recognizer.close();
            } catch (Exception e) {
                log(tag + " failed: " + Log.getStackTraceString(e));
            }
        }
    }

    private JSONArray recognize(DigitalInkRecognizer recognizer, File set, boolean area) throws Exception {
        JSONArray samples = new JSONArray(new String(Files.readAllBytes(set.toPath()), StandardCharsets.UTF_8));
        JSONArray results = new JSONArray();
        for (int i = 0; i < samples.length(); i++) {
            JSONObject sample = samples.getJSONObject(i);
            JSONArray strokes = sample.getJSONArray("strokes");
            Ink.Builder ink = Ink.builder();
            float left = Float.MAX_VALUE, top = Float.MAX_VALUE, right = -Float.MAX_VALUE, bottom = -Float.MAX_VALUE;
            for (int s = 0; s < strokes.length(); s++) {
                JSONArray points = strokes.getJSONArray(s);
                Ink.Stroke.Builder stroke = Ink.Stroke.builder();
                for (int p = 0; p < points.length(); p++) {
                    JSONArray point = points.getJSONArray(p);
                    float x = (float) point.getDouble(0), y = (float) point.getDouble(1);
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                    top = Math.min(top, y);
                    bottom = Math.max(bottom, y);
                    stroke.addPoint(Ink.Point.create(x, y, point.getLong(3)));
                }
                ink.addStroke(stroke.build());
            }
            Ink built = ink.build();
            long start = System.nanoTime();
            var found = Tasks.await(area
                    ? recognizer.recognize(built, RecognitionContext.builder().setPreContext("")
                            .setWritingArea(new WritingArea(right - left, bottom - top)).build())
                    : recognizer.recognize(built)).getCandidates();
            double ms = (System.nanoTime() - start) / 1e6;
            JSONArray alternates = new JSONArray();
            for (int c = 0; c < Math.min(5, found.size()); c++) alternates.put(found.get(c).getText());
            results.put(new JSONObject()
                    .put("category", sample.getString("category"))
                    .put("style", sample.getString("style"))
                    .put("text", sample.getString("text"))
                    .put("rec", found.isEmpty() ? "" : found.get(0).getText())
                    .put("recAlternates", alternates)
                    .put("recMs", ms));
        }
        return results;
    }
}
