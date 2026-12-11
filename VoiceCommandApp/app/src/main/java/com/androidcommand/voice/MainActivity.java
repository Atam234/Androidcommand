package com.androidcommand.voice;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Setup screen: permissions, accessibility, phrases and sensitivity. */
public class MainActivity extends Activity {

    static final String EXTRA_AUTOSTART = "autostart";
    private static final int REQ_PERMS = 1;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView checklist;
    private TextView status;
    private EditText offInput;
    private EditText onInput;
    private EditText recordInput;
    private EditText videoInput;
    private SeekBar sensitivity;
    private TextView sensitivityLabel;
    private Switch enabledSwitch;

    private final Runnable refresher = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        requestPermissionsIfNeeded();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(refresher);
        if (Prefs.enabled(this) && hasMic()) {
            // The app is on screen, so Android always allows the start here.
            VoiceService.start(this, false);
        }
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresher);
        super.onPause();
    }

    // ---- UI ----

    private View buildUi() {
        int pad = dp(16);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        root.addView(title("Basher"));
        root.addView(text("Sabihin ang command na pang-OFF para i-lock at patayin ang screen, "
                + "at ang command na pang-ON para buksan ulit. Tuloy-tuloy itong nakikinig, "
                + "kahit naka-lock, at kusang babalik pagkatapos mag-restart ang cellphone."));

        root.addView(title("Mga kailangang i-setup"));
        checklist = text("");
        root.addView(checklist);
        root.addView(button("1. Payagan ang mikropono at notification", new View.OnClickListener() {
            @Override public void onClick(View v) { requestPermissionsIfNeeded(); }
        }));
        root.addView(button("2. Buksan ang Accessibility → Basher → ON", new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }
        }));
        root.addView(button("3. Huwag i-battery optimize (para hindi patayin)", new View.OnClickListener() {
            @Override public void onClick(View v) { requestBatteryExemption(); }
        }));

        root.addView(button("4. I-activate ang Device Admin (hindi basta ma-uninstall)", new View.OnClickListener() {
            @Override public void onClick(View v) { requestDeviceAdmin(); }
        }));
        root.addView(small("⚠️ Kung ayaw gumana ng \"Allow\" at may lumalabas na \"an app is obscuring "
                + "a permission request\": isara muna ang lumulutang na video (YouTube picture-in-picture), "
                + "chat head, screen filter / blue-light app o screen recorder, saka pindutin ulit ang Allow."));

        root.addView(title("Mga command"));
        root.addView(text("Command para i-OFF / i-lock:"));
        offInput = input(Prefs.offPhrase(this));
        root.addView(offInput);
        root.addView(text("Command para i-ON / buksan:"));
        onInput = input(Prefs.onPhrase(this));
        root.addView(onInput);
        root.addView(text("Command para mag-RECORD ng audio (ulitin para itigil):"));
        recordInput = input(Prefs.recordPhrase(this));
        root.addView(recordInput);
        root.addView(text("Command para mag-VIDEO sa back camera (ulitin para itigil):"));
        videoInput = input(Prefs.videoPhrase(this));
        root.addView(videoInput);
        root.addView(small("Isang salita lang tulad ng \"R\" o \"V\" ay hindi maaasahan ng AI, "
                + "kaya ginawang \"record\" at \"video\". Palitan kung gusto, pero gumamit ng "
                + "English na salitang kilala. Iwan nang blangko ang record o video kung ayaw gamitin."));
        root.addView(small("May AI (offline, walang internet) na sumusuri sa boses. Sinusunod lang ang "
                + "command kapag buo at malinaw mong sinabi ang buong salita at sigurado ang AI. "
                + "Hindi ito nagre-react sa ingay, musika o TV. English na salita lang. "
                + "Mas maaasahan ang dalawang salita (hal. \"phone off\") kaysa \"off\" lang."));

        sensitivityLabel = text("");
        root.addView(sensitivityLabel);
        sensitivity = new SeekBar(this);
        sensitivity.setMax(9);
        sensitivity.setProgress(Prefs.sensitivity(this) - 1);
        sensitivity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) { updateSensitivityLabel(); }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        root.addView(sensitivity);
        updateSensitivityLabel();
        root.addView(button("I-save ang mga command", new View.OnClickListener() {
            @Override public void onClick(View v) { save(); }
        }));

        root.addView(title("Status"));
        enabledSwitch = new Switch(this);
        enabledSwitch.setText("Naka-on ang pakikinig");
        enabledSwitch.setChecked(Prefs.enabled(this));
        enabledSwitch.setOnCheckedChangeListener((b, checked) -> {
            Prefs.setEnabled(this, checked);
            if (checked) VoiceService.start(this, false); else VoiceService.stop(this);
        });
        root.addView(enabledSwitch);
        Switch soundSwitch = new Switch(this);
        soundSwitch.setText("Tunog kapag sumunod (OFF: pababang beep, ON: pataas na beep)");
        soundSwitch.setChecked(Prefs.sound(this));
        soundSwitch.setOnCheckedChangeListener((b, checked) -> Prefs.setSound(this, checked));
        root.addView(soundSwitch);
        Switch vibrateSwitch = new Switch(this);
        vibrateSwitch.setText("Vibrate kapag sumunod");
        vibrateSwitch.setChecked(Prefs.vibrate(this));
        vibrateSwitch.setOnCheckedChangeListener((b, checked) -> Prefs.setVibrate(this, checked));
        root.addView(vibrateSwitch);
        root.addView(small("Sa media volume tumutunog ang beep, kaya huwag itong i-zero."));
        root.addView(button("Subukan ang tunog ng OFF", new View.OnClickListener() {
            @Override public void onClick(View v) { Feedback.off(MainActivity.this); }
        }));
        root.addView(button("Subukan ang tunog ng ON", new View.OnClickListener() {
            @Override public void onClick(View v) { Feedback.on(MainActivity.this); }
        }));
        status = text("");
        root.addView(status);

        root.addView(button("Subukan: i-lock ngayon", new View.OnClickListener() {
            @Override public void onClick(View v) {
                Feedback.off(MainActivity.this);
                if (!CommandAccessibilityService.lockScreen()
                        && !AdminReceiver.lockNow(MainActivity.this)) {
                    Feedback.error(MainActivity.this);
                    toast("I-on muna ang Accessibility (hakbang 2) o Device Admin (hakbang 4)");
                }
            }
        }));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        return scroll;
    }

    private void refresh() {
        StringBuilder sb = new StringBuilder();
        sb.append(hasMic() ? "✅ " : "❌ ").append("Mikropono\n");
        sb.append(CommandAccessibilityService.isRunning() ? "✅ " : "❌ ")
                .append("Accessibility (para sa lock at auto-start pagka-restart)\n");
        PowerManager pm = getSystemService(PowerManager.class);
        boolean cam = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        sb.append(cam ? "✅ " : "⚠️ ").append("Camera (para sa video command)\n");
        sb.append(pm.isIgnoringBatteryOptimizations(getPackageName()) ? "✅ " : "⚠️ ")
                .append("Hindi naka-battery optimize\n");
        sb.append(AdminReceiver.isActive(this) ? "✅ " : "⚠️ ")
                .append("Device Admin (proteksyon sa uninstall)");
        checklist.setText(sb.toString());
        status.setText(VoiceService.lastStatus);
    }

    private void save() {
        String off = Prefs.normalize(offInput.getText().toString());
        String on = Prefs.normalize(onInput.getText().toString());
        String record = Prefs.normalize(recordInput.getText().toString());
        String video = Prefs.normalize(videoInput.getText().toString());
        if (off.isEmpty() || on.isEmpty()) {
            toast("Lagyan ng salita ang OFF at ON");
            return;
        }
        List<String> all = new ArrayList<>();
        all.add(off); all.add(on);
        if (!record.isEmpty()) all.add(record);
        if (!video.isEmpty()) all.add(video);
        for (int i = 0; i < all.size(); i++) {
            for (int j = i + 1; j < all.size(); j++) {
                if (all.get(i).equals(all.get(j))) {
                    toast("Dapat magkakaiba ang mga command: \"" + all.get(i) + "\" ay paulit.");
                    return;
                }
            }
        }
        try {
            List<String> unknown = new ArrayList<>();
            for (String phrase : all) unknown.addAll(VoiceEngine.unknownWords(this, phrase));
            if (!unknown.isEmpty()) {
                toast("Hindi kilalang salita: " + unknown + ". Gumamit ng English na salita.");
                return;
            }
        } catch (Exception e) {
            toast("Error: " + e.getMessage());
            return;
        }
        Prefs.save(this, off, on, record, video, sensitivity.getProgress() + 1);
        if (Prefs.enabled(this)) VoiceService.start(this, true);
        toast("Na-save");
    }

    private void updateSensitivityLabel() {
        int level = sensitivity.getProgress() + 1;
        sensitivityLabel.setText("Sensitivity: " + level + " / 10  (kailangang "
                + Math.round(VoiceEngine.confidenceFor(level) * 100) + "% sigurado ang AI). "
                + "Taasan kung hindi ka marinig, ibaba kung may mali pang trigger.");
    }

    // ---- Permissions ----

    private boolean hasMic() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestPermissionsIfNeeded() {
        List<String> perms = new ArrayList<>();
        if (!hasMic()) perms.add(Manifest.permission.RECORD_AUDIO);
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.CAMERA);
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!perms.isEmpty()) requestPermissions(perms.toArray(new String[0]), REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (hasMic() && Prefs.enabled(this)) VoiceService.start(this, false);
        refresh();
    }

    private void requestDeviceAdmin() {
        if (AdminReceiver.isActive(this)) {
            toast("Naka-activate na");
            return;
        }
        Intent i = new Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                        AdminReceiver.component(this))
                .putExtra(android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "Para ma-lock ng Basher ang screen at hindi ito basta ma-uninstall.");
        startActivity(i);
    }

    private void requestBatteryExemption() {
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm.isIgnoringBatteryOptimizations(getPackageName())) {
            toast("Ayos na ito");
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    // ---- Small view helpers ----

    private TextView title(String s) {
        TextView t = text(s);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(18);
        t.setPadding(0, dp(16), 0, dp(4));
        return t;
    }

    private TextView text(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(15);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private TextView small(String s) {
        TextView t = text(s);
        t.setTextSize(13);
        return t;
    }

    private EditText input(String value) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        return e;
    }

    private Button button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
