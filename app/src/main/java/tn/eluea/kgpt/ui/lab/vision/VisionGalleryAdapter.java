/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.ui.lab.vision;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import tn.eluea.kgpt.R;
import tn.eluea.kgpt.features.vision.VisionGalleryStore;

public class VisionGalleryAdapter extends RecyclerView.Adapter<VisionGalleryAdapter.ViewHolder> {

    public interface OnItemClickListener {
        void onItemClick(VisionGalleryStore.GalleryItem item);
    }

    private final Context context;
    private List<VisionGalleryStore.GalleryItem> items;
    private final OnItemClickListener listener;
    private final ExecutorService thumbExecutor = Executors.newFixedThreadPool(2);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> thumbCache = new LruCache<String, Bitmap>(8 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getByteCount() / 1024);
        }
    };

    public VisionGalleryAdapter(
            Context context,
            List<VisionGalleryStore.GalleryItem> items,
            OnItemClickListener listener) {
        this.context = context;
        this.items = items;
        this.listener = listener;
    }

    public void updateItems(List<VisionGalleryStore.GalleryItem> newItems) {
        this.items = newItems;
        notifyDataSetChanged();
    }

    public void release() {
        thumbExecutor.shutdownNow();
        thumbCache.evictAll();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_vision_gallery, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        VisionGalleryStore.GalleryItem item = items.get(position);
        holder.ivThumb.setTag(item.id);
        Bitmap cached = thumbCache.get(item.id);
        if (cached != null && !cached.isRecycled()) {
            holder.ivThumb.setImageBitmap(cached);
        } else {
            holder.ivThumb.setImageBitmap(null);
            thumbExecutor.execute(() -> {
                File f = VisionGalleryStore.getItemFile(context, item);
                Bitmap bmp = decodeThumbnail(f, 360);
                if (bmp != null) {
                    thumbCache.put(item.id, bmp);
                    mainHandler.post(() -> {
                        if (item.id.equals(holder.ivThumb.getTag())) {
                            holder.ivThumb.setImageBitmap(bmp);
                        }
                    });
                }
            });
        }

        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onItemClick(item);
            }
        });
    }

    @Override
    public int getItemCount() {
        return items != null ? items.size() : 0;
    }

    static Bitmap decodeThumbnail(File file, int maxSizePx) {
        if (file == null || !file.exists() || file.length() == 0) return null;
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            int sample = 1;
            int maxDim = Math.max(opts.outWidth, opts.outHeight);
            while (maxDim / (sample * 2) >= maxSizePx) {
                sample *= 2;
            }
            BitmapFactory.Options decode = new BitmapFactory.Options();
            decode.inSampleSize = sample;
            decode.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), decode);
        } catch (Throwable t) {
            return null;
        }
    }

    static final class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView ivThumb;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            ivThumb = itemView.findViewById(R.id.iv_gallery_thumb);
        }
    }
}
