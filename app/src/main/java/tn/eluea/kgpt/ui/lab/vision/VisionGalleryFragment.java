/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.ui.lab.vision;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import java.io.File;
import java.util.Date;
import java.util.List;

import tn.eluea.kgpt.R;
import tn.eluea.kgpt.features.vision.VisionGalleryStore;
import tn.eluea.kgpt.ui.UiInteractor;
import tn.eluea.kgpt.ui.main.FloatingBottomSheet;

/**
 * Full in-app gallery showing all locally stored AI-generated images from Gboard Vision.
 * Tapping any image lets the user inspect it, inject & pin it into Gboard clipboard, share, or delete.
 */
public class VisionGalleryFragment extends Fragment {

    private View rootLayout;
    private RecyclerView recyclerView;
    private View emptyLayout;
    private TextView tvCount;
    private MaterialButton btnClearAll;
    private VisionGalleryAdapter adapter;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_vision_gallery, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        rootLayout = view.findViewById(R.id.root_layout);
        recyclerView = view.findViewById(R.id.rv_vision_gallery);
        emptyLayout = view.findViewById(R.id.layout_gallery_empty);
        tvCount = view.findViewById(R.id.tv_gallery_items_count);
        btnClearAll = view.findViewById(R.id.btn_clear_gallery);

        SharedPreferences prefs = requireContext().getSharedPreferences("keyboard_gpt_ui", Context.MODE_PRIVATE);
        if (prefs.getBoolean("theme_mode", false) && prefs.getBoolean("amoled_mode", false)) {
            rootLayout.setBackgroundColor(Color.BLACK);
        }

        btnClearAll.setOnClickListener(v -> showClearAllConfirmation());

        recyclerView.setLayoutManager(new GridLayoutManager(requireContext(), 3));
        adapter = new VisionGalleryAdapter(
                requireContext(),
                VisionGalleryStore.listItems(requireContext()),
                this::showPreviewSheet
        );
        recyclerView.setAdapter(adapter);
        updateEmptyState();
    }

    @Override
    public void onResume() {
        super.onResume();
        reloadGallery();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (adapter != null) {
            adapter.release();
        }
    }

    private void reloadGallery() {
        if (!isAdded() || getContext() == null || adapter == null) return;
        adapter.updateItems(VisionGalleryStore.listItems(requireContext()));
        updateEmptyState();
    }

    private void updateEmptyState() {
        int count = adapter != null ? adapter.getItemCount() : 0;
        boolean isEmpty = count == 0;
        emptyLayout.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        recyclerView.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
        btnClearAll.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
        if (tvCount != null) {
            tvCount.setText(getString(R.string.vision_gallery_count_fmt, count));
        }
    }

    private void showPreviewSheet(VisionGalleryStore.GalleryItem item) {
        if (!isAdded() || getContext() == null) return;
        Context ctx = requireContext();
        FloatingBottomSheet sheet = new FloatingBottomSheet(ctx);
        View sheetView = LayoutInflater.from(ctx)
                .inflate(R.layout.bottom_sheet_vision_preview, null);
        sheet.setContentView(sheetView);

        ImageView ivFull = sheetView.findViewById(R.id.iv_preview_full);
        TextView tvPrompt = sheetView.findViewById(R.id.tv_preview_prompt);
        TextView tvMeta = sheetView.findViewById(R.id.tv_preview_meta);
        MaterialButton btnPin = sheetView.findViewById(R.id.btn_preview_pin);
        MaterialButton btnShare = sheetView.findViewById(R.id.btn_preview_share);
        MaterialButton btnDelete = sheetView.findViewById(R.id.btn_preview_delete);

        File file = VisionGalleryStore.getItemFile(ctx, item);
        Bitmap preview = VisionGalleryAdapter.decodeThumbnail(file, 1080);
        float previewRadius = ctx.getResources().getDimension(R.dimen.radius_card_in_sheet);
        applyRoundedOutline(ivFull, previewRadius);
        if (preview != null) {
            ivFull.setImageBitmap(preview);
            androidx.core.view.OneShotPreDrawListener.add(ivFull, () -> {
                View parent = (View) ivFull.getParent();
                if (parent == null) return;
                int availW = parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight();
                if (availW <= 0 || preview.getWidth() <= 0 || preview.getHeight() <= 0) return;
                int maxH = Math.round(TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP, 360f, ivFull.getResources().getDisplayMetrics()));
                float scale = Math.min((float) availW / preview.getWidth(), (float) maxH / preview.getHeight());
                int targetW = Math.max(1, Math.round(preview.getWidth() * scale));
                int targetH = Math.max(1, Math.round(preview.getHeight() * scale));
                ViewGroup.LayoutParams lp = ivFull.getLayoutParams();
                if (lp != null && (lp.width != targetW || lp.height != targetH)) {
                    lp.width = targetW;
                    lp.height = targetH;
                    ivFull.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    ivFull.setLayoutParams(lp);
                }
            });
        }

        tvPrompt.setText(item.prompt.isEmpty() ? item.fileName : item.prompt);
        String dateStr = DateFormat.format("yyyy-MM-dd HH:mm", new Date(item.createdAtMs)).toString();
        tvMeta.setText(item.model.isEmpty() ? dateStr : item.model + " • " + dateStr);

        btnPin.setOnClickListener(v -> {
            Uri uri = VisionGalleryStore.getShareableUriForGboard(ctx, item);
            if (uri != null) {
                dispatchCopyImage(ctx, uri, item.mimeType);
                sheet.dismiss();
            }
        });

        btnShare.setOnClickListener(v -> {
            Uri uri = VisionGalleryStore.getShareableUriForGboard(ctx, item);
            if (uri != null) {
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType(item.mimeType != null ? item.mimeType : "image/*");
                share.putExtra(Intent.EXTRA_STREAM, uri);
                share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(share, getString(R.string.vision_action_share)));
            }
        });

        btnDelete.setOnClickListener(v -> {
            VisionGalleryStore.deleteItem(ctx, item.id);
            sheet.dismiss();
            reloadGallery();
        });

        sheet.show();
    }

    private void showClearAllConfirmation() {
        if (!isAdded() || getContext() == null) return;
        Context ctx = requireContext();
        View sheetView = LayoutInflater.from(ctx).inflate(R.layout.bottom_sheet_delete_confirm, null);
        FloatingBottomSheet sheet = new FloatingBottomSheet(ctx).setDestructiveDeleteMode(true);
        sheet.setContentView(sheetView);

        TextView tvTitle = sheetView.findViewById(R.id.tv_delete_title);
        TextView tvMsg = sheetView.findViewById(R.id.tv_delete_message);
        MaterialButton btnCancel = sheetView.findViewById(R.id.btn_cancel);
        MaterialButton btnDelete = sheetView.findViewById(R.id.btn_delete);

        tvTitle.setText(R.string.vision_action_clear_all);
        tvMsg.setText(R.string.vision_clear_all_confirm);
        btnDelete.setText(R.string.vision_action_clear_all);

        btnCancel.setOnClickListener(v -> sheet.dismiss());
        btnDelete.setOnClickListener(v -> {
            VisionGalleryStore.clearAll(ctx);
            sheet.dismiss();
            reloadGallery();
        });
        sheet.show();
    }

    public static void dispatchPinToGboard(Context ctx, Uri contentUri) {
        dispatchCopyImage(ctx, contentUri, "image/png");
    }

    public static void applyRoundedOutline(View view, float radiusPx) {
        if (view == null) return;
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline outline) {
                if (v.getWidth() > 0 && v.getHeight() > 0) {
                    outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radiusPx);
                }
            }
        });
        view.setClipToOutline(true);
    }

    public static void dispatchCopyImage(Context ctx, Uri contentUri, String mimeType) {
        if (ctx == null || contentUri == null) return;
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                String safeMime = (mimeType != null && mimeType.startsWith("image/"))
                        ? mimeType : "image/jpeg";
                ClipData clip = ClipData.newUri(ctx.getContentResolver(), "KGPT AI Image", contentUri);
                if (clip.getDescription() != null && !clip.getDescription().hasMimeType("image/*")) {
                    clip = new ClipData("KGPT AI Image", new String[]{safeMime}, new ClipData.Item(contentUri));
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && clip.getDescription() != null) {
                    PersistableBundle extras = new PersistableBundle();
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false);
                    }
                    clip.getDescription().setExtras(extras);
                }
                cm.setPrimaryClip(clip);
            }
            Toast.makeText(ctx, R.string.vision_toast_pinned, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }
}
