/*
 * Copyright (c) 2025 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.ui.lab;

import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import tn.eluea.kgpt.R;
import tn.eluea.kgpt.core.downloader.DownloaderBridge;
import tn.eluea.kgpt.core.downloader.SplitCompatVerifier;
import tn.eluea.kgpt.core.downloader.SplitDownloaderManager;
import tn.eluea.kgpt.ui.main.MainActivity;

public class LabFragment extends Fragment {

    private final ActivityResultLauncher<String[]> localSplitApkLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(),
            (Uri uri) -> {
                if (uri != null && isAdded()) {
                    SplitDownloaderManager.installFromUri(requireContext(), uri, new SplitDownloaderManager.ActionCallback() {
                        @Override
                        public void onComplete(boolean success, String message) {
                            if (!isAdded()) return;
                            if (success) {
                                Toast.makeText(requireContext(), R.string.split_downloader_installed_toast, Toast.LENGTH_SHORT).show();
                                SplitDownloaderManager.openDownloaderAfterInstall(requireContext());
                            } else {
                                Toast.makeText(requireContext(),
                                        message != null ? message : "Failed to install Split APK",
                                        Toast.LENGTH_LONG).show();
                            }
                        }
                    });
                }
            }
    );

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_lab, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        initViews(view);
        applyAmoledIfNeeded();
        // Lab is now a main navigation tab, so we don't set dock action here
        // The navigation dock will be shown by default
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        // Lab is a main navigation tab, nothing to clean up
    }

    private void initViews(View view) {
        // App Triggers feature
        view.findViewById(R.id.card_app_triggers).setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).navigateToAppTrigger();
            }
        });

        // Text Actions feature
        view.findViewById(R.id.card_text_actions).setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).navigateToTextActions();
            }
        });

        // Gboard Vision feature
        View cardVision = view.findViewById(R.id.card_gboard_vision);
        if (cardVision != null) {
            cardVision.setOnClickListener(v -> {
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).navigateToGboardVision();
                }
            });
        }

        // Media Downloader feature (Modular Split APK)
        View cardDownloader = view.findViewById(R.id.card_media_downloader);
        if (cardDownloader != null) {
            cardDownloader.setOnClickListener(v -> {
                DownloaderBridge.Provider provider = DownloaderBridge.getProvider(requireContext());
                if (provider != null) {
                    provider.openDownloaderSettings(requireContext());
                } else {
                    if (SplitDownloaderManager.isSplitInstalled(requireContext())
                            && !SplitCompatVerifier.isInstalledSplitCompatible(requireContext())) {
                        Toast.makeText(requireContext(),
                                R.string.split_downloader_incompatible_installed,
                                Toast.LENGTH_LONG).show();
                    }
                    SplitDownloaderBottomSheet.showInstallSheet(
                            requireContext(),
                            () -> localSplitApkLauncher.launch(new String[]{
                                    "application/vnd.android.package-archive", "*/*"
                            }),
                            () -> {
                                if (!isAdded()) return;
                                SplitDownloaderManager.openDownloaderAfterInstall(requireContext());
                            }
                    );
                }
            });
        }
    }

    private void applyAmoledIfNeeded() {
        boolean isDarkMode = tn.eluea.kgpt.ui.main.BottomSheetHelper.isDarkMode(requireContext());
        boolean isAmoled = tn.eluea.kgpt.ui.main.BottomSheetHelper.isAmoledMode(requireContext());

        if (isDarkMode && isAmoled) {
            View root = getView() != null ? getView().findViewById(R.id.root_layout) : null;
            if (root != null) {
                root.setBackgroundColor(
                        androidx.core.content.ContextCompat.getColor(requireContext(), R.color.background_amoled));
            }
        }
    }
}
