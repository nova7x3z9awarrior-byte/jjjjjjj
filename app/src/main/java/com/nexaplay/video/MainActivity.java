package com.nexaplay.video;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.widget.SearchView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {
    private RecyclerView recyclerView;
    private AppBarLayout appBarLayout;
    private TextView tvTopTitle, tvEmpty, tvSelectedCount, tvAllFoldersDrop, tvResumeTitle, tvNavVideo, tvNavSettings, tvCountSummary, tvChipRecentlyAdded;
    private ImageView btnBackMain, ivBrandLogo, btnViewToggle, ivNavVideo, ivNavSettings;
    private SearchView searchView;
    private ProgressBar scanProgressBar;
    private LinearLayout multiSelectBar, fabResumePill, emptyContainer, chipRecentlyAdded, chipRecent, chipFavs, chipPlaylist;
    private View chipBar, subFilterBar, mainRoot, settingsTabPanel, homeCoordinator, collapsibleHeader;
    private PrefsManager prefs;
    private VaultManager vaultManager;
    private Typeface brandTypeface, regularTitleTypeface;
    private final ExecutorService scanExec = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile boolean scanRunning = false;
    private boolean searchHasText = false, sortAsc = true;
    private Boolean lastIsGrid = null;
    private int lastGridCols = -1;
    private String lastRenderKey = null, pendingRestoreFolderName = null;
    private boolean currentHeaderExpanded = true;
    private final HashMap<String, Parcelable> scrollStates = new HashMap<>();
    private final HashMap<String, Boolean> headerExpandedStates = new HashMap<>();
    private static volatile boolean libraryLoaded = false, cacheNeedsOrientationRefresh = false;
    private static final ArrayList<FolderItem> cachedFolders = new ArrayList<>();
    private static final ArrayList<VideoItem> cachedVideos = new ArrayList<>();
    private final ArrayList<FolderItem> allFolders = new ArrayList<>(), filteredFolders = new ArrayList<>();
    private final ArrayList<VideoItem> allVideos = new ArrayList<>(), currentVideos = new ArrayList<>(), filteredVideos = new ArrayList<>();
    private final HashSet<String> selectedPaths = new HashSet<>();
    private FolderItem openFolder = null;
    private int category = 0, navMode = 0, sortMode = 0;
    private String activePlaylist = null;

    public static ArrayList<FolderItem> getCachedFolders(Context ctx) {
        synchronized (cachedFolders) {
            if (cachedFolders.isEmpty()) loadCacheFromDisk(ctx);
            return new ArrayList<>(cachedFolders);
        }
    }

    public static void markLibraryDirty() { libraryLoaded = false; }

    @Override protected void onCreate(Bundle savedInstanceState) {
        prefs = new PrefsManager(this);
        sortMode = prefs.getSortMode();
        sortAsc = prefs.isSortAsc();
        int m = prefs.getThemeMode();
        AppCompatDelegate.setDefaultNightMode(m == 1 ? AppCompatDelegate.MODE_NIGHT_NO : m == 2 ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_main);
        vaultManager = new VaultManager(this);

        mainRoot = findViewById(R.id.mainRoot);
        homeCoordinator = findViewById(R.id.homeCoordinator);
        appBarLayout = findViewById(R.id.appBarLayout);
        collapsibleHeader = findViewById(R.id.collapsibleHeader);
        recyclerView = findViewById(R.id.recyclerView);
        tvTopTitle = findViewById(R.id.tvTopTitle);
        tvEmpty = findViewById(R.id.tvEmpty);
        emptyContainer = findViewById(R.id.emptyContainer);
        tvSelectedCount = findViewById(R.id.tvSelectedCount);
        tvCountSummary = findViewById(R.id.tvCountSummary);
        btnBackMain = findViewById(R.id.btnBackMain);
        ivBrandLogo = findViewById(R.id.ivBrandLogo);
        searchView = findViewById(R.id.searchView);
        scanProgressBar = findViewById(R.id.scanProgressBar);
        multiSelectBar = findViewById(R.id.multiSelectBar);
        settingsTabPanel = findViewById(R.id.settingsTabPanel);
        chipBar = findViewById(R.id.chipBar);
        subFilterBar = findViewById(R.id.subFilterBar);
        chipRecentlyAdded = findViewById(R.id.chipRecentlyAdded);
        tvChipRecentlyAdded = findViewById(R.id.tvChipRecentlyAdded);
        chipRecent = findViewById(R.id.chipRecent);
        chipFavs = findViewById(R.id.chipFavs);
        chipPlaylist = findViewById(R.id.chipPlaylist);
        tvAllFoldersDrop = findViewById(R.id.tvAllFoldersDrop);
        btnViewToggle = findViewById(R.id.btnViewToggle);
        fabResumePill = findViewById(R.id.fabResumePill);
        tvResumeTitle = findViewById(R.id.tvResumeTitle);
        ivNavVideo = findViewById(R.id.ivNavVideo);
        ivNavSettings = findViewById(R.id.ivNavSettings);
        tvNavVideo = findViewById(R.id.tvNavVideo);
        tvNavSettings = findViewById(R.id.tvNavSettings);

        try { brandTypeface = ResourcesCompat.getFont(this, R.font.outfit); } catch (Exception ignored) {}
        try { regularTitleTypeface = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans); } catch (Exception ignored) {}
        if (brandTypeface == null) brandTypeface = Typeface.DEFAULT_BOLD;
        if (regularTitleTypeface == null) regularTitleTypeface = Typeface.DEFAULT;

        ViewCompat.setOnApplyWindowInsetsListener(mainRoot, (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(sys.left, sys.top, sys.right, sys.bottom);
            return insets;
        });

        recyclerView.setHasFixedSize(true);
        recyclerView.setItemViewCacheSize(24);
        if (appBarLayout != null) {
            appBarLayout.addOnOffsetChangedListener((ab, offset) -> currentHeaderExpanded = (offset == 0));
        }
        styleSearchView();

        btnBackMain.setOnClickListener(v -> {
            saveCurrentScrollState();
            if (searchView.getVisibility() == View.VISIBLE || searchHasText) closeSearch();
            openFolder = null;
            category = 0;
            renderLocal();
        });
        btnViewToggle.setOnClickListener(v -> {
            prefs.setGridView(!prefs.isGridView());
            renderLocal();
        });
        findViewById(R.id.btnSort).setOnClickListener(v -> showSortSheet());
        findViewById(R.id.btnSearch).setOnClickListener(v -> toggleSearch());
        findViewById(R.id.btnTopMore).setOnClickListener(this::showTopMoreMenu);
        tvAllFoldersDrop.setOnClickListener(v -> {
            PopupMenu pm = UiHelper.popupMenu(this, v);
            pm.getMenu().add(0, 0, 0, "All folders");
            pm.getMenu().add(0, 1, 1, "All videos");
            pm.getMenu().add(0, 5, 2, "Recently added");
            pm.setOnMenuItemClickListener(mi -> { category = mi.getItemId(); openFolder = null; renderLocal(); return true; });
            pm.show();
        });

        chipRecentlyAdded.setOnClickListener(v -> {
            closeSearch();
            openFolder = null;
            category = (category == 5) ? 0 : 5;
            renderLocal();
        });
        chipRecent.setOnClickListener(v -> {
            closeSearch();
            openFolder = null;
            category = (category == 2) ? 0 : 2;
            renderLocal();
        });
        findViewById(R.id.chipPrivate).setOnClickListener(v -> startActivity(new Intent(this, VaultActivity.class)));
        chipFavs.setOnClickListener(v -> {
            closeSearch();
            openFolder = null;
            category = (category == 3) ? 0 : 3;
            renderLocal();
        });
        chipPlaylist.setOnClickListener(v -> openPlaylistPicker());
        findViewById(R.id.btnTabVault).setOnClickListener(v -> startActivity(new Intent(this, VaultActivity.class)));
        findViewById(R.id.btnTabSettings).setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));

        searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override public boolean onQueryTextSubmit(String q) { filterList(q); return true; }
            @Override public boolean onQueryTextChange(String q) {
                if (q != null && !q.isEmpty()) { searchHasText = true; filterList(q); }
                else { filterList(""); if (searchHasText) closeSearch(); }
                return true;
            }
        });
        searchView.setOnCloseListener(() -> { closeSearch(); return true; });
        setupMultiSelect();
        fabResumePill.setOnClickListener(v -> resumeLast());
        findViewById(R.id.navVideoTab).setOnClickListener(v -> {
            if (navMode != 0) {
                navMode = 0;
                renderLocal();
                animateNavPill(ivNavVideo);
            }
        });
        findViewById(R.id.navSettingsTab).setOnClickListener(v -> {
            if (navMode != 1) {
                closeSearch();
                showSettingsTab();
                animateNavPill(ivNavSettings);
            }
        });

        if (savedInstanceState != null) {
            category = savedInstanceState.getInt("saved_category", 0);
            navMode = savedInstanceState.getInt("saved_nav_mode", 0);
            activePlaylist = savedInstanceState.getString("saved_active_playlist", null);
            pendingRestoreFolderName = savedInstanceState.getString("saved_open_folder", null);
            Bundle scrollBundle = savedInstanceState.getBundle("saved_scroll_states");
            if (scrollBundle != null) {
                for (String k : scrollBundle.keySet()) {
                    Parcelable st = scrollBundle.getParcelable(k);
                    if (st != null) scrollStates.put(k, st);
                }
            }
            Bundle hdrBundle = savedInstanceState.getBundle("saved_header_states");
            if (hdrBundle != null) {
                for (String k : hdrBundle.keySet()) {
                    headerExpandedStates.put(k, hdrBundle.getBoolean(k, true));
                }
            }
        }

        updateLayoutManager();
        if (!libraryLoaded) loadCacheFromDisk(this);
        if (libraryLoaded) {
            synchronized (cachedFolders) { allFolders.addAll(cachedFolders); allVideos.addAll(cachedVideos); }
            restorePendingFolderIfReady();
            if (navMode == 1) showSettingsTab();
            else renderLocal();
            if (hasPerm()) loadVideos(true);
        } else checkPerms();
    }

    private void styleSearchView() {
        EditText et = searchView.findViewById(androidx.appcompat.R.id.search_src_text);
        if (et != null) {
            et.setTextColor(0xFFF3F4F6);
            et.setHintTextColor(0xFF6B7280);
            et.setTextSize(14f);
        }
        ImageView closeBtn = searchView.findViewById(androidx.appcompat.R.id.search_close_btn);
        if (closeBtn != null) closeBtn.setColorFilter(0xFF9CA3AF);
        ImageView magIcon = searchView.findViewById(androidx.appcompat.R.id.search_mag_icon);
        if (magIcon != null) magIcon.setColorFilter(0xFF9CA3AF);
    }

    private void toggleSearch() {
        if (searchView.getVisibility() == View.VISIBLE) {
            closeSearch();
        } else {
            if (appBarLayout != null) appBarLayout.setExpanded(true, true);
            searchHasText = false;
            searchView.setVisibility(View.VISIBLE);
            searchView.setIconified(false);
            searchView.requestFocus();
        }
    }

    private void animateNavPill(View pill) {
        if (pill == null) return;
        pill.animate().cancel();
        pill.setScaleX(0.84f);
        pill.setScaleY(0.88f);
        pill.setAlpha(0.75f);
        pill.animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(180)
                .setInterpolator(new OvershootInterpolator(1.6f))
                .start();
    }

    private void applyCustomAccent() {
        int accent = prefs.getAccentColor();
        int accentSoft = prefs.getAccentSoftColor();
        GradientDrawable fabBg = new GradientDrawable();
        fabBg.setColor(accent);
        fabBg.setCornerRadius(UiHelper.dp(this, 24));
        fabResumePill.setBackground(fabBg);
        scanProgressBar.setIndeterminateTintList(ColorStateList.valueOf(accent));
        multiSelectBar.setBackgroundColor(accentSoft);
        ((TextView) findViewById(R.id.btnBatchFav)).setTextColor(accent);
        ((TextView) findViewById(R.id.btnBatchPlaylist)).setTextColor(accent);
        ((TextView) findViewById(R.id.btnBatchVault)).setTextColor(accent);
        ImageView tabVaultIcon = findViewById(R.id.ivTabVaultIcon);
        ImageView tabSettingsIcon = findViewById(R.id.ivTabSettingsIcon);
        if (tabVaultIcon != null) tabVaultIcon.setImageTintList(ColorStateList.valueOf(accent));
        if (tabSettingsIcon != null) tabSettingsIcon.setImageTintList(ColorStateList.valueOf(accent));

        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(accentSoft);
        pillBg.setCornerRadius(UiHelper.dp(this, 14));
        if (navMode == 0) {
            ivNavVideo.setBackground(pillBg);
            ivNavSettings.setBackground(null);
        } else {
            ivNavSettings.setBackground(pillBg);
            ivNavVideo.setBackground(null);
        }
    }

    private void showTopMoreMenu(View v) {
        PopupMenu pm = UiHelper.popupMenu(this, v);
        if (navMode == 0 && (openFolder != null || category > 1)) {
            pm.getMenu().add(0, 4, 0, "Search");
        }
        if (navMode == 0) {
            pm.getMenu().add(0, 1, 1, "Select videos");
        }
        pm.getMenu().add(0, 3, 2, "Settings");
        pm.setOnMenuItemClickListener(m -> {
            if (m.getItemId() == 4) {
                toggleSearch();
            } else if (m.getItemId() == 1) {
                if (openFolder == null && category == 0) { category = 1; renderLocal(); }
                if (!filteredVideos.isEmpty()) { selectedPaths.add(filteredVideos.get(0).path); updateBatchBar(); }
            } else if (m.getItemId() == 3) {
                startActivity(new Intent(this, SettingsActivity.class));
            }
            return true;
        });
        pm.show();
    }

    private void openPlaylistPicker() {
        ArrayList<String> names = prefs.getPlaylistNames();
        androidx.appcompat.app.AlertDialog.Builder b = UiHelper.dialogBuilder(this);
        b.setTitle("Playlists");
        if (names.isEmpty()) {
            b.setMessage("No playlists yet. Create one or add videos from any video's menu.");
        } else {
            b.setItems(names.toArray(new String[0]), (d, w) -> {
                activePlaylist = names.get(w);
                category = 4;
                openFolder = null;
                renderLocal();
            });
            b.setNeutralButton("Manage", (d, w) -> managePlaylistsDialog(names));
        }
        b.setPositiveButton("New Playlist", (d, w) -> {
            EditText et = UiHelper.styledInput(this, "Playlist name", null);
            UiHelper.showDialog(UiHelper.dialogBuilder(this)
                    .setTitle("Create Playlist")
                    .setView(UiHelper.wrapDialogInput(this, et))
                    .setPositiveButton("Create", (d2, w2) -> {
                        String n = et.getText().toString().trim();
                        if (!n.isEmpty()) {
                            prefs.addToPlaylist(n, new ArrayList<>());
                            activePlaylist = n;
                            category = 4;
                            openFolder = null;
                            renderLocal();
                        }
                    })
                    .setNegativeButton("Cancel", null));
        });
        b.setNegativeButton("Close", null);
        UiHelper.showDialog(b);
    }

    private void managePlaylistsDialog(ArrayList<String> names) {
        UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle("Delete Playlist")
                .setItems(names.toArray(new String[0]), (d, w) -> {
                    String victim = names.get(w);
                    prefs.deletePlaylist(victim);
                    if (victim.equals(activePlaylist)) { activePlaylist = null; category = 0; }
                    renderLocal();
                    Toast.makeText(this, "Deleted " + victim, Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null));
    }

    private void closeSearch() {
        boolean wasActive = searchHasText || searchView.getVisibility() == View.VISIBLE;
        searchHasText = false;
        searchView.setQuery("", false);
        searchView.clearFocus();
        searchView.setVisibility(View.GONE);
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(searchView.getWindowToken(), 0);
        if (wasActive) filterList("");
    }

    @Override protected void onPause() {
        super.onPause();
        saveCurrentScrollState();
    }

    @Override protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        saveCurrentScrollState();
        outState.putInt("saved_category", category);
        outState.putInt("saved_nav_mode", navMode);
        outState.putString("saved_active_playlist", activePlaylist);
        outState.putString("saved_open_folder", openFolder != null ? openFolder.name : pendingRestoreFolderName);
        Bundle scrollBundle = new Bundle();
        for (MapEntryHelperEntry entryKey : wrapScrollEntries()) {
            scrollBundle.putParcelable(entryKey.key, entryKey.state);
        }
        outState.putBundle("saved_scroll_states", scrollBundle);
        Bundle hdrBundle = new Bundle();
        for (String k : headerExpandedStates.keySet()) {
            Boolean v = headerExpandedStates.get(k);
            if (v != null) hdrBundle.putBoolean(k, v);
        }
        outState.putBundle("saved_header_states", hdrBundle);
    }

    private static final class MapEntryHelperEntry {
        final String key;
        final Parcelable state;
        MapEntryHelperEntry(String key, Parcelable state) { this.key = key; this.state = state; }
    }

    private ArrayList<MapEntryHelperEntry> wrapScrollEntries() {
        ArrayList<MapEntryHelperEntry> list = new ArrayList<>();
        for (String k : scrollStates.keySet()) {
            Parcelable st = scrollStates.get(k);
            if (st != null) list.add(new MapEntryHelperEntry(k, st));
        }
        return list;
    }

    private void restorePendingFolderIfReady() {
        if (pendingRestoreFolderName == null) return;
        for (FolderItem f : allFolders) {
            if (pendingRestoreFolderName.equals(f.name)) {
                openFolder = f;
                pendingRestoreFolderName = null;
                break;
            }
        }
    }

    private String currentDestKey() {
        return openFolder != null ? "F:" + openFolder.name : "C:" + category + ":" + activePlaylist;
    }

    private void saveCurrentScrollState() {
        if (navMode != 0 || lastRenderKey == null || recyclerView == null) return;
        RecyclerView.LayoutManager lm = recyclerView.getLayoutManager();
        if (lm != null) {
            Parcelable state = lm.onSaveInstanceState();
            if (state != null) scrollStates.put(lastRenderKey, state);
            headerExpandedStates.put(lastRenderKey, currentHeaderExpanded);
        }
    }

    private void restoreScrollStateForKey(String destKey, Parcelable fallbackState) {
        final Parcelable target = scrollStates.containsKey(destKey) ? scrollStates.get(destKey) : fallbackState;
        final Boolean wantExpanded = headerExpandedStates.get(destKey);
        if (appBarLayout != null && wantExpanded != null) {
            appBarLayout.setExpanded(wantExpanded, false);
        }
        if (target == null || recyclerView == null) return;
        RecyclerView.LayoutManager lm = recyclerView.getLayoutManager();
        if (lm != null) {
            lm.onRestoreInstanceState(target);
            recyclerView.post(() -> {
                if (isFinishing() || isDestroyed() || !destKey.equals(lastRenderKey)) return;
                RecyclerView.LayoutManager postLm = recyclerView.getLayoutManager();
                if (postLm != null) postLm.onRestoreInstanceState(target);
                if (appBarLayout != null && wantExpanded != null) {
                    appBarLayout.setExpanded(wantExpanded, false);
                }
            });
        }
    }

    @Override protected void onResume() {
        super.onResume();
        applyCustomAccent();
        if (navMode == 0) {
            updateResumeFabVisibility();
        }
        if (hasPerm() && !libraryLoaded) {
            if (navMode == 0) updateLayoutManager();
            loadVideos(false);
        } else if (navMode == 0) {
            String destKey = currentDestKey();
            boolean layoutChanged = updateLayoutManager();
            RecyclerView.Adapter<?> curAdapter = recyclerView.getAdapter();
            boolean wantFolders = (openFolder == null && category == 0);
            if (!layoutChanged && wantFolders && curAdapter instanceof FolderAdapter) {
                Parcelable rvState = recyclerView.getLayoutManager() != null
                        ? recyclerView.getLayoutManager().onSaveInstanceState() : null;
                ((FolderAdapter) curAdapter).refreshPrefs();
                curAdapter.notifyDataSetChanged();
                restoreScrollStateForKey(destKey, rvState);
            } else if (!layoutChanged && !wantFolders && curAdapter instanceof VideoAdapter) {
                Parcelable rvState = recyclerView.getLayoutManager() != null
                        ? recyclerView.getLayoutManager().onSaveInstanceState() : null;
                ((VideoAdapter) curAdapter).refreshPrefs();
                curAdapter.notifyDataSetChanged();
                restoreScrollStateForKey(destKey, rvState);
                ensureLastPlayedVisible();
            } else {
                Parcelable rvState = recyclerView.getLayoutManager() != null
                        ? recyclerView.getLayoutManager().onSaveInstanceState() : null;
                if (wantFolders) attachFolderAdapter();
                else attachVideoAdapter();
                restoreScrollStateForKey(destKey, rvState);
                if (!wantFolders) ensureLastPlayedVisible();
            }
        }
    }

    private void ensureLastPlayedVisible() {
        String lp = PlaylistHolder.lastPlayedPath;
        PlaylistHolder.lastPlayedPath = null;
        if (lp == null || filteredVideos.isEmpty()) return;
        int idx = -1;
        for (int i = 0; i < filteredVideos.size(); i++) {
            if (lp.equals(filteredVideos.get(i).path)) { idx = i; break; }
        }
        if (idx < 0) return;
        final int targetIdx = idx;
        recyclerView.post(() -> {
            if (isFinishing() || isDestroyed() || (openFolder == null && category == 0)) return;
            RecyclerView.LayoutManager lm = recyclerView.getLayoutManager();
            if (lm instanceof LinearLayoutManager) {
                LinearLayoutManager llm = (LinearLayoutManager) lm;
                int first = llm.findFirstVisibleItemPosition();
                int last = llm.findLastVisibleItemPosition();
                if (first != RecyclerView.NO_POSITION && (targetIdx < first || targetIdx > last)) {
                    recyclerView.scrollToPosition(targetIdx);
                }
            }
        });
    }

    @Override protected void onDestroy() { super.onDestroy(); scanExec.shutdownNow(); }

    private boolean updateLayoutManager() {
        boolean g = prefs.isGridView();
        int cols = prefs.getGridColumns();
        boolean changed = recyclerView.getLayoutManager() == null
                || lastIsGrid == null
                || lastIsGrid != g
                || (g && lastGridCols != cols);
        if (changed) {
            Parcelable saved = recyclerView.getLayoutManager() != null
                    ? recyclerView.getLayoutManager().onSaveInstanceState() : null;
            recyclerView.setLayoutManager(g ? new GridLayoutManager(this, cols) : new LinearLayoutManager(this));
            if (saved != null && recyclerView.getLayoutManager() != null) {
                recyclerView.getLayoutManager().onRestoreInstanceState(saved);
            }
            lastIsGrid = g;
            lastGridCols = cols;
        }
        btnViewToggle.setImageResource(g ? R.drawable.ic_grid : R.drawable.ic_list);
        btnViewToggle.setVisibility(View.VISIBLE);
        return changed;
    }

    private boolean hasPerm() {
        if (Build.VERSION.SDK_INT >= 34) return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED;
        if (Build.VERSION.SDK_INT >= 33) return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED;
        return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void checkPerms() {
        if (!hasPerm()) ActivityCompat.requestPermissions(this, Build.VERSION.SDK_INT >= 34 ? new String[]{Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED} : Build.VERSION.SDK_INT >= 33 ? new String[]{Manifest.permission.READ_MEDIA_VIDEO} : new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, 101);
        else loadVideos(false);
    }

    @Override public void onRequestPermissionsResult(int rc, @NonNull String[] p, @NonNull int[] r) {
        super.onRequestPermissionsResult(rc, p, r);
        if (hasPerm()) loadVideos(false);
    }

    private void loadVideos(boolean silent) {
        if (scanRunning || isFinishing()) return;
        scanRunning = true;
        if (!silent) {
            scanProgressBar.setVisibility(View.VISIBLE);
            if (allFolders.isEmpty() && allVideos.isEmpty()) {
                tvEmpty.setText("Scanning device videos...");
                emptyContainer.setVisibility(View.VISIBLE);
            } else {
                emptyContainer.setVisibility(View.GONE);
            }
        }
        scanExec.execute(() -> {
            ArrayList<VideoItem> scannedV = new ArrayList<>();
            LinkedHashMap<String, FolderItem> map = new LinkedHashMap<>();
            Set<String> excluded = prefs.getExcludedFolders();
            boolean showHidden = prefs.isShowHidden();
            boolean hasOrientCol = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q;
            String[] proj = hasOrientCol
                    ? new String[]{MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DATA, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.BUCKET_DISPLAY_NAME, MediaStore.Video.Media.WIDTH, MediaStore.Video.Media.HEIGHT, MediaStore.Video.Media.ORIENTATION}
                    : new String[]{MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DATA, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.BUCKET_DISPLAY_NAME, MediaStore.Video.Media.WIDTH, MediaStore.Video.Media.HEIGHT};
            try (Cursor c = getContentResolver().query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, proj, null, null, MediaStore.Video.Media.DATE_ADDED + " DESC")) {
                if (c != null) while (c.moveToNext()) {
                    String path = c.getString(2);
                    if (path == null) continue;
                    File f = new File(path);
                    String fn = c.getString(6) != null ? c.getString(6) : "Storage";
                    if (excluded.contains(fn) || (!showHidden && (fn.startsWith(".") || f.getName().startsWith(".")))) continue;
                    VideoItem v = new VideoItem();
                    v.id = c.getString(0);
                    v.title = c.getString(1) != null ? c.getString(1) : f.getName();
                    v.path = path;
                    v.duration = c.getLong(3);
                    v.size = c.getLong(4);
                    v.dateAdded = c.getLong(5);
                    v.folderName = fn;
                    int vw = c.getInt(7);
                    int vh = c.getInt(8);
                    int orient = hasOrientCol ? c.getInt(9) : 0;
                    if (orient == 90 || orient == 270) {
                        int tmp = vw;
                        vw = vh;
                        vh = tmp;
                    }
                    v.width = vw;
                    v.height = vh;
                    String base = path.contains(".") ? path.substring(0, path.lastIndexOf('.')) : path;
                    v.hasSrt = new File(base + ".srt").exists() || new File(base + ".ass").exists();
                    scannedV.add(v);
                    FolderItem fi = map.get(fn);
                    if (fi == null) { fi = new FolderItem(fn); map.put(fn, fi); }
                    fi.videos.add(v);
                }
            } catch (Exception ignored) {}
            ArrayList<FolderItem> scannedF = new ArrayList<>(map.values());
            saveCacheToDisk(this, scannedV);
            boolean changed = scannedV.size() != allVideos.size() || cacheNeedsOrientationRefresh;
            cacheNeedsOrientationRefresh = false;
            mainHandler.post(() -> {
                scanRunning = false;
                if (isFinishing() || isDestroyed()) return;
                scanProgressBar.setVisibility(View.GONE);
                if (!silent || changed || !libraryLoaded) {
                    allVideos.clear(); allVideos.addAll(scannedV);
                    allFolders.clear(); allFolders.addAll(scannedF);
                    synchronized (cachedFolders) { cachedVideos.clear(); cachedVideos.addAll(scannedV); cachedFolders.clear(); cachedFolders.addAll(scannedF); }
                    libraryLoaded = true;
                    restorePendingFolderIfReady();
                    if (navMode == 0) renderLocal();
                } else if (navMode == 0) {
                    emptyContainer.setVisibility(View.GONE);
                }
            });
        });
    }

    private static void saveCacheToDisk(Context ctx, ArrayList<VideoItem> list) {
        try {
            JSONArray arr = new JSONArray();
            for (VideoItem v : list) {
                JSONObject o = new JSONObject();
                o.put("id", v.id); o.put("t", v.title); o.put("p", v.path); o.put("f", v.folderName);
                o.put("d", v.duration); o.put("s", v.size); o.put("da", v.dateAdded); o.put("w", v.width); o.put("h", v.height); o.put("srt", v.hasSrt); o.put("rf", true);
                arr.put(o);
            }
            try (FileOutputStream fos = new FileOutputStream(new File(ctx.getFilesDir(), "library_cache.json"))) {
                fos.write(arr.toString().getBytes("UTF-8"));
            }
        } catch (Exception ignored) {}
    }

    private static void loadCacheFromDisk(Context ctx) {
        File file = new File(ctx.getFilesDir(), "library_cache.json");
        if (!file.isFile()) return;
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] data = new byte[(int) file.length()];
            int r = 0;
            while (r < data.length) { int n = fis.read(data, r, data.length - r); if (n < 0) break; r += n; }
            JSONArray arr = new JSONArray(new String(data, "UTF-8"));
            LinkedHashMap<String, FolderItem> map = new LinkedHashMap<>();
            ArrayList<VideoItem> list = new ArrayList<>();
            boolean needsRefresh = false;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                VideoItem v = new VideoItem();
                v.id = o.optString("id"); v.title = o.optString("t"); v.path = o.optString("p"); v.folderName = o.optString("f");
                v.duration = o.optLong("d"); v.size = o.optLong("s"); v.dateAdded = o.optLong("da"); v.width = o.optInt("w"); v.height = o.optInt("h"); v.hasSrt = o.optBoolean("srt");
                if (!o.optBoolean("rf", false)) needsRefresh = true;
                list.add(v);
                FolderItem fi = map.get(v.folderName);
                if (fi == null) { fi = new FolderItem(v.folderName); map.put(v.folderName, fi); }
                fi.videos.add(v);
            }
            cacheNeedsOrientationRefresh = needsRefresh;
            synchronized (cachedFolders) { cachedVideos.clear(); cachedVideos.addAll(list); cachedFolders.clear(); cachedFolders.addAll(map.values()); libraryLoaded = !list.isEmpty(); }
        } catch (Exception ignored) {}
    }

    private void updateChipStates() {
        int accent = prefs.getAccentColor();
        GradientDrawable activeChipBg = new GradientDrawable();
        activeChipBg.setColor(accent);
        activeChipBg.setCornerRadius(UiHelper.dp(this, 18));

        if (category == 5) chipRecentlyAdded.setBackground(activeChipBg);
        else chipRecentlyAdded.setBackgroundResource(R.drawable.bg_chip_pill);
        tvChipRecentlyAdded.setTextColor(category == 5 ? Color.WHITE : 0xFFF3F4F6);

        if (category == 2) chipRecent.setBackground(activeChipBg.getConstantState().newDrawable());
        else chipRecent.setBackgroundResource(R.drawable.bg_chip_pill);

        if (category == 3) chipFavs.setBackground(activeChipBg.getConstantState().newDrawable());
        else chipFavs.setBackgroundResource(R.drawable.bg_chip_pill);

        if (category == 4) chipPlaylist.setBackground(activeChipBg.getConstantState().newDrawable());
        else chipPlaylist.setBackgroundResource(R.drawable.bg_chip_pill);
    }

    private void styleTopTitle(boolean isBrandHome) {
        if (isBrandHome) {
            tvTopTitle.setTypeface(brandTypeface, Typeface.BOLD);
            tvTopTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
            tvTopTitle.setLetterSpacing(0.015f);
        } else {
            tvTopTitle.setTypeface(regularTitleTypeface, Typeface.NORMAL);
            tvTopTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
            tvTopTitle.setLetterSpacing(0f);
        }
    }

    private void renderLocal() {
        navMode = 0;
        settingsTabPanel.setVisibility(View.GONE);
        homeCoordinator.setVisibility(View.VISIBLE);
        recyclerView.setVisibility(View.VISIBLE);
        applyCustomAccent();
        tvNavVideo.setTextColor(Color.WHITE);
        tvNavSettings.setTextColor(0xFF9CA3AF);

        String destKey = currentDestKey();
        boolean sameDestination = destKey.equals(lastRenderKey);
        if (!sameDestination && lastRenderKey != null && recyclerView.getLayoutManager() != null) {
            Parcelable leavingState = recyclerView.getLayoutManager().onSaveInstanceState();
            if (leavingState != null) scrollStates.put(lastRenderKey, leavingState);
            headerExpandedStates.put(lastRenderKey, currentHeaderExpanded);
        }
        Parcelable preservedScroll = scrollStates.get(destKey);
        if (preservedScroll == null && sameDestination && recyclerView.getLayoutManager() != null) {
            preservedScroll = recyclerView.getLayoutManager().onSaveInstanceState();
        }
        lastRenderKey = destKey;

        if (!sameDestination && appBarLayout != null) {
            Boolean wantExpanded = headerExpandedStates.get(destKey);
            appBarLayout.setExpanded(wantExpanded == null || wantExpanded, false);
        }

        boolean isHome = (openFolder == null && (category == 0 || category == 1));
        chipBar.setVisibility(isHome ? View.VISIBLE : View.GONE);
        subFilterBar.setVisibility(View.VISIBLE);
        tvAllFoldersDrop.setVisibility(isHome ? View.VISIBLE : View.GONE);
        tvAllFoldersDrop.setText(category == 1 ? "All videos  ▾" : "All folders  ▾");
        updateResumeFabVisibility();
        findViewById(R.id.btnSearch).setVisibility(isHome ? View.VISIBLE : View.GONE);
        findViewById(R.id.btnTopMore).setVisibility(View.VISIBLE);

        updateChipStates();
        updateLayoutManager();

        if (openFolder != null) {
            for (FolderItem f : allFolders) if (f.name.equals(openFolder.name)) { openFolder = f; break; }
            btnBackMain.setVisibility(View.VISIBLE);
            ivBrandLogo.setVisibility(View.GONE);
            styleTopTitle(false);
            tvTopTitle.setText(openFolder.name);
            tvTopTitle.setTextColor(0xFFF3F4F6);
            currentVideos.clear(); currentVideos.addAll(openFolder.videos);
            showVideoList();
            restoreScrollStateForKey(destKey, preservedScroll);
            return;
        }
        if (category > 1) {
            btnBackMain.setVisibility(View.VISIBLE);
            ivBrandLogo.setVisibility(View.GONE);
            styleTopTitle(false);
            tvTopTitle.setTextColor(0xFFF3F4F6);
        } else {
            btnBackMain.setVisibility(View.GONE);
            ivBrandLogo.setVisibility(View.VISIBLE);
            styleTopTitle(true);
            tvTopTitle.setText(R.string.app_name);
            tvTopTitle.setTextColor(0xFFF3F4F6);
        }
        if (category == 0) {
            sortFolders(allFolders);
            filteredFolders.clear();
            filteredFolders.addAll(allFolders);
            attachFolderAdapter();
        } else if (category == 1) {
            currentVideos.clear(); currentVideos.addAll(allVideos);
            showVideoList();
        } else if (category == 2) {
            tvTopTitle.setText("Recent");
            currentVideos.clear();
            for (String hp : prefs.getHistoryPaths()) for (VideoItem v : allVideos) if (v.path.equals(hp)) { currentVideos.add(v); break; }
            showVideoList();
        } else if (category == 3) {
            tvTopTitle.setText("Favorites");
            currentVideos.clear();
            Set<String> favs = prefs.getFavorites();
            for (VideoItem v : allVideos) if (favs.contains(v.path)) currentVideos.add(v);
            showVideoList();
        } else if (category == 4 && activePlaylist != null) {
            tvTopTitle.setText(activePlaylist);
            currentVideos.clear();
            for (String pp : prefs.getPlaylistPaths(activePlaylist)) for (VideoItem v : allVideos) if (v.path.equals(pp)) { currentVideos.add(v); break; }
            showVideoList();
        } else if (category == 5) {
            tvTopTitle.setText("Recently Added");
            currentVideos.clear();
            for (VideoItem v : allVideos) if (v.isNew()) currentVideos.add(v);
            if (currentVideos.isEmpty()) {
                ArrayList<VideoItem> sortedRecent = new ArrayList<>(allVideos);
                Collections.sort(sortedRecent, (a, b) -> Long.compare(b.dateAdded, a.dateAdded));
                for (int i = 0; i < Math.min(25, sortedRecent.size()); i++) currentVideos.add(sortedRecent.get(i));
            } else {
                Collections.sort(currentVideos, (a, b) -> Long.compare(b.dateAdded, a.dateAdded));
            }
            filteredVideos.clear();
            filteredVideos.addAll(currentVideos);
            attachVideoAdapter();
        }
        restoreScrollStateForKey(destKey, preservedScroll);
    }

    private void showSettingsTab() {
        saveCurrentScrollState();
        navMode = 1;
        settingsTabPanel.setVisibility(View.VISIBLE);
        homeCoordinator.setVisibility(View.GONE);
        scanProgressBar.setVisibility(View.GONE);
        searchView.setVisibility(View.GONE);
        multiSelectBar.setVisibility(View.GONE);
        emptyContainer.setVisibility(View.GONE);
        fabResumePill.setVisibility(View.GONE);
        btnBackMain.setVisibility(View.GONE);
        ivBrandLogo.setVisibility(View.GONE);
        findViewById(R.id.btnSearch).setVisibility(View.GONE);
        findViewById(R.id.btnTopMore).setVisibility(View.GONE);
        styleTopTitle(false);
        tvTopTitle.setText("Settings");
        tvTopTitle.setTextColor(0xFFF3F4F6);
        applyCustomAccent();
        tvNavVideo.setTextColor(0xFF9CA3AF);
        tvNavSettings.setTextColor(Color.WHITE);
    }

    private void attachFolderAdapter() {
        tvCountSummary.setText(filteredFolders.size() + (filteredFolders.size() == 1 ? " folder" : " folders"));
        tvEmpty.setText("No videos found on device");
        emptyContainer.setVisibility(filteredFolders.isEmpty() && !scanRunning ? View.VISIBLE : View.GONE);
        recyclerView.setAdapter(new FolderAdapter(filteredFolders, prefs, prefs.isGridView(), new FolderAdapter.OnFolderClick() {
            @Override public void onClick(FolderItem f) {
                saveCurrentScrollState();
                if (searchView.getVisibility() == View.VISIBLE || searchHasText) closeSearch();
                openFolder = f;
                renderLocal();
            }
            @Override public void onMore(FolderItem f, View anchor) { showFolderSheet(f); }
        }));
    }

    private void showVideoList() { sortVideos(currentVideos); filteredVideos.clear(); filteredVideos.addAll(currentVideos); attachVideoAdapter(); }

    private void attachVideoAdapter() {
        tvCountSummary.setText(filteredVideos.size() + (filteredVideos.size() == 1 ? " video" : " videos"));
        tvEmpty.setText("No videos here yet");
        emptyContainer.setVisibility(filteredVideos.isEmpty() && !scanRunning ? View.VISIBLE : View.GONE);
        recyclerView.setAdapter(new VideoAdapter(filteredVideos, selectedPaths, prefs, false, prefs.isGridView(), new VideoAdapter.OnVideoAction() {
            @Override public void onPlay(int pos) { if (pos >= 0 && pos < filteredVideos.size()) playList(filteredVideos, pos, false); }
            @Override public void onMore(VideoItem item, View anchor) { showVideoSheet(item); }
            @Override public void onToggleSelect(VideoItem item) { if (selectedPaths.contains(item.path)) selectedPaths.remove(item.path); else selectedPaths.add(item.path); updateBatchBar(); }
        }));
    }

    private void showFolderSheet(FolderItem f) {
        BottomSheetDialog bs = new BottomSheetDialog(this);
        View v = getLayoutInflater().inflate(R.layout.sheet_actions, null);
        bs.setContentView(v);
        UiHelper.setupBottomSheet(bs);
        UiHelper.capScrollHeight(v.findViewById(R.id.actionsScrollView), 0.65f);
        ((TextView) v.findViewById(R.id.tvSheetTitle)).setText(f.name);
        v.findViewById(R.id.btnSheetInfo).setOnClickListener(i -> UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle(f.name)
                .setMessage("Videos: " + f.videos.size() + "\nTotal Size: " + (folderSumSize(f) / (1024 * 1024)) + " MB")
                .setPositiveButton("OK", null)));
        LinearLayout c = v.findViewById(R.id.sheetContainer);
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_play, "Play all", null, false, () -> { if (!f.videos.isEmpty()) playList(f.videos, 0, false); });
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_headphone, "Play in background", null, false, () -> { if (!f.videos.isEmpty()) playList(f.videos, 0, true); });
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_playlist, "Add to playlist", null, false, () -> promptAddToPlaylist(f.videos));
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_vault, "Move to Private Folder", null, false, () -> {
            if (!vaultManager.hasPin()) { startActivity(new Intent(this, VaultActivity.class)); return; }
            AlertDialog waitDlg = showWaitDialog("Locking Folder", "Moving videos to Private Folder...");
            new Thread(() -> {
                for (VideoItem vi : f.videos) vaultManager.encryptIntoVault(vi);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (waitDlg.isShowing()) waitDlg.dismiss();
                    markLibraryDirty();
                    loadVideos(false);
                });
            }).start();
        });
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_hide, "Hide folder", null, false, () -> { prefs.excludeFolder(f.name); markLibraryDirty(); loadVideos(false); Toast.makeText(this, "Hidden (restore in Settings)", Toast.LENGTH_SHORT).show(); });
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_share, "Share", null, false, () -> shareMultiple(f.videos));
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_delete, "Delete", null, true, () -> UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle("Delete Folder Videos").setMessage("Delete all " + f.videos.size() + " videos in " + f.name + "?")
                .setPositiveButton("Delete", (d, w) -> { for (VideoItem vi : f.videos) new File(vi.path).delete(); markLibraryDirty(); loadVideos(false); })
                .setNegativeButton("Cancel", null)));
        bs.show();
    }

    private AlertDialog showWaitDialog(String title, String message) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        int p = UiHelper.dp(this, 20);
        box.setPadding(p, p, p, p);
        ProgressBar pb = new ProgressBar(this);
        box.addView(pb, new LinearLayout.LayoutParams(UiHelper.dp(this, 28), UiHelper.dp(this, 28)));
        TextView tv = new TextView(this);
        tv.setText(message);
        tv.setTextColor(0xFFF3F4F6);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        tv.setPadding(UiHelper.dp(this, 14), 0, 0, 0);
        box.addView(tv);
        return UiHelper.showDialog(UiHelper.dialogBuilder(this).setTitle(title).setView(box).setCancelable(false));
    }

    private void showVideoSheet(VideoItem item) {
        BottomSheetDialog bs = new BottomSheetDialog(this);
        View v = getLayoutInflater().inflate(R.layout.sheet_actions, null);
        bs.setContentView(v);
        UiHelper.setupBottomSheet(bs);
        UiHelper.capScrollHeight(v.findViewById(R.id.actionsScrollView), 0.65f);
        ((TextView) v.findViewById(R.id.tvSheetTitle)).setText(item.title);
        v.findViewById(R.id.btnSheetInfo).setOnClickListener(i -> UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle("Video Info")
                .setMessage("Name: " + item.title + "\nResolution: " + item.width + "x" + item.height + "\nSize: " + (item.size / (1024 * 1024)) + " MB\nPath: " + item.path)
                .setPositiveButton("OK", null)));
        LinearLayout c = v.findViewById(R.id.sheetContainer);
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_play, "Play", null, false, () -> playList(filteredVideos, Math.max(0, filteredVideos.indexOf(item)), false));
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_headphone, "Play in background", null, false, () -> playList(filteredVideos, Math.max(0, filteredVideos.indexOf(item)), true));
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_fav, prefs.isFavorite(item.path) ? "Remove Favorite" : "Add to Favorites", null, false, () -> {
            prefs.toggleFavorite(item.path);
            if (recyclerView.getAdapter() != null) recyclerView.getAdapter().notifyDataSetChanged();
            Toast.makeText(this, "Favorites updated", Toast.LENGTH_SHORT).show();
        });
        ArrayList<VideoItem> single = new ArrayList<>(); single.add(item);
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_playlist, "Add to playlist", null, false, () -> promptAddToPlaylist(single));
        if (category == 4 && activePlaylist != null) {
            UiHelper.addSheetRow(this, c, bs, R.drawable.ic_delete, "Remove from playlist", null, true, () -> {
                prefs.removeFromPlaylist(activePlaylist, item.path);
                renderLocal();
            });
        }
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_vault, "Move to Private Folder", null, false, () -> {
            if (!vaultManager.hasPin()) { startActivity(new Intent(this, VaultActivity.class)); return; }
            AlertDialog waitDlg = showWaitDialog("Locking Video", "Moving to Private Folder...");
            new Thread(() -> {
                boolean ok = vaultManager.encryptIntoVault(item);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (waitDlg.isShowing()) waitDlg.dismiss();
                    if (ok) { markLibraryDirty(); loadVideos(false); }
                    else promptAllFiles();
                });
            }).start();
        });
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_share, "Share", null, false, () -> {
            if (item.id != null) try {
                Intent sh = new Intent(Intent.ACTION_SEND);
                sh.setType("video/*");
                sh.putExtra(Intent.EXTRA_STREAM, ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, Long.parseLong(item.id)));
                startActivity(Intent.createChooser(sh, "Share Video"));
            } catch (Exception ignored) {}
        });
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_rename, "Rename", null, false, () -> {
            EditText et = UiHelper.styledInput(this, "File name", item.title);
            UiHelper.showDialog(UiHelper.dialogBuilder(this).setTitle("Rename").setView(UiHelper.wrapDialogInput(this, et))
                    .setPositiveButton("Save", (d, w) -> {
                        File f = new File(item.path);
                        if (f.renameTo(new File(f.getParentFile(), et.getText().toString().trim()))) { markLibraryDirty(); loadVideos(false); }
                        else promptAllFiles();
                    }).setNegativeButton("Cancel", null));
        });
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_delete, "Delete", null, true, () -> UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle("Delete").setMessage("Delete " + item.title + "?")
                .setPositiveButton("Delete", (d, w) -> {
                    if (new File(item.path).delete()) { markLibraryDirty(); loadVideos(false); }
                    else promptAllFiles();
                }).setNegativeButton("Cancel", null)));
        bs.show();
    }

    private void promptAddToPlaylist(ArrayList<VideoItem> items) {
        ArrayList<String> existing = prefs.getPlaylistNames();
        if (!existing.isEmpty()) {
            String[] opts = new String[existing.size() + 1];
            for (int i = 0; i < existing.size(); i++) opts[i] = existing.get(i);
            opts[existing.size()] = "+ Create new playlist";
            UiHelper.showDialog(UiHelper.dialogBuilder(this)
                    .setTitle("Add to Playlist")
                    .setItems(opts, (d, w) -> {
                        if (w < existing.size()) {
                            prefs.addToPlaylist(existing.get(w), items);
                            Toast.makeText(this, "Added to " + existing.get(w), Toast.LENGTH_SHORT).show();
                        } else {
                            promptNewPlaylistForItems(items);
                        }
                    }));
        } else {
            promptNewPlaylistForItems(items);
        }
    }

    private void promptNewPlaylistForItems(ArrayList<VideoItem> items) {
        EditText et = UiHelper.styledInput(this, "Playlist name", null);
        UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle("New Playlist")
                .setView(UiHelper.wrapDialogInput(this, et))
                .setPositiveButton("Add", (d, w) -> {
                    String n = et.getText().toString().trim();
                    if (!n.isEmpty()) { prefs.addToPlaylist(n, items); Toast.makeText(this, "Added to " + n, Toast.LENGTH_SHORT).show(); }
                })
                .setNegativeButton("Cancel", null));
    }

    private void shareMultiple(ArrayList<VideoItem> list) {
        ArrayList<Uri> uris = new ArrayList<>();
        for (VideoItem vi : list) if (vi.id != null) try { uris.add(ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, Long.parseLong(vi.id))); } catch (Exception ignored) {}
        if (!uris.isEmpty()) {
            Intent i = new Intent(Intent.ACTION_SEND_MULTIPLE);
            i.setType("video/*");
            i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
            startActivity(Intent.createChooser(i, "Share Videos"));
        }
    }

    private void updateBatchBar() {
        multiSelectBar.setVisibility(selectedPaths.isEmpty() ? View.GONE : View.VISIBLE);
        tvSelectedCount.setText(selectedPaths.size() + " selected");
        if (recyclerView.getAdapter() != null) recyclerView.getAdapter().notifyDataSetChanged();
    }

    private void setupMultiSelect() {
        findViewById(R.id.btnBatchCancel).setOnClickListener(v -> { selectedPaths.clear(); updateBatchBar(); });
        findViewById(R.id.btnBatchFav).setOnClickListener(v -> {
            for (String p : selectedPaths) prefs.toggleFavorite(p);
            selectedPaths.clear(); updateBatchBar();
            Toast.makeText(this, "Favorites updated", Toast.LENGTH_SHORT).show();
        });
        findViewById(R.id.btnBatchPlaylist).setOnClickListener(v -> {
            ArrayList<VideoItem> targets = new ArrayList<>();
            for (VideoItem vi : filteredVideos) if (selectedPaths.contains(vi.path)) targets.add(vi);
            selectedPaths.clear(); updateBatchBar();
            if (!targets.isEmpty()) promptAddToPlaylist(targets);
        });
        findViewById(R.id.btnBatchVault).setOnClickListener(v -> {
            if (!vaultManager.hasPin()) { startActivity(new Intent(this, VaultActivity.class)); return; }
            ArrayList<VideoItem> targets = new ArrayList<>();
            for (VideoItem vi : filteredVideos) if (selectedPaths.contains(vi.path)) targets.add(vi);
            selectedPaths.clear(); updateBatchBar();
            AlertDialog waitDlg = showWaitDialog("Locking Videos", "Moving to Private Folder...");
            new Thread(() -> {
                for (VideoItem t : targets) vaultManager.encryptIntoVault(t);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (waitDlg.isShowing()) waitDlg.dismiss();
                    markLibraryDirty();
                    loadVideos(false);
                });
            }).start();
        });
        findViewById(R.id.btnBatchDelete).setOnClickListener(v -> UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle("Delete Selected").setMessage("Delete " + selectedPaths.size() + " videos?")
                .setPositiveButton("Delete", (d, w) -> {
                    for (String p : selectedPaths) new File(p).delete();
                    selectedPaths.clear(); updateBatchBar(); markLibraryDirty(); loadVideos(false);
                }).setNegativeButton("Cancel", null)));
    }

    private void showSortSheet() {
        BottomSheetDialog bs = new BottomSheetDialog(this);
        View v = getLayoutInflater().inflate(R.layout.dialog_sort, null);
        bs.setContentView(v);
        UiHelper.setupBottomSheet(bs);
        int accent = prefs.getAccentColor();
        RadioGroup rgF = v.findViewById(R.id.rgSortField), rgO = v.findViewById(R.id.rgSortOrder);
        ColorStateList radioTint = ColorStateList.valueOf(accent);
        for (int id : new int[]{R.id.rbName, R.id.rbDate, R.id.rbLength, R.id.rbSize, R.id.rbAsc, R.id.rbDesc}) {
            ((android.widget.RadioButton) v.findViewById(id)).setButtonTintList(radioTint);
        }
        TextView btnDone = v.findViewById(R.id.btnSortDone);
        GradientDrawable doneBg = new GradientDrawable();
        doneBg.setColor(accent);
        doneBg.setCornerRadius(UiHelper.dp(this, 22));
        btnDone.setBackground(doneBg);
        rgF.check(sortMode == 1 ? R.id.rbDate : sortMode == 2 ? R.id.rbLength : sortMode == 3 ? R.id.rbSize : R.id.rbName);
        rgO.check(sortAsc ? R.id.rbAsc : R.id.rbDesc);
        btnDone.setOnClickListener(btn -> {
            int fid = rgF.getCheckedRadioButtonId();
            sortMode = fid == R.id.rbDate ? 1 : fid == R.id.rbLength ? 2 : fid == R.id.rbSize ? 3 : 0;
            sortAsc = rgO.getCheckedRadioButtonId() == R.id.rbAsc;
            prefs.setSort(sortMode, sortAsc);
            bs.dismiss();
            renderLocal();
        });
        bs.show();
    }

    private void sortFolders(ArrayList<FolderItem> list) {
        Collections.sort(list, (a, b) -> {
            int c = sortMode == 1 ? Long.compare(folderMaxDate(a), folderMaxDate(b))
                    : sortMode == 2 ? Long.compare(folderSumLen(a), folderSumLen(b))
                    : sortMode == 3 ? Long.compare(folderSumSize(a), folderSumSize(b))
                    : a.name.compareToIgnoreCase(b.name);
            return sortAsc ? c : -c;
        });
    }

    private long folderMaxDate(FolderItem f) { long m = 0; for (VideoItem v : f.videos) if (v.dateAdded > m) m = v.dateAdded; return m; }
    private long folderSumLen(FolderItem f) { long s = 0; for (VideoItem v : f.videos) s += v.duration; return s; }
    private long folderSumSize(FolderItem f) { long s = 0; for (VideoItem v : f.videos) s += v.size; return s; }

    private void sortVideos(ArrayList<VideoItem> list) {
        Collections.sort(list, (a, b) -> {
            int c = sortMode == 1 ? Long.compare(a.dateAdded, b.dateAdded)
                    : sortMode == 2 ? Long.compare(a.duration, b.duration)
                    : sortMode == 3 ? Long.compare(a.size, b.size)
                    : a.title.compareToIgnoreCase(b.title);
            return sortAsc ? c : -c;
        });
    }

    private void filterList(String q) {
        String low = q == null ? "" : q.toLowerCase();
        if (openFolder == null && category == 0 && navMode == 0) {
            filteredFolders.clear();
            for (FolderItem f : allFolders) if (f.name.toLowerCase().contains(low)) filteredFolders.add(f);
            attachFolderAdapter();
        } else {
            filteredVideos.clear();
            for (VideoItem v : currentVideos) if (v.title.toLowerCase().contains(low)) filteredVideos.add(v);
            attachVideoAdapter();
        }
    }

    private void playList(ArrayList<VideoItem> list, int pos, boolean bg) {
        PlaylistHolder.currentList = new ArrayList<>(list);
        PlaylistHolder.currentIndex = pos;
        PlaylistHolder.startInBg = bg;
        Intent i = new Intent(this, PlayerActivity.class);
        if (pos >= 0 && pos < list.size()) {
            i.putExtra("fallback_path", list.get(pos).path);
            i.putExtra("fallback_title", list.get(pos).title);
        }
        startActivity(i);
    }

    private void updateResumeFabVisibility() {
        if (fabResumePill == null) return;
        if (navMode != 0 || !prefs.isShowResumeFab()) {
            fabResumePill.setVisibility(View.GONE);
            return;
        }
        VideoItem target = prefs.resolveResumeTarget(openFolder, allVideos);
        fabResumePill.setVisibility(target != null ? View.VISIBLE : View.GONE);
    }

    private static int findVideoIndexByPath(ArrayList<VideoItem> list, String path) {
        if (list == null || path == null) return -1;
        for (int i = 0; i < list.size(); i++) {
            if (path.equals(list.get(i).path)) return i;
        }
        return -1;
    }

    private void resumeLast() {
        VideoItem target = prefs.resolveResumeTarget(openFolder, allVideos);
        if (target == null) {
            Toast.makeText(this, openFolder != null ? "No recent video in this folder" : "No recent video", Toast.LENGTH_SHORT).show();
            return;
        }
        if (openFolder != null) {
            int filteredIdx = findVideoIndexByPath(filteredVideos, target.path);
            if (filteredIdx >= 0) {
                playList(filteredVideos, filteredIdx, false);
                return;
            }
            ArrayList<VideoItem> folderList = new ArrayList<>(openFolder.videos);
            sortVideos(folderList);
            int idx = Math.max(0, findVideoIndexByPath(folderList, target.path));
            playList(folderList, idx, false);
            return;
        }
        for (FolderItem f : allFolders) {
            if (findVideoIndexByPath(f.videos, target.path) >= 0) {
                ArrayList<VideoItem> folderList = new ArrayList<>(f.videos);
                sortVideos(folderList);
                int idx = Math.max(0, findVideoIndexByPath(folderList, target.path));
                playList(folderList, idx, false);
                return;
            }
        }
        ArrayList<VideoItem> s = new ArrayList<>();
        s.add(target);
        playList(s, 0, false);
    }

    private void promptAllFiles() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())));
        } else Toast.makeText(this, "Permission required", Toast.LENGTH_SHORT).show();
    }

    @Override public void onBackPressed() {
        if (searchView.getVisibility() == View.VISIBLE) closeSearch();
        else if (!selectedPaths.isEmpty()) { selectedPaths.clear(); updateBatchBar(); }
        else if (navMode == 1) { navMode = 0; renderLocal(); }
        else if (openFolder != null || category > 0) { openFolder = null; category = 0; renderLocal(); }
        else moveTaskToBack(true);
    }
}
