/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.features.vision;

import android.content.ClipDescription;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.FileNotFoundException;

/**
 * Read-only, capability-token-scoped ContentProvider for sharing generated vision images with
 * Gboard clipboard, SystemUI, and paste targets across process boundaries.
 *
 * Every URI must present an unguessable 128-bit random token issued by {@link VisionGalleryStore};
 * directory listings and un-tokenized filenames are always denied.
 */
public final class VisionClipboardProvider extends ContentProvider {

    private static final String MIME_TYPE_COLUMN = "mime_type";
    private static final String[] DEFAULT_COLUMNS = {
            OpenableColumns.DISPLAY_NAME,
            OpenableColumns.SIZE
    };

    @Override
    public boolean onCreate() {
        return true;
    }

    @Nullable
    @Override
    public String getType(@NonNull Uri uri) {
        VisionGalleryStore.AuthorizedClipFile entry = resolveAuthorized(uri);
        return entry != null ? entry.mimeType : null;
    }

    @Nullable
    @Override
    public String[] getStreamTypes(@NonNull Uri uri, @NonNull String mimeTypeFilter) {
        VisionGalleryStore.AuthorizedClipFile entry = resolveAuthorized(uri);
        if (entry == null) {
            return null;
        }
        if (ClipDescription.compareMimeTypes(entry.mimeType, mimeTypeFilter)) {
            return new String[]{entry.mimeType};
        }
        return null;
    }

    @Nullable
    @Override
    public Cursor query(
            @NonNull Uri uri,
            @Nullable String[] projection,
            @Nullable String selection,
            @Nullable String[] selectionArgs,
            @Nullable String sortOrder) {
        VisionGalleryStore.AuthorizedClipFile entry = resolveAuthorized(uri);
        if (entry == null) {
            return null;
        }

        String[] cols = (projection != null && projection.length > 0) ? projection : DEFAULT_COLUMNS;
        String[] resultCols = new String[cols.length];
        Object[] values = new Object[cols.length];
        int count = 0;

        for (String col : cols) {
            if (OpenableColumns.DISPLAY_NAME.equals(col)) {
                resultCols[count] = OpenableColumns.DISPLAY_NAME;
                values[count++] = entry.file.getName();
            } else if (OpenableColumns.SIZE.equals(col)) {
                resultCols[count] = OpenableColumns.SIZE;
                values[count++] = entry.file.length();
            } else if (MIME_TYPE_COLUMN.equals(col)) {
                resultCols[count] = MIME_TYPE_COLUMN;
                values[count++] = entry.mimeType;
            }
        }

        if (count == 0) {
            return new MatrixCursor(new String[0], 0);
        }

        String[] trimmedCols = java.util.Arrays.copyOf(resultCols, count);
        Object[] trimmedVals = java.util.Arrays.copyOf(values, count);
        MatrixCursor cursor = new MatrixCursor(trimmedCols, 1);
        cursor.addRow(trimmedVals);
        return cursor;
    }

    @Nullable
    @Override
    public ParcelFileDescriptor openFile(@NonNull Uri uri, @NonNull String mode)
            throws FileNotFoundException {
        enforceReadOnlyMode(mode);
        VisionGalleryStore.AuthorizedClipFile entry = resolveAuthorized(uri);
        if (entry == null) {
            throw new FileNotFoundException("Unauthorized or missing vision clip URI");
        }
        return ParcelFileDescriptor.open(entry.file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Nullable
    @Override
    public AssetFileDescriptor openAssetFile(@NonNull Uri uri, @NonNull String mode)
            throws FileNotFoundException {
        enforceReadOnlyMode(mode);
        VisionGalleryStore.AuthorizedClipFile entry = resolveAuthorized(uri);
        if (entry == null) {
            throw new FileNotFoundException("Unauthorized or missing vision clip URI");
        }
        ParcelFileDescriptor pfd =
                ParcelFileDescriptor.open(entry.file, ParcelFileDescriptor.MODE_READ_ONLY);
        return new AssetFileDescriptor(pfd, 0, entry.file.length());
    }

    @Nullable
    @Override
    public AssetFileDescriptor openTypedAssetFile(
            @NonNull Uri uri,
            @NonNull String mimeTypeFilter,
            @Nullable Bundle opts) throws FileNotFoundException {
        VisionGalleryStore.AuthorizedClipFile entry = resolveAuthorized(uri);
        if (entry == null) {
            throw new FileNotFoundException("Unauthorized or missing vision clip URI");
        }
        if (!ClipDescription.compareMimeTypes(entry.mimeType, mimeTypeFilter)) {
            throw new FileNotFoundException("Unsupported MIME type filter: " + mimeTypeFilter);
        }
        ParcelFileDescriptor pfd =
                ParcelFileDescriptor.open(entry.file, ParcelFileDescriptor.MODE_READ_ONLY);
        return new AssetFileDescriptor(pfd, 0, entry.file.length());
    }

    @Nullable
    @Override
    public Uri insert(@NonNull Uri uri, @Nullable ContentValues values) {
        throw new UnsupportedOperationException("VisionClipboardProvider is read-only");
    }

    @Override
    public int delete(@NonNull Uri uri, @Nullable String selection, @Nullable String[] selectionArgs) {
        throw new UnsupportedOperationException("VisionClipboardProvider is read-only");
    }

    @Override
    public int update(
            @NonNull Uri uri,
            @Nullable ContentValues values,
            @Nullable String selection,
            @Nullable String[] selectionArgs) {
        throw new UnsupportedOperationException("VisionClipboardProvider is read-only");
    }

    @Nullable
    private VisionGalleryStore.AuthorizedClipFile resolveAuthorized(@NonNull Uri uri) {
        Context context = getContext();
        if (context == null) {
            return null;
        }
        return VisionGalleryStore.resolveAuthorizedClipFile(context, uri);
    }

    private static void enforceReadOnlyMode(@Nullable String mode) {
        if (mode == null || (!"r".equals(mode) && !"rt".equals(mode))) {
            throw new SecurityException("Read-only provider: unsupported mode " + mode);
        }
    }
}
