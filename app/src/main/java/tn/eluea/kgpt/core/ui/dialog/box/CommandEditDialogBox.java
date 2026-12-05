/*
 * Copyright (c) 2025 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.core.ui.dialog.box;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.os.Bundle;
import android.view.View;
import android.content.Context;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;

import tn.eluea.kgpt.R;
import tn.eluea.kgpt.core.data.ConfigContainer;
import tn.eluea.kgpt.core.ui.dialog.DialogBoxManager;
import tn.eluea.kgpt.core.ui.dialog.DialogType;
import tn.eluea.kgpt.instruction.command.GenerativeAICommand;
import tn.eluea.kgpt.instruction.command.SimpleGenerativeAICommand;

import android.view.ContextThemeWrapper;
import tn.eluea.kgpt.util.MaterialYouManager;

public class CommandEditDialogBox extends DialogBox {
    public CommandEditDialogBox(DialogBoxManager dialogManager, Activity parent,
            Bundle inputBundle, ConfigContainer configContainer) {
        super(dialogManager, parent, inputBundle, configContainer);
    }

    @Override
    protected Dialog build() {
        safeguardCommands();

        tn.eluea.kgpt.ui.main.FloatingBottomSheet sheet = new tn.eluea.kgpt.ui.main.FloatingBottomSheet(getContext());

        // Use Activity Context directly to ensure Theme and Dynamic Colors are
        // preserved and TextInputLayout works
        Context themedContext = getContext();

        View layout = android.view.LayoutInflater.from(themedContext).inflate(R.layout.dialog_command_edit, null);

        TextInputEditText prefixEditText = layout.findViewById(R.id.edit_prefix);
        TextInputEditText messageEditText = layout.findViewById(R.id.edit_message);
        TextView tvTitle = layout.findViewById(R.id.tv_title);
        MaterialButton btnCancel = layout.findViewById(R.id.btn_cancel);
        MaterialButton btnSave = layout.findViewById(R.id.btn_save);
        MaterialButton btnDelete = layout.findViewById(R.id.btn_delete);
        ImageView headerIcon = layout.findViewById(R.id.iv_header_icon);
        View headerIconContainer = layout.findViewById(R.id.icon_container);

        if (headerIcon != null) {
            tn.eluea.kgpt.core.ui.dialog.utils.DialogUiUtils.applyMaterialYouTints(themedContext, headerIcon,
                    headerIconContainer);
        }

        final int commandIndex = getConfig().focusCommandIndex;
        if (commandIndex >= 0) {
            if (commandIndex >= getConfig().commands.size()) {
                // Should not happen, but safe guard
                try {
                    sheet.dismiss();
                } catch (Exception e) {
                    android.util.Log.w("CommandEditDialogBox", "Dismiss guard error: " + e.getMessage());
                }
                return sheet;
            }
            GenerativeAICommand command = getConfig().commands.get(commandIndex);
            String displayPrefix = command.getCommandPrefix();
            if (displayPrefix.startsWith("/")) {
                displayPrefix = displayPrefix.substring(1);
            }
            prefixEditText.setText(displayPrefix);
            messageEditText.setText(command.getTweakMessage());
            tvTitle.setText(R.string.edit_command_title);
            btnDelete.setVisibility(View.VISIBLE);
        } else {
            tvTitle.setText(R.string.new_command_title);
            btnDelete.setVisibility(View.GONE);
        }

        btnCancel.setOnClickListener(v -> {
            sheet.dismiss();
            switchToDialog(DialogType.EditCommandsList);
        });

        btnSave.setOnClickListener(v -> {
            int commandPos = commandIndex;

            String prefix = prefixEditText.getText().toString().trim();
            // Remove leading slash if user added it
            if (prefix.startsWith("/")) {
                prefix = prefix.substring(1);
            }
            String message = messageEditText.getText().toString().trim();

            if (prefix.isEmpty()) {
                prefixEditText.setError(getContext().getString(R.string.error_prefix_empty));
                return;
            }

            if (message.isEmpty()) {
                messageEditText.setError(getContext().getString(R.string.error_message_empty));
                return;
            }

            // H2: parity with the in-app editor — case-insensitive duplicates
            // and built-in prefix protection (inline-ask + static "s").
            final String finalPrefix = prefix;
            String lowerPrefix = finalPrefix.toLowerCase(java.util.Locale.ROOT);
            long similarCount = getConfig().commands.stream()
                    .filter((c) -> lowerPrefix.equalsIgnoreCase(c.getCommandPrefix()))
                    .count();
            if ((commandPos == -1 && similarCount >= 1)
                    || (commandPos >= 0 && similarCount >= 2)) {
                Toast.makeText(getContext(), R.string.error_duplicate_command, Toast.LENGTH_LONG).show();
                return;
            }
            if (tn.eluea.kgpt.instruction.command.CommandManager.isBuiltInCommand(lowerPrefix)
                    && (commandPos == -1 || !lowerPrefix.equalsIgnoreCase(
                            getConfig().commands.get(commandPos).getCommandPrefix()))) {
                prefixEditText.setError(getContext().getString(R.string.error_prefix_reserved));
                return;
            }

            if (commandPos >= 0) {
                getConfig().commands.remove(commandPos);
            } else {
                commandPos = getConfig().commands.size();
            }

            getConfig().commands.add(commandPos, new SimpleGenerativeAICommand(prefix, message));

            // Save immediately to ContentProvider and notify listeners
            getConfig().markCommandsDirty();
            getConfig().saveToProvider();

            // Send broadcast to notify CommandManager of the change
            android.content.Intent broadcastIntent = new android.content.Intent(
                    tn.eluea.kgpt.ui.UiInteractor.ACTION_DIALOG_RESULT);
            broadcastIntent.putExtra(tn.eluea.kgpt.ui.UiInteractor.EXTRA_COMMAND_LIST,
                    tn.eluea.kgpt.instruction.command.Commands.encodeCommands(getConfig().commands));
            tn.eluea.kgpt.ui.UiInteractor.sendDialogResultBroadcast(getContext(), broadcastIntent);

            // Go back to command list instead of closing
            sheet.dismiss();
            switchToDialog(DialogType.EditCommandsList);
        });

        btnDelete.setOnClickListener(v -> {
            String cmdPrefix = getConfig().commands.get(commandIndex).getCommandPrefix();
            androidx.appcompat.app.AlertDialog confirmDialog = new com.google.android.material.dialog.MaterialAlertDialogBuilder(
                    themedContext)
                    .setTitle(R.string.title_delete_command)
                    .setMessage(themedContext.getString(R.string.confirm_delete_command_msg, cmdPrefix))
                    .setPositiveButton(R.string.action_delete, null)
                    .setNegativeButton(android.R.string.cancel, null)
                    .create();
            confirmDialog.setOnShowListener(d -> {
                tn.eluea.kgpt.util.DialogMotionHelper.bindAlertButton(
                        confirmDialog,
                        android.content.DialogInterface.BUTTON_POSITIVE,
                        () -> {
                            getConfig().commands.remove(commandIndex);
                            getConfig().markCommandsDirty();
                            getConfig().saveToProvider();

                            android.content.Intent broadcastIntent = new android.content.Intent(
                                    tn.eluea.kgpt.ui.UiInteractor.ACTION_DIALOG_RESULT);
                            broadcastIntent.putExtra(tn.eluea.kgpt.ui.UiInteractor.EXTRA_COMMAND_LIST,
                                    tn.eluea.kgpt.instruction.command.Commands.encodeCommands(getConfig().commands));
                            tn.eluea.kgpt.ui.UiInteractor.sendDialogResultBroadcast(getContext(), broadcastIntent);

                            sheet.dismiss();
                            switchToDialog(DialogType.EditCommandsList);
                        });
                tn.eluea.kgpt.util.DialogMotionHelper.bindAlertButton(
                        confirmDialog,
                        android.content.DialogInterface.BUTTON_NEGATIVE,
                        null);
            });
            tn.eluea.kgpt.util.DialogMotionHelper.attach(confirmDialog);
            confirmDialog.show();
        });

        // Back Button
        View btnBackHeader = layout.findViewById(R.id.btn_back_header);
        if (btnBackHeader != null) {
            btnBackHeader.setOnClickListener(v -> {
                sheet.dismiss();
                switchToDialog(DialogType.EditCommandsList);
            });
        }

        // Tints
        tn.eluea.kgpt.core.ui.dialog.utils.DialogUiUtils.applyButtonTheme(themedContext, btnSave);

        sheet.setContentView(layout);
        return sheet;
    }

}
