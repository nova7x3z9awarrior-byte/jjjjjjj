package com.nexaplay.video;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

public class PrefsManager {
    private final SharedPreferences p;

    public PrefsManager(Context ctx) {
        p = ctx.getApplicationContext().getSharedPreferences("nexa_cfg", Context.MODE_PRIVATE);
    }

    public SharedPreferences raw() { return p; }
    public int getThemeMode() { return 2; }
    public void setThemeMode(int v) { p.edit().putInt("theme_mode", 2).apply(); }
    public int getOrientationMode() { return p.getInt("orient_mode", 0); }
    public int getVolumeSide() { return p.getInt("vol_side", 1); }
    public int getBrightSide() { return p.getInt("bright_side", 0); }
    public float getVerticalSensitivity() { return p.getFloat("v_sens", 2.5f); }
    public float getPinchSensitivity() { return p.getFloat("pinch_sens", 1.6f); }
    public static String sortScopeKey(FolderItem openFolder, int category) {
        if (openFolder != null && openFolder.name != null) return "F:" + openFolder.name;
        if (category > 0) return "C:" + category;
        return "__HOME__";
    }
    public int getSortMode() { return getSortMode("__HOME__"); }
    public boolean isSortAsc() { return isSortAsc("__HOME__"); }
    public void setSort(int m, boolean asc) { setSort("__HOME__", m, asc); }
    public int getSortMode(String scopeKey) {
        String key = (scopeKey == null || scopeKey.isEmpty()) ? "__HOME__" : scopeKey;
        return p.getInt("sort_m_" + key, 0);
    }
    public boolean isSortAsc(String scopeKey) {
        String key = (scopeKey == null || scopeKey.isEmpty()) ? "__HOME__" : scopeKey;
        return p.getBoolean("sort_a_" + key, true);
    }
    public void setSort(String scopeKey, int m, boolean asc) {
        String key = (scopeKey == null || scopeKey.isEmpty()) ? "__HOME__" : scopeKey;
        p.edit().putInt("sort_m_" + key, m).putBoolean("sort_a_" + key, asc).apply();
    }
    public float getDefaultSpeed() { return p.getFloat("def_speed", 1.0f); }
    public void setDefaultSpeed(float s) { p.edit().putFloat("def_speed", s).apply(); }
    public boolean isResumeEnabled() { return p.getBoolean("resume_play", true); }
    public boolean isAutoNext() { return p.getBoolean("auto_next", true); }
    public int getSeekSec() { return p.getInt("seek_sec", 10); }
    public int getSwipeSeekSpanSec() { return p.getInt("swipe_span_sec", 180); }
    public int getAutoHideMs() { return p.getInt("autohide_ms", 4000); }
    public int getDecoderMode() { return p.getInt("decoder_mode", 0); }
    public void setDecoderMode(int d) { p.edit().putInt("decoder_mode", d).apply(); }
    public boolean isBgAudioDefault() { return p.getBoolean("bg_audio", false); }
    public boolean isAudioFocus() { return p.getBoolean("audio_focus", true); }
    public boolean isStereoMono() { return p.getBoolean("mono_audio", false); }
    public boolean isSubAutoLoad() { return p.getBoolean("sub_auto", true); }
    public int getSubSize() { return p.getInt("sub_size", 20); }
    public String getSubEncoding() { return p.getString("sub_enc", "UTF-8"); }
    public boolean isGestureTap() { return p.getBoolean("g_tap", true); }
    public boolean isGestureDblTap() { return p.getBoolean("g_dbl", true); }
    public boolean isGestureSwipeSeek() { return p.getBoolean("g_seek", true); }
    public boolean isGestureBright() { return p.getBoolean("g_bright", true); }
    public boolean isGestureVol() { return p.getBoolean("g_vol", true); }
    public boolean isGesturePinch() { return p.getBoolean("g_pinch", true); }
    public boolean isGestureLongPress() { return p.getBoolean("g_long", true); }
    public boolean isGridView() { return p.getBoolean("grid_view", false); }
    public void setGridView(boolean g) { p.edit().putBoolean("grid_view", g).apply(); }
    public boolean isShowHidden() { return p.getBoolean("show_hidden", false); }
    public boolean isShowExt() { return p.getBoolean("show_ext", true); }
    public int getAccentIndex() { return 0; }
    public void setAccentIndex(int idx) { p.edit().putInt("accent_idx", 0).apply(); }
    public int getAccentColor() { return 0xFF4D8FF5; }
    public int getAccentSoftColor() { return 0xFF202D49; }
    public boolean isShowResumeFab() { return p.getBoolean("show_resume_fab", true); }
    public boolean isShowVideoBadges() { return p.getBoolean("show_video_badges", true); }
    public int getGridColumns() { return p.getInt("grid_cols", 2); }
    public boolean isShowRemainingTime() { return p.getBoolean("show_rem_time", true); }
    public void setShowRemainingTime(boolean v) { p.edit().putBoolean("show_rem_time", v).apply(); }
    public boolean isShowPlayerClock() { return p.getBoolean("show_player_clock", true); }

    // --- Audio Output & Reliability ---
    // 0 = Auto (AudioTrack + Session Warmup), 1 = OpenSL ES, 2 = AudioTrack Direct
    public int getAudioOutputMode() { return p.getInt("audio_output_mode", 0); }
    public void setAudioOutputMode(int m) { p.edit().putInt("audio_output_mode", m).apply(); }
    public boolean isStartupFadeEnabled() { return p.getBoolean("startup_fade_in", true); }
    public void setStartupFadeEnabled(boolean v) { p.edit().putBoolean("startup_fade_in", v).apply(); }
    public boolean isPauseOnNoisy() { return p.getBoolean("pause_on_noisy", true); }
    public boolean isPitchPreserveSpeed() { return p.getBoolean("pitch_preserve", true); }
    public float getLongPressSpeed() { return p.getFloat("long_press_speed", 2.0f); }
    public boolean isIncludeAudioFiles() { return false; }
    public boolean isAutoHwToSwFallback() { return p.getBoolean("auto_hw_sw_fallback", true); }
    public String getPreferredAudioLang() { return p.getString("pref_audio_lang", ""); }
    public void setPreferredAudioLang(String l) { p.edit().putString("pref_audio_lang", l == null ? "" : l).apply(); }
    public String getPreferredSubLang() { return p.getString("pref_sub_lang", ""); }
    public void setPreferredSubLang(String l) { p.edit().putString("pref_sub_lang", l == null ? "" : l).apply(); }
    public int getDefaultVolumeBoost() { return p.getInt("default_vol_boost", 100); }
    public void setDefaultVolumeBoost(int v) { p.edit().putInt("default_vol_boost", Math.max(100, Math.min(200, v))).apply(); }

    // --- Equalizer ---
    public int getEqPresetIndex() { return p.getInt("eq_preset_idx", 0); }
    public void setEqPresetIndex(int idx) { p.edit().putInt("eq_preset_idx", idx).apply(); }
    public float getEqPreAmp() { return p.getFloat("eq_preamp", 12f); }
    public void setEqPreAmp(float preAmp) { p.edit().putFloat("eq_preamp", preAmp).apply(); }
    public float[] getEqBandAmps(int bandCount) {
        float[] out = new float[Math.max(1, bandCount)];
        try {
            JSONArray arr = new JSONArray(p.getString("eq_custom_bands", "[]"));
            for (int i = 0; i < Math.min(out.length, arr.length()); i++) {
                out[i] = (float) arr.optDouble(i, 0.0);
            }
        } catch (Exception ignored) {}
        return out;
    }
    public void setEqBandAmps(float[] amps) {
        try {
            JSONArray arr = new JSONArray();
            if (amps != null) for (float f : amps) arr.put((double) f);
            p.edit().putString("eq_custom_bands", arr.toString()).apply();
        } catch (Exception ignored) {}
    }
    public ArrayList<String> getEqCustomPresetNames() {
        ArrayList<String> out = new ArrayList<>();
        try {
            JSONObject o = new JSONObject(p.getString("eq_saved_presets", "{}"));
            Iterator<String> it = o.keys();
            while (it.hasNext()) out.add(it.next());
        } catch (Exception ignored) {}
        return out;
    }
    public void saveEqCustomPreset(String name, float preAmp, float[] bands) {
        if (name == null || name.trim().isEmpty()) return;
        try {
            JSONObject root = new JSONObject(p.getString("eq_saved_presets", "{}"));
            JSONObject item = new JSONObject();
            item.put("pre", preAmp);
            JSONArray arr = new JSONArray();
            if (bands != null) for (float b : bands) arr.put(b);
            item.put("bands", arr);
            root.put(name.trim(), item);
            p.edit().putString("eq_saved_presets", root.toString()).apply();
        } catch (Exception ignored) {}
    }
    public float[] loadEqCustomPresetBands(String name, int bandCount, float[] outPreAmp) {
        float[] bands = new float[Math.max(1, bandCount)];
        try {
            JSONObject root = new JSONObject(p.getString("eq_saved_presets", "{}"));
            JSONObject item = root.optJSONObject(name);
            if (item != null) {
                if (outPreAmp != null && outPreAmp.length > 0) outPreAmp[0] = (float) item.optDouble("pre", 12.0);
                JSONArray arr = item.optJSONArray("bands");
                if (arr != null) for (int i = 0; i < Math.min(bands.length, arr.length()); i++) bands[i] = (float) arr.optDouble(i, 0.0);
            }
        } catch (Exception ignored) {}
        return bands;
    }
    public void deleteEqCustomPreset(String name) {
        try {
            JSONObject root = new JSONObject(p.getString("eq_saved_presets", "{}"));
            root.remove(name);
            p.edit().putString("eq_saved_presets", root.toString()).apply();
        } catch (Exception ignored) {}
    }

    // --- Subtitle Appearance ---
    public int getSubColor() { return p.getInt("sub_color", 0xFFFFFF); }
    public void setSubColor(int rgb) { p.edit().putInt("sub_color", rgb).apply(); }
    public int getSubBgOpacity() { return p.getInt("sub_bg_opacity", 110); }
    public void setSubBgOpacity(int op) { p.edit().putInt("sub_bg_opacity", Math.max(0, Math.min(255, op))).apply(); }
    public int getSubOutlineThickness() { return p.getInt("sub_outline", 2); }
    public void setSubOutlineThickness(int t) { p.edit().putInt("sub_outline", Math.max(0, Math.min(4, t))).apply(); }
    public boolean isSubShadowEnabled() { return p.getBoolean("sub_shadow", true); }
    public void setSubShadowEnabled(boolean v) { p.edit().putBoolean("sub_shadow", v).apply(); }
    public boolean isSubBold() { return p.getBoolean("sub_bold", false); }
    public void setSubBold(boolean v) { p.edit().putBoolean("sub_bold", v).apply(); }
    public int getSubBottomMargin() { return p.getInt("sub_margin", 36); }
    public void setSubBottomMargin(int m) { p.edit().putInt("sub_margin", Math.max(0, Math.min(180, m))).apply(); }

    // --- Video Adjustments & Deinterlace & Per-File Overrides ---
    public float getVideoBrightness() { return p.getFloat("vf_bright", 1.0f); }
    public float getVideoContrast() { return p.getFloat("vf_contrast", 1.0f); }
    public float getVideoSaturation() { return p.getFloat("vf_sat", 1.0f); }
    public float getVideoHue() { return p.getFloat("vf_hue", 0.0f); }
    public float getVideoGamma() { return p.getFloat("vf_gamma", 1.0f); }
    public int getDeinterlaceMode() { return p.getInt("vf_deinterlace", 0); } // 0 Off, 1 Auto, 2 On
    public void setVideoFilters(float bright, float contrast, float sat, float hue, float gamma, int deint) {
        p.edit().putFloat("vf_bright", bright)
                .putFloat("vf_contrast", contrast)
                .putFloat("vf_sat", sat)
                .putFloat("vf_hue", hue)
                .putFloat("vf_gamma", gamma)
                .putInt("vf_deinterlace", deint).apply();
    }
    public boolean hasActiveVideoFilters() {
        return Math.abs(getVideoBrightness() - 1.0f) > 0.02f
                || Math.abs(getVideoContrast() - 1.0f) > 0.02f
                || Math.abs(getVideoSaturation() - 1.0f) > 0.02f
                || Math.abs(getVideoHue()) > 1.0f
                || Math.abs(getVideoGamma() - 1.0f) > 0.02f
                || getDeinterlaceMode() != 0;
    }
    public int getFileDecoderMode(String path) {
        if (path == null) return -1;
        return p.getInt("fdec_" + path.hashCode(), -1);
    }
    public void setFileDecoderMode(String path, int mode) {
        if (path == null) return;
        if (mode < 0) p.edit().remove("fdec_" + path.hashCode()).apply();
        else p.edit().putInt("fdec_" + path.hashCode(), mode).apply();
    }

    // --- Privacy, Sleep, Library Filters ---
    public boolean isAppLockEnabled() { return p.getBoolean("app_lock_enabled", false); }
    public void setAppLockEnabled(boolean v) { p.edit().putBoolean("app_lock_enabled", v).apply(); }
    public boolean isKidLockDefault() { return p.getBoolean("kid_lock_def", false); }
    public int getSleepTimerAction() { return p.getInt("sleep_action", 0); } // 0 Pause, 1 Pause & Close
    public void setSleepTimerAction(int a) { p.edit().putInt("sleep_action", a).apply(); }
    public int getShortClipMaxSec() { return p.getInt("short_clip_sec", 60); }
    public int getLongClipMinMin() { return p.getInt("long_clip_min", 20); }

    public void savePosition(String path, long pos) {
        if (path == null) return;
        p.edit().putLong("pos_" + path.hashCode(), pos).apply();
        if (pos > 3000L) setCompleted(path, false);
    }

    public long getPosition(String path) {
        if (path == null) return 0L;
        return p.getLong("pos_" + path.hashCode(), 0);
    }

    public void markWatched(String path) {
        if (path == null) return;
        Set<String> s = new HashSet<>(p.getStringSet("watched", new HashSet<>()));
        s.add(path);
        p.edit().putStringSet("watched", s).apply();
    }

    public Set<String> getWatchedSnapshot() {
        Set<String> s = p.getStringSet("watched", null);
        return s == null ? new HashSet<>() : new HashSet<>(s);
    }

    public boolean isWatched(String path) {
        if (path == null) return false;
        Set<String> s = p.getStringSet("watched", null);
        return s != null && s.contains(path);
    }

    public void setCompleted(String path, boolean completed) {
        if (path == null) return;
        Set<String> s = new HashSet<>(p.getStringSet("completed_paths", new HashSet<>()));
        if (completed) {
            s.add(path);
            markWatched(path);
        } else {
            s.remove(path);
        }
        p.edit().putStringSet("completed_paths", s).apply();
    }

    public boolean isCompleted(String path) {
        if (path == null) return false;
        Set<String> s = p.getStringSet("completed_paths", null);
        return s != null && s.contains(path);
    }

    public Set<String> getCompletedSnapshot() {
        Set<String> s = p.getStringSet("completed_paths", null);
        return s == null ? new HashSet<>() : new HashSet<>(s);
    }

    public void saveLastPlayedEpoch(String path, long epochMs) {
        if (path == null) return;
        p.edit().putLong("lp_" + path.hashCode(), epochMs).apply();
    }

    public long getLastPlayedEpoch(String path) {
        if (path == null) return 0L;
        return p.getLong("lp_" + path.hashCode(), 0L);
    }

    // --- Bookmarks ---
    public ArrayList<BookmarkItem> getBookmarks(String path) {
        if (path == null) return new ArrayList<>();
        return parseBookmarksJson(p.getString("bm_" + path.hashCode(), "[]"));
    }

    public void addBookmark(String path, long posMs, String label) {
        if (path == null) return;
        ArrayList<BookmarkItem> list = getBookmarks(path);
        list.add(new BookmarkItem(Math.max(0L, posMs), label == null || label.trim().isEmpty() ? "Bookmark" : label.trim(), System.currentTimeMillis()));
        p.edit().putString("bm_" + path.hashCode(), serializeBookmarksJson(list)).apply();
    }

    public void updateBookmarkLabel(String path, int idx, String label) {
        if (path == null) return;
        ArrayList<BookmarkItem> list = getBookmarks(path);
        if (idx >= 0 && idx < list.size()) {
            list.get(idx).label = label == null || label.trim().isEmpty() ? "Bookmark" : label.trim();
            p.edit().putString("bm_" + path.hashCode(), serializeBookmarksJson(list)).apply();
        }
    }

    public void removeBookmark(String path, int idx) {
        if (path == null) return;
        ArrayList<BookmarkItem> list = getBookmarks(path);
        if (idx >= 0 && idx < list.size()) {
            list.remove(idx);
            p.edit().putString("bm_" + path.hashCode(), serializeBookmarksJson(list)).apply();
        }
    }

    static ArrayList<BookmarkItem> parseBookmarksJson(String raw) {
        ArrayList<BookmarkItem> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        try {
            int i = 0;
            int n = raw.length();
            while (i < n) {
                int objStart = raw.indexOf('{', i);
                if (objStart < 0) break;
                int objEnd = findMatchingBrace(raw, objStart);
                if (objEnd < 0) break;
                String obj = raw.substring(objStart + 1, objEnd);
                long pos = extractJsonLong(obj, "pos", 0L);
                String lbl = extractJsonString(obj, "lbl", "Bookmark");
                long at = extractJsonLong(obj, "at", 0L);
                out.add(new BookmarkItem(pos, lbl, at));
                i = objEnd + 1;
            }
        } catch (Exception ignored) {}
        return out;
    }

    static String serializeBookmarksJson(java.util.List<BookmarkItem> list) {
        StringBuilder sb = new StringBuilder("[");
        if (list != null) {
            boolean first = true;
            for (BookmarkItem b : list) {
                if (!first) sb.append(',');
                first = false;
                sb.append("{\"pos\":").append(b.positionMs)
                        .append(",\"lbl\":\"").append(escapeJsonString(b.label))
                        .append("\",\"at\":").append(b.createdAt).append('}');
            }
        }
        sb.append(']');
        return sb.toString();
    }

    private static int findMatchingBrace(String s, int openIdx) {
        boolean inQuotes = false;
        boolean escaped = false;
        for (int i = openIdx + 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (escaped) { escaped = false; continue; }
            if (c == '\\' && inQuotes) { escaped = true; continue; }
            if (c == '"') { inQuotes = !inQuotes; continue; }
            if (c == '}' && !inQuotes) return i;
        }
        return -1;
    }

    private static long extractJsonLong(String obj, String key, long def) {
        String pat = "\"" + key + "\"";
        int idx = obj.indexOf(pat);
        if (idx < 0) return def;
        int colon = obj.indexOf(':', idx + pat.length());
        if (colon < 0) return def;
        int start = colon + 1;
        while (start < obj.length() && Character.isWhitespace(obj.charAt(start))) start++;
        int end = start;
        while (end < obj.length() && (Character.isDigit(obj.charAt(end)) || obj.charAt(end) == '-')) end++;
        if (end <= start) return def;
        try { return Long.parseLong(obj.substring(start, end)); }
        catch (Exception e) { return def; }
    }

    private static String extractJsonString(String obj, String key, String def) {
        String pat = "\"" + key + "\"";
        int idx = obj.indexOf(pat);
        if (idx < 0) return def;
        int colon = obj.indexOf(':', idx + pat.length());
        if (colon < 0) return def;
        int q1 = obj.indexOf('"', colon + 1);
        if (q1 < 0) return def;
        StringBuilder sb = new StringBuilder();
        boolean esc = false;
        for (int i = q1 + 1; i < obj.length(); i++) {
            char c = obj.charAt(i);
            if (esc) {
                if (c == 'n') sb.append('\n');
                else if (c == 'r') sb.append('\r');
                else if (c == 't') sb.append('\t');
                else sb.append(c);
                esc = false;
            } else if (c == '\\') {
                esc = true;
            } else if (c == '"') {
                return sb.toString();
            } else {
                sb.append(c);
            }
        }
        return def;
    }

    private static String escapeJsonString(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') sb.append("\\\\");
            else if (c == '"') sb.append("\\\"");
            else if (c == '\n') sb.append("\\n");
            else if (c == '\r') sb.append("\\r");
            else if (c == '\t') sb.append("\\t");
            else sb.append(c);
        }
        return sb.toString();
    }

    // --- SAF Custom Folders ---
    public ArrayList<CustomFolderEntry> getSafFolders() {
        ArrayList<CustomFolderEntry> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(p.getString("saf_folders", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String u = o.optString("uri", "");
                String n = o.optString("name", "Folder");
                if (!u.isEmpty()) out.add(new CustomFolderEntry(u, n));
            }
        } catch (Exception ignored) {}
        return out;
    }

    public void addSafFolder(String treeUri, String displayName) {
        if (treeUri == null || treeUri.isEmpty()) return;
        ArrayList<CustomFolderEntry> list = getSafFolders();
        for (CustomFolderEntry e : list) if (treeUri.equals(e.treeUri)) return;
        list.add(new CustomFolderEntry(treeUri, displayName == null || displayName.isEmpty() ? "Custom Folder" : displayName));
        saveSafFolders(list);
    }

    public void removeSafFolder(String treeUri) {
        ArrayList<CustomFolderEntry> list = getSafFolders();
        for (int i = list.size() - 1; i >= 0; i--) {
            if (treeUri.equals(list.get(i).treeUri)) list.remove(i);
        }
        saveSafFolders(list);
    }

    private void saveSafFolders(ArrayList<CustomFolderEntry> list) {
        JSONArray arr = new JSONArray();
        for (CustomFolderEntry e : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("uri", e.treeUri);
                o.put("name", e.displayName);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        p.edit().putString("saf_folders", arr.toString()).apply();
    }

    public Set<String> getFavorites() {
        Set<String> s = p.getStringSet("favs", null);
        return s == null ? new HashSet<>() : new HashSet<>(s);
    }

    public void toggleFavorite(String path) {
        Set<String> s = getFavorites();
        if (s.contains(path)) s.remove(path); else s.add(path);
        p.edit().putStringSet("favs", s).apply();
    }

    public boolean isFavorite(String path) {
        if (path == null) return false;
        Set<String> s = p.getStringSet("favs", null);
        return s != null && s.contains(path);
    }

    public Set<String> getExcludedFolders() {
        return new HashSet<>(p.getStringSet("excluded", new HashSet<>()));
    }

    public void excludeFolder(String name) {
        Set<String> s = getExcludedFolders();
        s.add(name);
        p.edit().putStringSet("excluded", s).apply();
    }

    public void clearExcludedFolders() {
        p.edit().remove("excluded").apply();
    }

    public void addToPlaylist(String name, ArrayList<VideoItem> items) {
        try {
            JSONObject obj = new JSONObject(p.getString("playlists", "{}"));
            JSONArray arr = obj.optJSONArray(name);
            if (arr == null) arr = new JSONArray();
            HashSet<String> existing = new HashSet<>();
            for (int i = 0; i < arr.length(); i++) existing.add(arr.getString(i));
            for (VideoItem v : items) {
                if (v.path != null && !existing.contains(v.path)) {
                    arr.put(v.path);
                    existing.add(v.path);
                }
            }
            obj.put(name, arr);
            p.edit().putString("playlists", obj.toString()).apply();
        } catch (Exception ignored) {}
    }

    public void deletePlaylist(String name) {
        try {
            JSONObject obj = new JSONObject(p.getString("playlists", "{}"));
            obj.remove(name);
            p.edit().putString("playlists", obj.toString()).apply();
        } catch (Exception ignored) {}
    }

    public void removeFromPlaylist(String name, String path) {
        try {
            JSONObject obj = new JSONObject(p.getString("playlists", "{}"));
            JSONArray arr = obj.optJSONArray(name);
            if (arr == null) return;
            JSONArray next = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                String val = arr.getString(i);
                if (!val.equals(path)) next.put(val);
            }
            obj.put(name, next);
            p.edit().putString("playlists", obj.toString()).apply();
        } catch (Exception ignored) {}
    }

    public ArrayList<String> getPlaylistNames() {
        ArrayList<String> out = new ArrayList<>();
        try {
            JSONObject o = new JSONObject(p.getString("playlists", "{}"));
            Iterator<String> it = o.keys();
            while (it.hasNext()) out.add(it.next());
        } catch (Exception ignored) {}
        return out;
    }

    public ArrayList<String> getPlaylistPaths(String name) {
        ArrayList<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONObject(p.getString("playlists", "{}")).optJSONArray(name);
            if (a != null) for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) {}
        return out;
    }

    public void addHistory(String path, String title) {
        p.edit().putString("last_title", title).apply();
        saveLastPlayedEpoch(path, System.currentTimeMillis());
        String cur = p.getString("history", "");
        StringBuilder sb = new StringBuilder(path);
        int count = 1;
        for (String item : cur.split("\\|\\|")) {
            if (!item.isEmpty() && !item.equals(path) && count < 60) {
                sb.append("||").append(item);
                count++;
            }
        }
        p.edit().putString("history", sb.toString()).apply();
    }

    public String getLastTitle() { return p.getString("last_title", "Resume"); }

    public String[] getHistoryPaths() {
        String cur = p.getString("history", "");
        return cur.isEmpty() ? new String[0] : cur.split("\\|\\|");
    }

    public void setFolderLastVideo(String folderName, String path) {
        if (folderName == null || folderName.isEmpty() || path == null || path.isEmpty()) return;
        try {
            JSONObject obj = new JSONObject(p.getString("folder_last_video", "{}"));
            obj.put(folderName, path);
            p.edit().putString("folder_last_video", obj.toString()).apply();
        } catch (Exception ignored) {}
    }

    public String getFolderLastVideo(String folderName) {
        if (folderName == null || folderName.isEmpty()) return null;
        try {
            JSONObject obj = new JSONObject(p.getString("folder_last_video", "{}"));
            String val = obj.optString(folderName, "");
            return val.isEmpty() ? null : val;
        } catch (Exception ignored) {
            return null;
        }
    }

    public VideoItem resolveResumeTarget(FolderItem openFolder, java.util.List<VideoItem> allVideos) {
        String folderPath = openFolder != null ? getFolderLastVideo(openFolder.name) : null;
        return resolveResumeTarget(openFolder, folderPath, getHistoryPaths(), allVideos);
    }

    static VideoItem resolveResumeTarget(
            FolderItem openFolder,
            String folderLastPath,
            String[] historyPaths,
            java.util.List<VideoItem> allVideos) {
        if (openFolder != null) {
            if (folderLastPath != null) {
                for (VideoItem v : openFolder.videos) {
                    if (folderLastPath.equals(v.path)) return v;
                }
            }
            if (historyPaths != null) {
                for (String hp : historyPaths) {
                    for (VideoItem v : openFolder.videos) {
                        if (hp != null && hp.equals(v.path)) return v;
                    }
                }
            }
            return null;
        }
        if (allVideos == null || historyPaths == null) return null;
        for (String hp : historyPaths) {
            for (VideoItem v : allVideos) {
                if (hp != null && hp.equals(v.path)) return v;
            }
        }
        return null;
    }

    public static long computeResumeBackstepMs(long savedMs, long durationMs) {
        if (savedMs <= 3000L) return 0L;
        if (durationMs > 0L && savedMs >= durationMs - 2000L) return 0L;
        return savedMs > 5000L ? Math.max(0L, savedMs - 5000L) : savedMs;
    }

    public String getLastCrash() { return p.getString("last_crash", "No crashes recorded"); }
    public void resetAll() { p.edit().clear().apply(); }
}
