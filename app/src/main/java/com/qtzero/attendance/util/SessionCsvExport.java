package com.qtzero.attendance.util;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import com.qtzero.attendance.AppContainer;
import com.qtzero.attendance.data.model.SessionExportRow;

import java.io.OutputStream;
import java.util.List;

/**
 * 场次 CSV 导出：统计页场次卡片与签到结果详情页共用同一套 SAF 创建与写入流程。
 */
public final class SessionCsvExport {
    public interface Callback {
        void onSuccess(int rowCount);

        void onError(Throwable error);
    }

    private SessionCsvExport() {
    }

    public static String fileName(long sessionId) {
        return "考勤场次_" + sessionId + ".csv";
    }

    public static Intent createDocumentIntent(long sessionId) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/csv");
        intent.putExtra(Intent.EXTRA_TITLE, fileName(sessionId));
        return intent;
    }

    public static void writeAsync(AppContainer container, final Context appContext, final long sessionId,
                                  final Uri uri, final Callback callback) {
        container.runTask(() -> {
            List<SessionExportRow> rows = container.getRepository().getSessionExportRows(sessionId);
            OutputStream out = appContext.getContentResolver().openOutputStream(uri, "w");
            if (out == null) {
                throw new IllegalStateException("无法打开导出文件");
            }
            try {
                CsvExporter.write(out, rows);
            } finally {
                out.close();
            }
            return rows.size();
        }, new AppContainer.TaskCallback<Integer>() {
            @Override
            public void onSuccess(Integer value) {
                callback.onSuccess(value);
            }

            @Override
            public void onError(Throwable error) {
                callback.onError(error);
            }
        });
    }
}