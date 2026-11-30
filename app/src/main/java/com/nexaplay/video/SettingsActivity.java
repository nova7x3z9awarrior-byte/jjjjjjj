package com.nexaplay.video;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.biometric.BiometricManager;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import java.util.ArrayList;

public class SettingsActivity extends AppCompatActivity {
    private PrefsManager prefs;
    private LinearLayout container;
    private LinearLayout currentSectionCard;
    private TextView tvSettingsEmpty;
    private final ArrayList<View> rows = new ArrayList<>();
    private final ArrayList<SectionHolder> sections = new ArrayList<>();

    private static final class SectionHolder {
        final View header;
        final LinearLayout card;
        final ArrayList<View> items = new ArrayList<>();
        SectionHolder(View header, LinearLayout card) {
            this.header = header;
            this.card = card;
        }
    }

    private final ActivityResultLauncher<Uri> safFolderLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), uri -> {
                if (uri == null) return;
                try {
                    getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) {}
                String name = resolveTreeDisplayName(uri);
                prefs.addSafFolder(uri.toString(), name);
                MainActivity.markLibraryDirty();
                buildRows();
                Toast.makeText(this, "Added folder: " + name, Toast.LENGTH_SHORT).show();
            });

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_settings);
        View root = findViewById(R.id.settingsRoot);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(sys.left, sys.top, sys.right, sys.bottom);
            return insets;
        });

        prefs = new PrefsManager(this);
        container = findViewById(R.id.settingsContainer);
        tvSettingsEmpty = findViewById(R.id.tvSettingsEmpty);
        findViewById(R.id.btnSettingsBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnResetSettings).setOnClickListener(v -> UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle("Reset Settings").setMessage("Restore all preferences to defaults?")
                .setPositiveButton("Reset", (d, w) -> {
                    prefs.resetAll();
                    MainActivity.markLibraryDirty();
                    buildRows();
                    Toast.makeText(this, "Reset complete", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)));

        ((EditText) findViewById(R.id.etSearchSettings)).addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                filterSettings(s.toString());
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        buildRows();
    }

    private void filterSettings(String rawQuery) {
        String q = rawQuery == null ? "" : rawQuery.toLowerCase().trim();
        int visibleCount = 0;
        for (SectionHolder sec : sections) {
            int secMatches = 0;
            View prevVisibleDivider = null;
            for (View child : sec.items) {
                Object tagObj = child.getTag();
                if ("DIVIDER".equals(tagObj)) {
                    child.setVisibility(View.GONE);
                    continue;
                }
                String tag = tagObj != null ? tagObj.toString().toLowerCase() : "";
                boolean match = q.isEmpty() || tag.contains(q);
                child.setVisibility(match ? View.VISIBLE : View.GONE);
                if (match) {
                    secMatches++;
                    visibleCount++;
                    if (prevVisibleDivider != null) prevVisibleDivider.setVisibility(View.VISIBLE);
                    int nextIdx = sec.items.indexOf(child) + 1;
                    prevVisibleDivider = (nextIdx < sec.items.size() && "DIVIDER".equals(sec.items.get(nextIdx).getTag()))
                            ? sec.items.get(nextIdx) : null;
                }
            }
            sec.header.setVisibility(secMatches > 0 ? View.VISIBLE : View.GONE);
            sec.card.setVisibility(secMatches > 0 ? View.VISIBLE : View.GONE);
        }
        tvSettingsEmpty.setVisibility(visibleCount == 0 ? View.VISIBLE : View.GONE);
    }

    private void buildRows() {
        container.removeAllViews();
        rows.clear();
        sections.clear();
        currentSectionCard = null;

        addH("CUSTOMIZATION & THEME");
        addC("Accent Color", new String[]{"Cobalt Blue (Default)", "Royal Violet", "Emerald Green", "Crimson Rose", "Warm Amber"}, prefs.getAccentIndex(), i -> {
            prefs.setAccentIndex(i);
            buildRows();
            Toast.makeText(this, "Accent color updated", Toast.LENGTH_SHORT).show();
        });
        addC("App Theme", new String[]{"System", "Light", "Obsidian Dark (Default)"}, prefs.getThemeMode(), i -> {
            prefs.setThemeMode(i);
            AppCompatDelegate.setDefaultNightMode(i == 1 ? AppCompatDelegate.MODE_NIGHT_NO : i == 2 ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        });
        addS("Show Resume Floating Button", "Quick-resume capsule on library", prefs.isShowResumeFab(), v -> prefs.raw().edit().putBoolean("show_resume_fab", v).apply());
        addS("Detailed Video Badges", "Show NEW, SRT, 4K, Completed & progress", prefs.isShowVideoBadges(), v -> prefs.raw().edit().putBoolean("show_video_badges", v).apply());
        addC("Grid Columns", new String[]{"2 Columns (Default)", "3 Columns"}, prefs.getGridColumns() == 3 ? 1 : 0, i -> prefs.raw().edit().putInt("grid_cols", i == 1 ? 3 : 2).apply());
        addS("Show Remaining Time", "Display -00:00 instead of total", prefs.isShowRemainingTime(), v -> prefs.raw().edit().putBoolean("show_rem_time", v).apply());
        addS("Show Clock With Controls", "Display current clock in player HUD", prefs.isShowPlayerClock(), v -> prefs.raw().edit().putBoolean("show_player_clock", v).apply());

        addH("PLAYBACK & AUDIO ENGINE");
        addC("Audio Output Engine", new String[]{"Auto (AudioTrack + Silent Warmup)", "OpenSL ES (Low Latency)", "AudioTrack Direct"}, prefs.getAudioOutputMode(), i -> prefs.setAudioOutputMode(i));
        addS("Anti-Pop Startup Fade-In", "Silent PCM pre-warm + cubic fade to eliminate startup click", prefs.isStartupFadeEnabled(), v -> prefs.setStartupFadeEnabled(v));
        addC("Default Decoder", new String[]{"Auto (HW for HD/10-bit HEVC)", "HW (Hardware MediaCodec)", "HW+ (Strict Hardware)", "SW (Software)"}, prefs.getDecoderMode(), i -> prefs.setDecoderMode(i));
        addS("Auto HW-to-SW Fallback", "Recover automatically if hardware decoder drops video frames", prefs.isAutoHwToSwFallback(), v -> prefs.raw().edit().putBoolean("auto_hw_sw_fallback", v).apply());
        String[] speedOpts = {"0.75x", "1.0x (Default)", "1.25x", "1.5x", "2.0x"};
        float[] speedVals = {0.75f, 1.0f, 1.25f, 1.5f, 2.0f};
        int speedIdx = 1;
        for (int i = 0; i < speedVals.length; i++) if (Math.abs(speedVals[i] - prefs.getDefaultSpeed()) < 0.05f) { speedIdx = i; break; }
        addC("Default Playback Speed", speedOpts, speedIdx, i -> prefs.setDefaultSpeed(speedVals[i]));
        addS("Pitch Preservation", "Keep natural voice tone when changing speed", prefs.isPitchPreserveSpeed(), v -> prefs.raw().edit().putBoolean("pitch_preserve", v).apply());
        int[] boostVals = {100, 125, 150, 175, 200};
        String[] boostOpts = {"100% (Default)", "125%", "150%", "175%", "200%"};
        addC("Default Volume Boost", boostOpts, idx(boostVals, prefs.getDefaultVolumeBoost()), i -> prefs.setDefaultVolumeBoost(boostVals[i]));
        String[] langCodes = {"", "en", "ur", "hi", "ar", "ja", "es"};
        String[] langLabels = {"System / None", "English (en)", "Urdu (ur)", "Hindi (hi)", "Arabic (ar)", "Japanese (ja)", "Spanish (es)"};
        int aLangIdx = 0;
        for (int i = 0; i < langCodes.length; i++) if (langCodes[i].equals(prefs.getPreferredAudioLang())) { aLangIdx = i; break; }
        addC("Preferred Audio Language", langLabels, aLangIdx, i -> prefs.setPreferredAudioLang(langCodes[i]));
        addS("Pause When Headphones Unplug", "Auto-pause on audio becoming noisy", prefs.isPauseOnNoisy(), v -> prefs.raw().edit().putBoolean("pause_on_noisy", v).apply());
        addS("Background Audio", "Continue audio when minimized", prefs.isBgAudioDefault(), v -> prefs.raw().edit().putBoolean("bg_audio", v).apply());
        addS("Audio Focus", "Pause when another app plays audio", prefs.isAudioFocus(), v -> prefs.raw().edit().putBoolean("audio_focus", v).apply());
        addS("Mono Audio Output", "Combine stereo channels to mono", prefs.isStereoMono(), v -> prefs.raw().edit().putBoolean("mono_audio", v).apply());
        addC("Sleep Timer Default Action", new String[]{"Pause Playback", "Pause & Close Player"}, prefs.getSleepTimerAction(), i -> prefs.setSleepTimerAction(i));

        addH("SUBTITLES");
        addS("Auto-Load Local Subtitles", "Detect matching .srt/.ass/.vtt files", prefs.isSubAutoLoad(), v -> prefs.raw().edit().putBoolean("sub_auto", v).apply());
        int sLangIdx = 0;
        for (int i = 0; i < langCodes.length; i++) if (langCodes[i].equals(prefs.getPreferredSubLang())) { sLangIdx = i; break; }
        addC("Preferred Subtitle Language", langLabels, sLangIdx, i -> prefs.setPreferredSubLang(langCodes[i]));
        addC("Subtitle Font Size", new String[]{"Small (14)", "Medium (20)", "Large (26)", "Extra Large (32)"}, idx(new int[]{14,20,26,32}, prefs.getSubSize()), i -> prefs.raw().edit().putInt("sub_size", new int[]{14,20,26,32}[i]).apply());
        int[] subColors = {0xFFFFFF, 0xFACC15, 0x38BDF8, 0x4ADE80};
        String[] subColorNames = {"White", "Yellow", "Cyan", "Green"};
        addC("Subtitle Color", subColorNames, idx(subColors, prefs.getSubColor()), i -> prefs.setSubColor(subColors[i]));
        int[] bgOps = {0, 110, 180, 235};
        addC("Subtitle Box Opacity", new String[]{"Off", "Light", "Medium", "Strong"}, idx(bgOps, prefs.getSubBgOpacity()), i -> prefs.setSubBgOpacity(bgOps[i]));
        addC("Subtitle Outline Thickness", new String[]{"None", "Thin", "Medium", "Thick"}, Math.min(3, prefs.getSubOutlineThickness()), i -> prefs.setSubOutlineThickness(i));
        addS("Subtitle Drop Shadow", "Render dark shadow behind text", prefs.isSubShadowEnabled(), v -> prefs.setSubShadowEnabled(v));
        addS("Bold Subtitle Text", "Use bold weight for subtitle font", prefs.isSubBold(), v -> prefs.setSubBold(v));
        String[] subEncs = {"UTF-8", "ISO-8859-1", "Windows-1256"};
        int subEncIdx = 0;
        String curEnc = prefs.getSubEncoding();
        for (int i = 0; i < subEncs.length; i++) if (subEncs[i].equals(curEnc)) { subEncIdx = i; break; }
        addC("Subtitle Encoding", subEncs, subEncIdx, i -> prefs.raw().edit().putString("sub_enc", subEncs[i]).apply());

        addH("CONTROLS & GESTURES");
        addC("Default Orientation", new String[]{"Auto (Match Video)", "Landscape", "Portrait", "System Sensor"}, prefs.getOrientationMode(), i -> prefs.raw().edit().putInt("orient_mode", i).apply());
        addC("Double-Tap Seek Interval", new String[]{"5s", "10s", "15s", "20s", "30s", "60s"}, idx(new int[]{5,10,15,20,30,60}, prefs.getSeekSec()), i -> prefs.raw().edit().putInt("seek_sec", new int[]{5,10,15,20,30,60}[i]).apply());
        addC("Swipe Seek Span", new String[]{"60s", "120s", "180s", "300s", "600s"}, idx(new int[]{60,120,180,300,600}, prefs.getSwipeSeekSpanSec()), i -> prefs.raw().edit().putInt("swipe_span_sec", new int[]{60,120,180,300,600}[i]).apply());
        addC("Auto-Hide Controls", new String[]{"2s", "4s", "6s", "10s"}, idx(new int[]{2000,4000,6000,10000}, prefs.getAutoHideMs()), i -> prefs.raw().edit().putInt("autohide_ms", new int[]{2000,4000,6000,10000}[i]).apply());
        addS("Resume Playback", "Continue from last saved position", prefs.isResumeEnabled(), v -> prefs.raw().edit().putBoolean("resume_play", v).apply());
        addS("Automatic Next Item", "Play next item in queue when finished", prefs.isAutoNext(), v -> prefs.raw().edit().putBoolean("auto_next", v).apply());
        addC("Volume Swipe Side", new String[]{"Left Side", "Right Side"}, prefs.getVolumeSide(), i -> { prefs.raw().edit().putInt("vol_side", i).putInt("bright_side", i == 0 ? 1 : 0).apply(); buildRows(); });
        addC("Brightness Swipe Side", new String[]{"Left Side", "Right Side"}, prefs.getBrightSide(), i -> { prefs.raw().edit().putInt("bright_side", i).putInt("vol_side", i == 0 ? 1 : 0).apply(); buildRows(); });
        addC("Volume / Brightness Sensitivity", new String[]{"Normal (1x)", "High (2.5x)", "Ultra (3.5x)"}, prefs.getVerticalSensitivity() < 1.5f ? 0 : prefs.getVerticalSensitivity() > 3.0f ? 2 : 1, i -> prefs.raw().edit().putFloat("v_sens", new float[]{1.0f, 2.5f, 3.5f}[i]).apply());
        float curPinch = prefs.getPinchSensitivity();
        int pinchIdx = curPinch < 1.3f ? 0 : curPinch < 2.0f ? 1 : curPinch < 3.0f ? 2 : 3;
        addC("Pinch to Zoom Sensitivity", new String[]{"Low (1x)", "Normal (1.6x)", "High (2.4x)", "Ultra (3.5x)"}, pinchIdx, i -> prefs.raw().edit().putFloat("pinch_sens", new float[]{1.0f, 1.6f, 2.4f, 3.5f}[i]).apply());
        float lpSpd = prefs.getLongPressSpeed();
        int lpIdx = lpSpd < 1.75f ? 0 : lpSpd > 2.5f ? 2 : 1;
        addC("Long-Press Fast Speed", new String[]{"1.5x", "2.0x (Default)", "3.0x"}, lpIdx, i -> prefs.raw().edit().putFloat("long_press_speed", new float[]{1.5f, 2.0f, 3.0f}[i]).apply());
        addS("Tap Show/Hide Controls", "Single tap player overlay", prefs.isGestureTap(), v -> prefs.raw().edit().putBoolean("g_tap", v).apply());
        addS("Double-Tap Seek/Play", "Left/Center/Right actions", prefs.isGestureDblTap(), v -> prefs.raw().edit().putBoolean("g_dbl", v).apply());
        addS("Horizontal Swipe Seek", "Drag left/right to seek", prefs.isGestureSwipeSeek(), v -> prefs.raw().edit().putBoolean("g_seek", v).apply());
        addS("Brightness Swipe", "Vertical brightness gesture", prefs.isGestureBright(), v -> prefs.raw().edit().putBoolean("g_bright", v).apply());
        addS("Volume Swipe", "Vertical volume gesture", prefs.isGestureVol(), v -> prefs.raw().edit().putBoolean("g_vol", v).apply());
        addS("Pinch to Zoom", "Scale video size", prefs.isGesturePinch(), v -> prefs.raw().edit().putBoolean("g_pinch", v).apply());
        addS("Long-Press Fast Speed Enabled", "Hold video to speed up temporarily", prefs.isGestureLongPress(), v -> prefs.raw().edit().putBoolean("g_long", v).apply());
        addS("Start Player with Kid Lock", "Lock controls automatically on playback start", prefs.isKidLockDefault(), v -> prefs.raw().edit().putBoolean("kid_lock_def", v).apply());

        addH("LIBRARY, SAF FOLDERS & PRIVACY");
        addS("Include Offline Audio Files", "Discover MP3, FLAC, M4A, AAC, WAV & Opus", prefs.isIncludeAudioFiles(), v -> { prefs.raw().edit().putBoolean("include_audio_files", v).apply(); MainActivity.markLibraryDirty(); });
        addC("Short Clip Threshold", new String[]{"Under 30s", "Under 60s (Default)", "Under 120s"}, idx(new int[]{30, 60, 120}, prefs.getShortClipMaxSec()), i -> prefs.raw().edit().putInt("short_clip_sec", new int[]{30, 60, 120}[i]).apply());
        addC("Long Clip Threshold", new String[]{"Over 10 min", "Over 20 min (Default)", "Over 45 min"}, idx(new int[]{10, 20, 45}, prefs.getLongClipMinMin()), i -> prefs.raw().edit().putInt("long_clip_min", new int[]{10, 20, 45}[i]).apply());
        addA("Add Custom Folder (SAF / SD Card)", "Pick any folder or external storage directory", () -> safFolderLauncher.launch(null));
        ArrayList<CustomFolderEntry> safFolders = prefs.getSafFolders();
        addA("Manage Added SAF Folders (" + safFolders.size() + ")", safFolders.isEmpty() ? "No custom SAF folders added" : "Tap to remove custom SAF folders", () -> showManageSafDialog(safFolders));
        addS("Show Hidden Files", "Include dot-prefixed folders", prefs.isShowHidden(), v -> { prefs.raw().edit().putBoolean("show_hidden", v).apply(); MainActivity.markLibraryDirty(); });
        addS("Show File Extensions", "Display .mp4 / .mkv / .flac", prefs.isShowExt(), v -> prefs.raw().edit().putBoolean("show_ext", v).apply());
        addA("Unhide All Hidden Folders", "Restore hidden library folders", () -> { prefs.clearExcludedFolders(); MainActivity.markLibraryDirty(); Toast.makeText(this, "Hidden folders restored", Toast.LENGTH_SHORT).show(); });
        addS("Biometric App Lock", "Require device biometric unlock when opening Suii Player", prefs.isAppLockEnabled(), v -> {
            if (v && BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) != BiometricManager.BIOMETRIC_SUCCESS) {
                Toast.makeText(this, "No biometric lock enrolled on this device", Toast.LENGTH_SHORT).show();
                prefs.setAppLockEnabled(false);
                buildRows();
            } else {
                prefs.setAppLockEnabled(v);
            }
        });
        addI("Offline Engine Info", "Suii Player v3.0 • 100% Offline • LibVLC + MediaCodec");
        addA("View Last Crash Log", "Check diagnostic engine log", () -> UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle("Last Crash Log").setMessage(prefs.getLastCrash()).setPositiveButton("OK", null)));
    }

    private void showManageSafDialog(ArrayList<CustomFolderEntry> safFolders) {
        if (safFolders.isEmpty()) {
            Toast.makeText(this, "No custom SAF folders added yet", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[safFolders.size()];
        for (int i = 0; i < safFolders.size(); i++) {
            labels[i] = "Remove: " + safFolders.get(i).displayName;
        }
        UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle("Custom SAF Folders")
                .setItems(labels, (d, w) -> {
                    CustomFolderEntry target = safFolders.get(w);
                    prefs.removeSafFolder(target.treeUri);
                    MainActivity.markLibraryDirty();
                    buildRows();
                    Toast.makeText(this, "Removed " + target.displayName, Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Close", null));
    }

    private String resolveTreeDisplayName(Uri treeUri) {
        try {
            String docId = DocumentsContract.getTreeDocumentId(treeUri);
            if (docId != null) {
                int colon = docId.indexOf(':');
                String sub = colon >= 0 ? docId.substring(colon + 1) : docId;
                int slash = sub.lastIndexOf('/');
                String name = slash >= 0 ? sub.substring(slash + 1) : sub;
                if (!name.trim().isEmpty()) return name.trim();
            }
        } catch (Exception ignored) {}
        String seg = treeUri.getLastPathSegment();
        return seg != null && !seg.isEmpty() ? seg : "SAF Folder";
    }

    private int idx(int[] a, int v) { for (int i = 0; i < a.length; i++) if (a[i] == v) return i; return 0; }

    private void addH(String t) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextColor(prefs.getAccentColor());
        tv.setTextSize(11.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(UiHelper.dp(this, 4), UiHelper.dp(this, 18), UiHelper.dp(this, 4), UiHelper.dp(this, 8));
        tv.setTag(t);
        container.addView(tv);
        rows.add(tv);

        currentSectionCard = new LinearLayout(this);
        currentSectionCard.setOrientation(LinearLayout.VERTICAL);
        currentSectionCard.setBackgroundResource(R.drawable.bg_card_dark);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        currentSectionCard.setLayoutParams(clp);
        container.addView(currentSectionCard);
        sections.add(new SectionHolder(tv, currentSectionCard));
    }

    private void appendRowToSection(View row) {
        SectionHolder cur = sections.get(sections.size() - 1);
        if (!cur.items.isEmpty()) {
            View div = new View(this);
            div.setBackgroundColor(0xFF222938);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, UiHelper.dp(this, 1));
            dlp.setMarginStart(UiHelper.dp(this, 16));
            dlp.setMarginEnd(UiHelper.dp(this, 16));
            div.setTag("DIVIDER");
            cur.card.addView(div, dlp);
            cur.items.add(div);
        }
        cur.card.addView(row);
        cur.items.add(row);
        rows.add(row);
    }

    private LinearLayout cardRow() {
        LinearLayout r = new LinearLayout(this);
        android.util.TypedValue tvAttr = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tvAttr, true);
        r.setBackgroundResource(tvAttr.resourceId);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(UiHelper.dp(this, 56));
        r.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        r.setPadding(UiHelper.dp(this, 16), UiHelper.dp(this, 12), UiHelper.dp(this, 16), UiHelper.dp(this, 12));
        return r;
    }

    private void addS(String t, String s, boolean def, java.util.function.Consumer<Boolean> cb) {
        int accent = prefs.getAccentColor();
        int accentSoft = prefs.getAccentSoftColor();
        LinearLayout r = cardRow();
        r.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
        clp.setMarginEnd(UiHelper.dp(this, 12));
        c.setLayoutParams(clp);
        TextView t1 = new TextView(this);
        t1.setText(t); t1.setTextColor(0xFFE8EDF5); t1.setTextSize(14.5f);
        TextView t2 = new TextView(this);
        t2.setText(s); t2.setTextColor(0xFF8C97AB); t2.setTextSize(12f);
        c.addView(t1); c.addView(t2);
        Switch sw = new Switch(this);
        sw.setChecked(def);
        sw.setThumbTintList(ColorStateList.valueOf(def ? accent : 0xFF8C97AB));
        sw.setTrackTintList(ColorStateList.valueOf(def ? accentSoft : 0xFF232A38));
        sw.setOnCheckedChangeListener((b, chk) -> {
            sw.setThumbTintList(ColorStateList.valueOf(chk ? accent : 0xFF8C97AB));
            sw.setTrackTintList(ColorStateList.valueOf(chk ? accentSoft : 0xFF232A38));
            cb.accept(chk);
        });
        r.addView(c); r.addView(sw);
        r.setTag(t + " " + s);
        appendRowToSection(r);
    }

    private void addC(String t, String[] o, int cur, java.util.function.IntConsumer cb) {
        int accent = prefs.getAccentColor();
        LinearLayout r = cardRow();
        r.setOrientation(LinearLayout.HORIZONTAL);
        TextView t1 = new TextView(this);
        t1.setText(t); t1.setTextColor(0xFFE8EDF5); t1.setTextSize(14.5f);
        LinearLayout.LayoutParams t1lp = new LinearLayout.LayoutParams(0, -2, 1f);
        t1lp.setMarginEnd(UiHelper.dp(this, 12));
        t1.setLayoutParams(t1lp);
        TextView t2 = new TextView(this);
        t2.setText(o[Math.max(0, Math.min(cur, o.length - 1))]);
        t2.setTextColor(accent); t2.setTextSize(12.5f); t2.setTypeface(Typeface.DEFAULT_BOLD);
        r.addView(t1); r.addView(t2);
        r.setTag(t + " " + t2.getText());
        r.setOnClickListener(v -> UiHelper.showDialog(UiHelper.dialogBuilder(this).setTitle(t).setItems(o, (d, w) -> {
            t2.setText(o[w]);
            cb.accept(w);
        })));
        appendRowToSection(r);
    }

    private void addA(String t, String s, Runnable a) {
        LinearLayout r = cardRow();
        r.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = new TextView(this);
        t1.setText(t); t1.setTextColor(0xFFE8EDF5); t1.setTextSize(14.5f);
        TextView t2 = new TextView(this);
        t2.setText(s); t2.setTextColor(prefs.getAccentColor()); t2.setTextSize(12f);
        r.addView(t1); r.addView(t2);
        r.setTag(t + " " + s);
        r.setOnClickListener(v -> a.run());
        appendRowToSection(r);
    }

    private void addI(String t, String s) {
        LinearLayout r = cardRow();
        r.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = new TextView(this);
        t1.setText(t); t1.setTextColor(0xFFE8EDF5); t1.setTextSize(14.5f);
        TextView t2 = new TextView(this);
        t2.setText(s); t2.setTextColor(0xFF8C97AB); t2.setTextSize(12f);
        r.addView(t1); r.addView(t2);
        r.setTag(t + " " + s);
        appendRowToSection(r);
    }
}
