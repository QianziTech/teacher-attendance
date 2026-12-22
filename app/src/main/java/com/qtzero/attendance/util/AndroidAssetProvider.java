package com.qtzero.attendance.util;

import android.content.Context;

import com.qtzero.attendance.web.AssetProvider;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

public final class AndroidAssetProvider implements AssetProvider {
    private final Context appContext;

    public AndroidAssetProvider(Context context) {
        this.appContext = context.getApplicationContext();
    }

    @Override
    public byte[] loadAsset(String name) throws IOException {
        try (InputStream in = appContext.getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }
}