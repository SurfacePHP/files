package dev.surfacephp.plugins.files;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Base64;
import dev.surfacephp.app.SurfacePlugin;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import org.json.JSONObject;
import org.json.JSONException;

public final class Files implements SurfacePlugin {
    private static final int REQUEST_CODE = 4301;
    private static final int MAX_BYTES = 1024 * 1024;
    private Consumer<JSONObject> pending;
    private ContentResolver resolver;
    private boolean streaming;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private InputStream stream;
    private String streamId;

    private static JSONObject success(Object value) {
        try {
            return new JSONObject().put("ok", true).put("value", value);
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static JSONObject error(String message) {
        try {
            return new JSONObject().put("ok", false).put("error", message);
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @Override
    public void call(Activity activity, String operation, JSONObject payload, Consumer<JSONObject> complete) {
        if (operation.equals("read") || operation.equals("close")) {
            worker.execute(() -> streamOperation(operation, payload, complete));
            return;
        }
        if (!operation.equals("pick") && !operation.equals("open")) {
            complete.accept(error("Unknown operation"));
            return;
        }
        if (pending != null) {
            complete.accept(error("A document picker is already open"));
            return;
        }
        Object mime = payload.opt("mimeType");
        if (!(mime instanceof String) || !((String) mime).matches("[A-Za-z0-9*.+_-]+/[A-Za-z0-9*.+_-]+")) {
            complete.accept(error("Invalid MIME type"));
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType((String) mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        pending = complete;
        streaming = operation.equals("open");
        resolver = activity.getContentResolver();
        try {
            activity.startActivityForResult(intent, REQUEST_CODE);
        } catch (RuntimeException failure) {
            pending = null;
            resolver = null;
            complete.accept(error("Cannot launch document picker"));
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_CODE || pending == null) return;
        Consumer<JSONObject> complete = pending;
        ContentResolver content = resolver;
        boolean openStream = streaming;
        pending = null;
        resolver = null;
        if (resultCode == Activity.RESULT_CANCELED) {
            complete.accept(success(JSONObject.NULL));
            return;
        }
        Uri uri = data == null ? null : data.getData();
        if (resultCode != Activity.RESULT_OK || uri == null || !"content".equals(uri.getScheme())) {
            complete.accept(error("No readable document returned"));
            return;
        }
        worker.execute(() -> {
            if (openStream) {
                openDocument(content, uri, complete);
                return;
            }
            try (InputStream input = content.openInputStream(uri);
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                if (input == null) throw new IllegalStateException();
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (output.size() + count > MAX_BYTES) {
                        complete.accept(error("Selected document exceeds the 1 MiB limit"));
                        return;
                    }
                    output.write(buffer, 0, count);
                }
                String mimeType = content.getType(uri);
                complete.accept(success(new JSONObject()
                    .put("mimeType", mimeType == null ? JSONObject.NULL : mimeType)
                    .put("size", output.size())
                    .put("base64", Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP))));
            } catch (Exception failure) {
                complete.accept(error("Cannot read selected document"));
            }
        });
    }

    private void openDocument(ContentResolver content, Uri uri, Consumer<JSONObject> complete) {
        try {
            closeStream();
            String name = null;
            Long size = null;
            try (Cursor cursor = content.query(uri, new String[]{
                    OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    int sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE);
                    if (nameColumn >= 0) name = cursor.getString(nameColumn);
                    if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) size = cursor.getLong(sizeColumn);
                }
            }
            stream = content.openInputStream(uri);
            if (stream == null) throw new IllegalStateException();
            streamId = UUID.randomUUID().toString();
            String mimeType = content.getType(uri);
            complete.accept(success(new JSONObject()
                .put("id", streamId)
                .put("name", name == null ? JSONObject.NULL : name)
                .put("size", size == null ? JSONObject.NULL : size)
                .put("mimeType", mimeType == null ? JSONObject.NULL : mimeType)));
        } catch (Exception failure) {
            closeStream();
            complete.accept(error("Cannot open selected document"));
        }
    }

    private void streamOperation(String operation, JSONObject payload, Consumer<JSONObject> complete) {
        if (stream == null || !streamId.equals(payload.optString("id"))) {
            complete.accept(error("Document stream is closed or unknown"));
            return;
        }
        if (operation.equals("close")) {
            closeStream();
            complete.accept(success(true));
            return;
        }
        try {
            byte[] buffer = new byte[64 * 1024];
            int count = stream.read(buffer);
            complete.accept(success(new JSONObject()
                .put("base64", count < 0 ? "" : Base64.encodeToString(buffer, 0, count, Base64.NO_WRAP))
                .put("eof", count < 0)));
        } catch (Exception failure) {
            closeStream();
            complete.accept(error("Cannot read document stream"));
        }
    }

    private void closeStream() {
        if (stream != null) {
            try {
                stream.close();
            } catch (Exception ignored) {}
        }
        stream = null;
        streamId = null;
    }
}
