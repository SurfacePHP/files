package dev.surfacephp.plugins.files;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Intent;
import android.net.Uri;
import android.util.Base64;
import dev.surfacephp.app.SurfacePlugin;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.function.Consumer;
import org.json.JSONObject;
import org.json.JSONException;

public final class Files implements SurfacePlugin {
    private static final int REQUEST_CODE = 4301;
    private static final int MAX_BYTES = 1024 * 1024;
    private Consumer<JSONObject> pending;
    private ContentResolver resolver;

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
        if (!operation.equals("pick")) {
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
        new Thread(() -> {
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
        }, "surface-document-read").start();
    }
}
