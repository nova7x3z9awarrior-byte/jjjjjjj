package com.nexaplay.video;

import android.content.ContentUris;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.media.MediaMetadataRetriever;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Size;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

class FolderAdapter extends RecyclerView.Adapter<FolderAdapter.VH> {
    interface OnFolderClick { void onClick(FolderItem f); void onMore(FolderItem f, View anchor); }
    private final ArrayList<FolderItem> items;
    private final PrefsManager prefs;
    private final boolean isGrid;
    private final OnFolderClick listener;
    private Set<String> watchedSet;
    private int accentColor;

    FolderAdapter(ArrayList<FolderItem> items, PrefsManager prefs, boolean isGrid, OnFolderClick l) {
        this.items = items;
        this.prefs = prefs;
        this.isGrid = isGrid;
        this.listener = l;
        refreshPrefs();
    }

    void refreshPrefs() {
        this.watchedSet = prefs.getWatchedSnapshot();
        this.accentColor = prefs.getAccentColor();
    }

    @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
        int layout = isGrid ? R.layout.item_folder_grid : R.layout.item_folder;
        return new VH(LayoutInflater.from(p.getContext()).inflate(layout, p, false));
    }

    @Override public void onBindViewHolder(@NonNull VH h, int pos) {
        FolderItem f = items.get(pos);
        h.tvName.setText(f.name);
        int newCount = 0;
        int audioCount = 0;
        int videoCount = 0;
        for (VideoItem v : f.videos) {
            if (v.isNew() && (v.path == null || !watchedSet.contains(v.path))) newCount++;
            if (v.isAudioOnly) audioCount++;
            else videoCount++;
        }
        String countStr;
        if (videoCount > 0 && audioCount > 0) {
            countStr = f.videos.size() + " items (" + videoCount + " video, " + audioCount + " audio)";
        } else if (audioCount > 0) {
            countStr = audioCount + (audioCount == 1 ? " track" : " tracks");
        } else {
            countStr = f.videos.size() + (f.videos.size() == 1 ? " video" : " videos");
        }
        if (f.isSafFolder) {
            countStr = "SAF • " + countStr;
        }
        h.tvCount.setText(countStr);

        if (h.ivFolderIcon != null) {
            if (f.isSafFolder) {
                h.ivFolderIcon.setImageTintList(ColorStateList.valueOf(accentColor));
            } else {
                h.ivFolderIcon.setImageTintList(null);
            }
        }

        if (newCount > 0) {
            h.tvNewCount.setText(newCount > 99 ? "99+" : String.valueOf(newCount));
            h.tvNewCount.setVisibility(View.VISIBLE);
            h.tvName.setTextColor(accentColor);
        } else {
            h.tvNewCount.setVisibility(View.GONE);
            h.tvName.setTextColor(0xFFF3F4F6);
        }
        h.itemView.setOnClickListener(v -> listener.onClick(f));
        h.btnMore.setOnClickListener(v -> listener.onMore(f, v));
        h.itemView.setOnLongClickListener(v -> { listener.onMore(f, h.btnMore); return true; });
    }

    @Override public int getItemCount() { return items.size(); }

    static class VH extends RecyclerView.ViewHolder {
        TextView tvName, tvCount, tvNewCount;
        ImageView btnMore, ivFolderIcon;
        VH(View v) {
            super(v);
            tvName = v.findViewById(R.id.tvFolderName);
            tvCount = v.findViewById(R.id.tvVideoCount);
            btnMore = v.findViewById(R.id.btnMoreFolder);
            ivFolderIcon = v.findViewById(R.id.ivFolderIcon);
            tvNewCount = v.findViewById(R.id.tvFolderNewCount);
        }
    }
}

class VideoAdapter extends RecyclerView.Adapter<VideoAdapter.VH> {
    interface OnVideoAction { void onPlay(int pos); void onMore(VideoItem item, View anchor); void onToggleSelect(VideoItem item); }
    private final ArrayList<VideoItem> items;
    private final HashSet<String> selectedPaths;
    private final PrefsManager prefs;
    private final boolean pickerMode;
    private final boolean isGrid;
    private final OnVideoAction listener;
    private int selectableBgResId = 0;
    private Set<String> watchedSet, favSet, completedSet;
    private int accentColor, accentSoftColor;
    private boolean showBadges, showExt;
    private static final ExecutorService EXEC = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(20 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap v) { return v.getByteCount(); }
    };

    VideoAdapter(ArrayList<VideoItem> items, HashSet<String> selected, PrefsManager prefs, boolean pickerMode, boolean isGrid, OnVideoAction l) {
        this.items = items;
        this.selectedPaths = selected;
        this.prefs = prefs;
        this.pickerMode = pickerMode;
        this.isGrid = isGrid;
        this.listener = l;
        refreshPrefs();
    }

    void refreshPrefs() {
        this.watchedSet = prefs.getWatchedSnapshot();
        this.favSet = prefs.getFavorites();
        this.completedSet = prefs.getCompletedSnapshot();
        this.accentColor = prefs.getAccentColor();
        this.accentSoftColor = prefs.getAccentSoftColor();
        this.showBadges = prefs.isShowVideoBadges();
        this.showExt = prefs.isShowExt();
    }

    public static void loadThumbnail(Context ctx, VideoItem item, ImageView iv) {
        if (ctx == null || item == null || iv == null) return;
        if (item.isVaultItem || item.isAudioOnly || item.path == null) {
            iv.setTag(null);
            iv.setImageBitmap(null);
            return;
        }
        final String key = item.path;
        iv.setTag(key);
        Bitmap cached = cache.get(key);
        if (cached != null) {
            iv.setImageBitmap(cached);
            return;
        }
        iv.setImageBitmap(null);
        final Context appCtx = ctx.getApplicationContext();
        EXEC.execute(() -> {
            Bitmap b = null;
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && item.id != null) {
                    b = appCtx.getContentResolver().loadThumbnail(
                            ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, Long.parseLong(item.id)),
                            new Size(360, 204), null);
                }
            } catch (Exception ignored) {}
            if (b == null && !key.startsWith("content://")) {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        b = ThumbnailUtils.createVideoThumbnail(new File(key), new Size(360, 204), null);
                    } else {
                        b = ThumbnailUtils.createVideoThumbnail(key, MediaStore.Images.Thumbnails.MINI_KIND);
                    }
                } catch (Exception ignored) {}
            }
            if (b == null) {
                MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                try {
                    if (key.startsWith("content://")) mmr.setDataSource(appCtx, Uri.parse(key));
                    else mmr.setDataSource(key);
                    Bitmap frame = mmr.getFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    if (frame != null) {
                        b = Bitmap.createScaledBitmap(frame, 320, 180, true);
                        if (b != frame) frame.recycle();
                    }
                } catch (Exception ignored) {} finally {
                    try { mmr.release(); } catch (Exception ignored) {}
                }
            }
            if (b != null) {
                cache.put(key, b);
                final Bitmap fb = b;
                MAIN.post(() -> {
                    if (key.equals(iv.getTag())) iv.setImageBitmap(fb);
                });
            }
        });
    }

    @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
        if (selectableBgResId == 0) {
            android.util.TypedValue tv = new android.util.TypedValue();
            if (p.getContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
                selectableBgResId = tv.resourceId;
            }
        }
        int layout = isGrid ? R.layout.item_video_grid : R.layout.item_video;
        return new VH(LayoutInflater.from(p.getContext()).inflate(layout, p, false));
    }

    @Override public void onBindViewHolder(@NonNull VH h, int pos) {
        VideoItem item = items.get(pos);
        String name = item.title != null ? item.title : (item.isAudioOnly ? "Audio" : "Video");
        if (!showExt && name.contains(".")) name = name.substring(0, name.lastIndexOf('.'));
        h.tvTitle.setText(name);

        long saved = !item.isVaultItem && item.path != null ? prefs.getPosition(item.path) : 0;
        boolean hasProgress = saved > 1000 && item.duration > 0;
        h.tvTitle.setTextColor(hasProgress ? accentColor : 0xFFE8EDF5);

        boolean isWatched = item.path != null && watchedSet.contains(item.path);
        boolean isCompleted = item.path != null && completedSet != null && completedSet.contains(item.path);
        boolean isFav = item.path != null && favSet.contains(item.path);

        h.tvBadgeNew.setVisibility(showBadges && item.isNew() && !item.isVaultItem && !isWatched && !isCompleted ? View.VISIBLE : View.GONE);
        h.tvBadgeSrt.setVisibility(showBadges && !item.isAudioOnly && item.hasSrt ? View.VISIBLE : View.GONE);
        h.tvBadge4k.setVisibility(showBadges && item.is4K() ? View.VISIBLE : View.GONE);
        if (h.ivFavStar != null) {
            h.ivFavStar.setVisibility(!item.isVaultItem && isFav ? View.VISIBLE : View.GONE);
        }
        if (h.ivCompletedBadge != null) {
            h.ivCompletedBadge.setVisibility(showBadges && !item.isVaultItem && isCompleted ? View.VISIBLE : View.GONE);
        }

        if (h.tvThumbDuration != null) {
            h.tvThumbDuration.setText(fmt(item.duration));
            h.tvThumbDuration.setVisibility(showBadges && item.duration > 0 ? View.VISIBLE : View.GONE);
        }

        if (h.ivAudioPlaceIcon != null) {
            if (item.isAudioOnly) {
                h.ivAudioPlaceIcon.setVisibility(View.VISIBLE);
                h.ivAudioPlaceIcon.setImageTintList(ColorStateList.valueOf(accentColor));
            } else {
                h.ivAudioPlaceIcon.setVisibility(View.GONE);
            }
        }

        String resTag = item.isAudioOnly ? "AUDIO" : item.getQualityBadge();
        String ext = item.getExtension().toUpperCase(Locale.US);
        String sizeTag = formatSize(item.size);
        if (hasProgress) {
            String progressText = fmt(saved) + " / " + fmt(item.duration);
            if (showBadges && !sizeTag.isEmpty()) progressText += " • " + sizeTag;
            h.tvMeta.setText(progressText);
            h.tvMeta.setTextColor(accentColor);
            if (showBadges) {
                h.thumbProgressTrack.setVisibility(View.VISIBLE);
                h.thumbProgressFill.setBackgroundColor(accentColor);
                float ratio = Math.max(0.04f, Math.min(1f, saved / (float) item.duration));
                h.thumbProgressFill.setPivotX(0f);
                h.thumbProgressFill.setScaleX(ratio);
            } else {
                h.thumbProgressTrack.setVisibility(View.GONE);
            }
        } else {
            h.tvMeta.setTextColor(isCompleted ? 0xFF34D399 : 0xFF8C97AB);
            if (showBadges) {
                StringBuilder meta = new StringBuilder();
                if (item.isVaultItem) meta.append("Encrypted");
                else if (isCompleted) meta.append("Completed");
                if (!resTag.isEmpty()) {
                    if (meta.length() > 0) meta.append(" • ");
                    meta.append(resTag);
                }
                if (item.isAudioOnly && !ext.isEmpty()) {
                    if (meta.length() > 0) meta.append(" • ");
                    meta.append(ext);
                }
                if (!sizeTag.isEmpty()) {
                    if (meta.length() > 0) meta.append(" • ");
                    meta.append(sizeTag);
                }
                if (meta.length() == 0) meta.append(fmt(item.duration));
                h.tvMeta.setText(meta.toString());
            } else {
                h.tvMeta.setText(item.isVaultItem ? "Encrypted" : fmt(item.duration));
            }
            h.thumbProgressTrack.setVisibility(View.GONE);
        }

        if (selectedPaths.contains(item.path)) {
            h.root.setBackgroundColor(accentSoftColor);
        } else if (isGrid) {
            h.root.setBackgroundResource(R.drawable.bg_card_dark);
        } else if (selectableBgResId != 0) {
            h.root.setBackgroundResource(selectableBgResId);
        } else {
            h.root.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        }
        h.btnMore.setVisibility(pickerMode ? View.GONE : View.VISIBLE);
        loadThumbnail(h.itemView.getContext(), item, h.ivThumb);

        h.itemView.setOnClickListener(v -> {
            if (pickerMode || !selectedPaths.isEmpty()) listener.onToggleSelect(item);
            else {
                int p = h.getBindingAdapterPosition();
                if (p != RecyclerView.NO_POSITION) listener.onPlay(p);
            }
        });
        h.itemView.setOnLongClickListener(v -> { listener.onToggleSelect(item); return true; });
        h.btnMore.setOnClickListener(v -> listener.onMore(item, v));
    }

    @Override public int getItemCount() { return items.size(); }

    private String formatSize(long bytes) {
        if (bytes <= 0) return "";
        double mb = bytes / (1024.0 * 1024.0);
        if (mb >= 1024.0) return String.format(Locale.US, "%.1f GB", mb / 1024.0);
        return String.format(Locale.US, "%d MB", Math.max(1, Math.round(mb)));
    }

    private String fmt(long ms) {
        if (ms <= 0) return "00:00";
        long s = ms / 1000, hr = s / 3600, m = (s % 3600) / 60, sc = s % 60;
        return hr > 0 ? String.format(Locale.US, "%d:%02d:%02d", hr, m, sc) : String.format(Locale.US, "%02d:%02d", m, sc);
    }

    static class VH extends RecyclerView.ViewHolder {
        View root, thumbProgressTrack, thumbProgressFill, thumbContainer;
        ImageView ivThumb, ivAudioPlaceIcon, btnMore, ivFavStar, ivCompletedBadge;
        TextView tvTitle, tvBadgeNew, tvBadgeSrt, tvBadge4k, tvMeta, tvThumbDuration;
        VH(View v) {
            super(v);
            root = v.findViewById(R.id.videoRowRoot);
            thumbContainer = v.findViewById(R.id.thumbContainer);
            if (thumbContainer != null) {
                final float radius = 8f * v.getResources().getDisplayMetrics().density;
                thumbContainer.setOutlineProvider(new ViewOutlineProvider() {
                    @Override public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
                    }
                });
                thumbContainer.setClipToOutline(true);
            }
            ivThumb = v.findViewById(R.id.ivThumb);
            ivAudioPlaceIcon = v.findViewById(R.id.ivAudioPlaceIcon);
            btnMore = v.findViewById(R.id.btnMoreVideo);
            tvTitle = v.findViewById(R.id.tvVideoTitle);
            tvBadgeNew = v.findViewById(R.id.tvBadgeNew);
            tvBadgeSrt = v.findViewById(R.id.tvBadgeSrt);
            tvBadge4k = v.findViewById(R.id.tvBadge4k);
            tvMeta = v.findViewById(R.id.tvVideoMeta);
            tvThumbDuration = v.findViewById(R.id.tvThumbDuration);
            ivFavStar = v.findViewById(R.id.ivFavStar);
            ivCompletedBadge = v.findViewById(R.id.ivCompletedBadge);
            thumbProgressTrack = v.findViewById(R.id.thumbProgressTrack);
            thumbProgressFill = v.findViewById(R.id.thumbProgressFill);
            if (thumbProgressFill != null) {
                ViewGroup.LayoutParams lp = thumbProgressFill.getLayoutParams();
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                thumbProgressFill.setLayoutParams(lp);
                thumbProgressFill.setPivotX(0f);
            }
        }
    }
}
