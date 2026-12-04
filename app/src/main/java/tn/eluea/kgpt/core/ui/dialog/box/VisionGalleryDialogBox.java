/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.core.ui.dialog.box;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import java.util.List;

import tn.eluea.kgpt.R;
import tn.eluea.kgpt.core.data.ConfigContainer;
import tn.eluea.kgpt.core.ui.dialog.DialogBoxManager;
import tn.eluea.kgpt.features.vision.VisionGalleryStore;
import tn.eluea.kgpt.ui.lab.vision.VisionGalleryAdapter;
import tn.eluea.kgpt.ui.lab.vision.VisionGalleryFragment;
import tn.eluea.kgpt.ui.main.FloatingBottomSheet;

/**
 * Floating AI Gallery Bottom Sheet launched anywhere via the /vg trigger in Gboard.
 * Uses the clean Apple Photos Library 3-column grid design and copies tapped images to clipboard.
 */
public class VisionGalleryDialogBox extends DialogBox {

    private VisionGalleryAdapter mAdapter;

    public VisionGalleryDialogBox(
            DialogBoxManager dialogManager,
            Activity parent,
            Bundle inputBundle,
            ConfigContainer configContainer) {
        super(dialogManager, parent, inputBundle, configContainer);
    }

    @Override
    protected Dialog build() {
        Context ctx = getContext();
        FloatingBottomSheet sheet = new FloatingBottomSheet(ctx);
        View layout = LayoutInflater.from(ctx)
                .inflate(R.layout.dialog_vision_gallery, null);

        TextView tvCount = layout.findViewById(R.id.tv_dialog_gallery_count);
        RecyclerView rv = layout.findViewById(R.id.rv_dialog_gallery);
        TextView tvEmpty = layout.findViewById(R.id.tv_dialog_gallery_empty);
        MaterialButton btnClose = layout.findViewById(R.id.btn_close_gallery);

        Context themedCtx = sheet.getContext();
        List<VisionGalleryStore.GalleryItem> items = VisionGalleryStore.listItems(ctx);
        if (tvCount != null) {
            tvCount.setText(ctx.getString(R.string.vision_gallery_count_fmt, items.size()));
        }

        if (items.isEmpty()) {
            tvEmpty.setVisibility(View.VISIBLE);
            rv.setVisibility(View.GONE);
        } else {
            tvEmpty.setVisibility(View.GONE);
            rv.setVisibility(View.VISIBLE);
            VisionGalleryFragment.applyRoundedOutline(
                    rv, themedCtx.getResources().getDimension(R.dimen.radius_card_in_sheet));
            rv.setLayoutManager(new GridLayoutManager(themedCtx, 3));
            mAdapter = new VisionGalleryAdapter(ctx, items, item -> {
                Uri uri = VisionGalleryStore.getShareableUriForGboard(ctx, item);
                if (uri != null) {
                    VisionGalleryFragment.dispatchCopyImage(ctx, uri, item.mimeType);
                }
                sheet.dismiss();
            });
            rv.setAdapter(mAdapter);
        }

        btnClose.setOnClickListener(v -> sheet.dismiss());
        sheet.setOnDismissListener(d -> {
            if (mAdapter != null) {
                mAdapter.release();
                mAdapter = null;
            }
        });

        sheet.setContentView(layout);
        return sheet;
    }
}
