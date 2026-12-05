/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.ui.main.adapters;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;

import java.util.ArrayList;
import java.util.List;

import tn.eluea.kgpt.R;
import tn.eluea.kgpt.llm.LanguageModel;
import tn.eluea.kgpt.llm.model.CustomProvider;

public class ModelsAdapter extends RecyclerView.Adapter<ModelsAdapter.ModelViewHolder> {

    public static class ProviderItem {
        public enum Type { BUILTIN, CUSTOM }
        public final Type type;
        public final LanguageModel builtinModel;
        public final CustomProvider customProvider;

        public ProviderItem(LanguageModel builtinModel) {
            this.type = Type.BUILTIN;
            this.builtinModel = builtinModel;
            this.customProvider = null;
        }

        public ProviderItem(CustomProvider customProvider) {
            this.type = Type.CUSTOM;
            this.builtinModel = null;
            this.customProvider = customProvider;
        }
    }

    public interface OnModelSelectedListener {
        void onBuiltinModelSelected(LanguageModel model);
        void onCustomProviderSelected(CustomProvider provider);
        void onEditCustomProvider(CustomProvider provider);
    }

    private final List<ProviderItem> items = new ArrayList<>();
    private final java.util.Set<ModelViewHolder> activeHolders =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    private LanguageModel selectedBuiltinModel;
    private String selectedCustomProviderId;
    private final OnModelSelectedListener listener;
    private boolean hostPaused = false;

    public ModelsAdapter(List<LanguageModel> builtinModels,
                         List<CustomProvider> customProviders,
                         LanguageModel selectedBuiltinModel,
                         String selectedCustomProviderId,
                         OnModelSelectedListener listener) {
        this.selectedBuiltinModel = selectedBuiltinModel;
        this.selectedCustomProviderId = selectedCustomProviderId;
        this.listener = listener;
        updateData(builtinModels, customProviders, selectedBuiltinModel, selectedCustomProviderId);
    }

    private int findSelectedPosition() {
        for (int i = 0; i < items.size(); i++) {
            ProviderItem it = items.get(i);
            if (it.type == ProviderItem.Type.BUILTIN && it.builtinModel != null
                    && it.builtinModel.equals(selectedBuiltinModel)) return i;
            if (it.type == ProviderItem.Type.CUSTOM && it.customProvider != null
                    && it.customProvider.getId() != null
                    && it.customProvider.getId().equals(selectedCustomProviderId)) return i;
        }
        return -1;
    }

    public void updateData(List<LanguageModel> builtinModels,
                           List<CustomProvider> customProviders,
                           LanguageModel selectedBuiltinModel,
                           String selectedCustomProviderId) {
        this.selectedBuiltinModel = selectedBuiltinModel;
        this.selectedCustomProviderId = selectedCustomProviderId;
        this.items.clear();

        if (builtinModels != null) {
            for (LanguageModel m : builtinModels) {
                this.items.add(new ProviderItem(m));
            }
        }

        if (customProviders != null) {
            for (CustomProvider cp : customProviders) {
                this.items.add(new ProviderItem(cp));
            }
        }

        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ModelViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_model, parent, false);
        return new ModelViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ModelViewHolder holder, int position) {
        ProviderItem item = items.get(position);
        holder.bind(item);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @Override
    public void onViewAttachedToWindow(@NonNull ModelViewHolder holder) {
        super.onViewAttachedToWindow(holder);
        activeHolders.add(holder);
        if (holder.ambientGlareShader != null && !hostPaused
                && holder.ambientGlareShader.getVisibility() == View.VISIBLE) {
            holder.ambientGlareShader.onHostResume();
        }
    }

    @Override
    public void onViewDetachedFromWindow(@NonNull ModelViewHolder holder) {
        activeHolders.remove(holder);
        if (holder.ambientGlareShader != null) {
            holder.ambientGlareShader.onHostPause();
        }
        super.onViewDetachedFromWindow(holder);
    }

    @Override
    public void onViewRecycled(@NonNull ModelViewHolder holder) {
        activeHolders.remove(holder);
        super.onViewRecycled(holder);
        if (holder.ambientGlareShader != null) {
            holder.ambientGlareShader.stopLoop();
        }
    }

    public void onHostPause() {
        hostPaused = true;
        for (ModelViewHolder holder : activeHolders) {
            if (holder != null && holder.ambientGlareShader != null) {
                holder.ambientGlareShader.onHostPause();
            }
        }
    }

    public void onHostResume() {
        hostPaused = false;
        for (ModelViewHolder holder : activeHolders) {
            if (holder != null && holder.ambientGlareShader != null
                    && holder.ambientGlareShader.getVisibility() == View.VISIBLE) {
                holder.ambientGlareShader.onHostResume();
            }
        }
    }

    class ModelViewHolder extends RecyclerView.ViewHolder {
        private final MaterialCardView cardModel;
        private final FrameLayout iconContainer;
        private final ImageView ivProviderLogo;
        private final tn.eluea.kgpt.ui.view.AmbientGlareView ambientGlareShader;
        private final TextView tvModelName;

        ModelViewHolder(@NonNull View itemView) {
            super(itemView);
            cardModel = itemView.findViewById(R.id.card_model);
            iconContainer = itemView.findViewById(R.id.icon_container);
            ivProviderLogo = itemView.findViewById(R.id.iv_model_icon_static);
            ambientGlareShader = itemView.findViewById(R.id.ambient_glare_model);
            tvModelName = itemView.findViewById(R.id.tv_model_name);
        }

        void bind(ProviderItem item) {
            boolean isSelected;
            String label;
            int logoRes;

            if (item.type == ProviderItem.Type.BUILTIN) {
                label = item.builtinModel.label;
                isSelected = (selectedCustomProviderId == null && item.builtinModel == selectedBuiltinModel);
                logoRes = tn.eluea.kgpt.util.ProviderLogoHelper.getLogoRes(item.builtinModel);
            } else {
                label = item.customProvider.getName();
                isSelected = (selectedCustomProviderId != null && selectedCustomProviderId.equals(item.customProvider.getId()));
                logoRes = tn.eluea.kgpt.util.ProviderLogoHelper.getCustomProviderLogoRes();
            }

            tvModelName.setText(label);

            int colorSurfaceContainerHigh = com.google.android.material.color.MaterialColors.getColor(itemView,
                    com.google.android.material.R.attr.colorSurfaceContainerHigh);
            int colorOnSurfaceVariant = com.google.android.material.color.MaterialColors.getColor(itemView,
                    com.google.android.material.R.attr.colorOnSurfaceVariant);
            int colorOnSurface = com.google.android.material.color.MaterialColors.getColor(itemView,
                    com.google.android.material.R.attr.colorOnSurface, colorOnSurfaceVariant);
            int colorDivider = ContextCompat.getColor(itemView.getContext(), R.color.divider_color);

            boolean isRtl = itemView.getResources().getConfiguration().getLayoutDirection()
                    == View.LAYOUT_DIRECTION_RTL;

            if (isSelected) {
                tn.eluea.kgpt.ui.view.AmbientGlareView.GlassPalette p =
                        tn.eluea.kgpt.ui.view.AmbientGlareView.resolveGlassPalette(
                                itemView.getContext(), itemView);

                if (iconContainer != null) {
                    iconContainer.setScaleX(1f);
                    iconContainer.setScaleY(1f);
                    iconContainer.setBackgroundTintList(
                            android.content.res.ColorStateList.valueOf(p.badgeBg));
                }
                if (ivProviderLogo != null) {
                    ivProviderLogo.setImageResource(logoRes);
                    ivProviderLogo.setVisibility(View.VISIBLE);
                    ivProviderLogo.setColorFilter(p.iconTint);
                }

                cardModel.setStrokeColor(p.strokeColor);
                if (ambientGlareShader != null) {
                    ambientGlareShader.setMotionStyle(
                            tn.eluea.kgpt.ui.view.AmbientGlareView.STYLE_ORBITAL_RIM);
                    ambientGlareShader.configureShape(
                            22f, 38f, 2.4f, 2.80f, 0.0f,
                            1.60f, 0.12f, p.lightGlassMode ? 1.06f : 1.18f, 0.65f, 0.58f, 0.80f,
                            p.lightGlassMode ? 1.12f : 1.18f, p.lightGlassMode ? 0.05f : 0.045f, !isRtl);
                    ambientGlareShader.setPaletteColors(p.bg, p.cool, p.crest, p.front, p.lightGlassMode);
                    ambientGlareShader.setActive(true);
                    if (hostPaused) {
                        ambientGlareShader.onHostPause();
                    } else {
                        ambientGlareShader.onHostResume();
                    }
                }
                tvModelName.setTextColor(p.titleColor);
            } else {
                if (iconContainer != null) {
                    iconContainer.setScaleX(1f);
                    iconContainer.setScaleY(1f);
                    iconContainer.setBackgroundTintList(
                            android.content.res.ColorStateList.valueOf(colorSurfaceContainerHigh));
                }
                if (ivProviderLogo != null) {
                    ivProviderLogo.setImageResource(logoRes);
                    ivProviderLogo.setVisibility(View.VISIBLE);
                    int unselectedIconTint = tn.eluea.kgpt.ui.main.BottomSheetHelper
                            .ensureContrastingColor(colorOnSurface, colorSurfaceContainerHigh);
                    ivProviderLogo.setColorFilter(unselectedIconTint);
                }
                cardModel.setStrokeColor(colorDivider);
                if (ambientGlareShader != null) {
                    ambientGlareShader.setActive(false);
                }
                tvModelName.setTextColor(colorOnSurface);
            }

            cardModel.setOnClickListener(v -> {
                if (item.type == ProviderItem.Type.BUILTIN) {
                    int oldPos = findSelectedPosition();
                    selectedBuiltinModel = item.builtinModel;
                    selectedCustomProviderId = null;
                    // E4: rebind only the affected cells (full notify restarted
                    // every row's Lottie)
                    if (oldPos >= 0) notifyItemChanged(oldPos);
                    notifyItemChanged(getBindingAdapterPosition());
                    if (listener != null) {
                        listener.onBuiltinModelSelected(item.builtinModel);
                    }
                } else if (item.type == ProviderItem.Type.CUSTOM) {
                    int oldPos = findSelectedPosition();
                    selectedCustomProviderId = item.customProvider.getId();
                    selectedBuiltinModel = null;
                    if (oldPos >= 0) notifyItemChanged(oldPos);
                    notifyItemChanged(getBindingAdapterPosition());
                    if (listener != null) {
                        listener.onCustomProviderSelected(item.customProvider);
                    }
                }
            });

            // Long click on custom provider to edit/delete
            if (item.type == ProviderItem.Type.CUSTOM) {
                cardModel.setOnLongClickListener(v -> {
                    if (listener != null) {
                        listener.onEditCustomProvider(item.customProvider);
                    }
                    return true;
                });
            } else {
                cardModel.setOnLongClickListener(null);
            }
        }
    }
}
