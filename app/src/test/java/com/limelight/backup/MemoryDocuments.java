package com.limelight.backup;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsProvider;

import org.robolectric.Robolectric;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/** One folder of another app. */
public class MemoryDocuments extends DocumentsProvider {
    private static final String AUTHORITY = "com.example.documents";
    static final Uri TREE = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "primary:Backups");
    static File folder;

    static void install(File directory) {
        folder = directory;
        ProviderInfo info = new ProviderInfo();
        info.authority = AUTHORITY;
        info.exported = true;
        info.grantUriPermissions = true;
        info.readPermission = info.writePermission = android.Manifest.permission.MANAGE_DOCUMENTS;
        Queries.documents = Robolectric.buildContentProvider(MemoryDocuments.class).create(info).get();
        Robolectric.buildContentProvider(Queries.class).create(info);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor queryRoots(String[] projection) {
        return new MatrixCursor(new String[0]);
    }

    @Override
    public boolean isChildDocument(String parent, String document) {
        return true;
    }

    @Override
    public Cursor queryDocument(String id, String[] projection) {
        return new MatrixCursor(projection);
    }

    @Override
    public Cursor queryChildDocuments(String parent, String[] projection, String sortOrder) {
        MatrixCursor cursor = new MatrixCursor(projection);
        for (File file : folder.listFiles()) {
            MatrixCursor.RowBuilder row = cursor.newRow();
            row.add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, file.getName());
            row.add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, "primary:Backups/" + file.getName());
        }
        return cursor;
    }

    private static File file(String id) {
        return new File(folder, id.substring(id.lastIndexOf('/') + 1));
    }

    @Override
    public String createDocument(String parent, String mimeType, String name) throws FileNotFoundException {
        try {
            if (!new File(folder, name).createNewFile()) {
                throw new FileNotFoundException();
            }
        } catch (IOException e) {
            throw new FileNotFoundException(e.toString());
        }
        return parent + "/" + name;
    }

    @Override
    public void deleteDocument(String id) throws FileNotFoundException {
        if (!file(id).delete()) {
            throw new FileNotFoundException(id);
        }
    }

    @Override
    public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal signal) throws FileNotFoundException {
        return ParcelFileDescriptor.open(file(id), ParcelFileDescriptor.parseMode(mode));
    }

    /** Robolectric uses a method for queries that Android does not use any more and that these providers refuse. */
    public static final class Queries extends ContentProvider {
        private static MemoryDocuments documents;

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] arguments, String sortOrder) {
            return documents.queryChildDocuments(DocumentsContract.getDocumentId(uri), projection, sortOrder);
        }

        @Override
        public Bundle call(String method, String argument, Bundle extras) {
            return documents.call(method, argument, extras);
        }

        @Override
        public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
            return documents.openFile(uri, mode);
        }

        @Override
        public String getType(Uri uri) {
            return null;
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int delete(Uri uri, String selection, String[] arguments) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] arguments) {
            throw new UnsupportedOperationException();
        }
    }
}
