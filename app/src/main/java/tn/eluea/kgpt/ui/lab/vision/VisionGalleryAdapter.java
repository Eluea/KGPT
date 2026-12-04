/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.ui.lab.vision;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.shape.CornerFamily;
import com.google.android.material.shape.MaterialShapeDrawable;
import com.google.android.material.shape.ShapeAppearanceModel;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import tn.eluea.kgpt.R;
import tn.eluea.kgpt.features.vision.VisionGalleryStore;

public class VisionGalleryAdapter extends RecyclerView.Adapter<VisionGalleryAdapter.ViewHolder> {

    public interface OnItemClickListener {
        void onItemClick(VisionGalleryStore.GalleryItem item);
    }

    private static final int GRID_SPAN_COUNT = 3;

    private final Context context;
    private List<VisionGalleryStore.GalleryItem> items;
    private final OnItemClickListener listener;
    private final float cornerRadiusPx;
    private final int placeholderColor;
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
        this.cornerRadiusPx = context.getResources().getDimension(R.dimen.radius_card_in_sheet);
        this.placeholderColor = MaterialColors.getColor(
                context, com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.DKGRAY);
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
        applySmartMosaicCorners(holder.ivThumb, position, getItemCount());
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

    private void applySmartMosaicCorners(ShapeableImageView view, int position, int count) {
        boolean isRtl = view.getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        boolean[] corners = computeSmartTileCorners(position, count, GRID_SPAN_COUNT, isRtl);
        ShapeAppearanceModel shape = ShapeAppearanceModel.builder()
                .setTopLeftCorner(CornerFamily.ROUNDED, corners[0] ? cornerRadiusPx : 0f)
                .setTopRightCorner(CornerFamily.ROUNDED, corners[1] ? cornerRadiusPx : 0f)
                .setBottomRightCorner(CornerFamily.ROUNDED, corners[2] ? cornerRadiusPx : 0f)
                .setBottomLeftCorner(CornerFamily.ROUNDED, corners[3] ? cornerRadiusPx : 0f)
                .build();
        view.setShapeAppearanceModel(shape);
        MaterialShapeDrawable bg = new MaterialShapeDrawable(shape);
        bg.setFillColor(ColorStateList.valueOf(placeholderColor));
        view.setBackground(bg);
    }

    /**
     * Computes outer mosaic corner flags {@code [topLeft, topRight, bottomRight, bottomLeft]}
     * so only exterior convex corners of the combined grid are rounded.
     */
    static boolean[] computeSmartTileCorners(int position, int itemCount, int spanCount, boolean isRtl) {
        if (position < 0 || itemCount <= 0 || spanCount <= 0 || position >= itemCount) {
            return new boolean[]{false, false, false, false};
        }
        int col = position % spanCount;
        boolean hasTop = position >= spanCount;
        boolean hasBottom = position + spanCount < itemCount;
        boolean hasStart = col > 0;
        boolean hasEnd = (col < spanCount - 1) && (position + 1 < itemCount);

        boolean rTopStart = !hasTop && !hasStart;
        boolean rTopEnd = !hasTop && !hasEnd;
        boolean rBottomStart = !hasBottom && !hasStart;
        boolean rBottomEnd = !hasBottom && !hasEnd;

        boolean topLeft = isRtl ? rTopEnd : rTopStart;
        boolean topRight = isRtl ? rTopStart : rTopEnd;
        boolean bottomRight = isRtl ? rBottomStart : rBottomEnd;
        boolean bottomLeft = isRtl ? rBottomEnd : rBottomStart;
        return new boolean[]{topLeft, topRight, bottomRight, bottomLeft};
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
        final ShapeableImageView ivThumb;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            ivThumb = itemView.findViewById(R.id.iv_gallery_thumb);
        }
    }
}
