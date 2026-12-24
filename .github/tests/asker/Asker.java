package com.shomer.test.asker;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import java.io.InputStream;

/** Stands in for another app: asks Files to choose a file, or opens a folder from its own task, and logs what came back. */
public class Asker extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) return;
        if (getIntent().getBooleanExtra("folder", false)) {
            startActivity(new Intent(Intent.ACTION_VIEW)
                .setPackage("com.shomer.files")
                .setDataAndType(Uri.parse("content://com.shomer.test.asker/none"), "vnd.android.document/directory")
                .putExtra("org.openintents.extra.ABSOLUTE_PATH", "/sdcard/Download"));
            return;
        }
        startActivityForResult(new Intent(getIntent().getStringExtra("ask"))
            .setPackage("com.shomer.files")
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra("org.openintents.extra.ABSOLUTE_PATH", "/sdcard/Download"), 1);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        String said = "nothing";
        if (result == RESULT_OK && data != null && data.getData() != null) {
            try (InputStream in = getContentResolver().openInputStream(data.getData())) {
                byte[] bytes = new byte[64];
                said = new String(bytes, 0, Math.max(0, in.read(bytes)));
            } catch (Exception e) {
                said = e.toString();
            }
        }
        Log.i("Asker", "GOT [" + said + "]");
    }
}
