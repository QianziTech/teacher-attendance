package com.qtzero.attendance;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.qtzero.attendance.ble.BleEntryManager;
import com.qtzero.attendance.data.Repository;
import com.qtzero.attendance.domain.AttendanceService;
import com.qtzero.attendance.domain.TimeProvider;
import com.qtzero.attendance.domain.TokenManager;
import com.qtzero.attendance.util.AndroidAssetProvider;
import com.qtzero.attendance.util.AppConfig;
import com.qtzero.attendance.web.WebEntryManager;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

public final class AppContainer {
    public interface Task<T> {
        T run() throws Exception;
    }

    public interface TaskCallback<T> {
        void onSuccess(T value);

        void onError(Throwable error);
    }

    private final Repository repository;
    private final TokenManager tokenManager;
    private final AttendanceService attendanceService;
    private final WebEntryManager webEntryManager;
    private final BleEntryManager bleEntryManager;
    private final AttendanceCoordinator coordinator;
    private final SharedPreferences prefs;
    private final ExecutorService ioExecutor;
    private final ExecutorService bleExecutor;
    private final Handler mainHandler;

    public AppContainer(Context context) {
        Context appContext = context.getApplicationContext();
        this.repository = new Repository(appContext);
        this.tokenManager = new TokenManager();
        this.attendanceService = new AttendanceService(repository, tokenManager, TimeProvider.SYSTEM);
        AndroidAssetProvider assetProvider = new AndroidAssetProvider(appContext);
        this.webEntryManager = new WebEntryManager(attendanceService, assetProvider, TimeProvider.SYSTEM);
        this.prefs = appContext.getSharedPreferences(AppConfig.PREFS, Context.MODE_PRIVATE);
        final AtomicInteger counter = new AtomicInteger(0);
        ThreadFactory factory = r -> {
            Thread t = new Thread(r, "app-io-" + counter.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
        this.ioExecutor = Executors.newFixedThreadPool(2, factory);
        this.bleExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "ble-io");
            t.setDaemon(true);
            return t;
        });
        this.bleEntryManager = new BleEntryManager(appContext, attendanceService, TimeProvider.SYSTEM,
                bleExecutor, getBleTimeoutSec() * 1000L);
        this.coordinator = new AttendanceCoordinator(attendanceService, webEntryManager, bleEntryManager);
        this.mainHandler = new Handler(Looper.getMainLooper());
    }

    public Repository getRepository() {
        return repository;
    }

    public AttendanceService getAttendanceService() {
        return attendanceService;
    }

    public AttendanceCoordinator getCoordinator() {
        return coordinator;
    }

    public WebEntryManager getWebEntryManager() {
        return webEntryManager;
    }

    public BleEntryManager getBleEntryManager() {
        return bleEntryManager;
    }

    public SharedPreferences getPrefs() {
        return prefs;
    }

    public int getHttpPort() {
        return prefs.getInt(AppConfig.KEY_HTTP_PORT, AppConfig.DEFAULT_HTTP_PORT);
    }

    public void setHttpPort(int port) {
        prefs.edit().putInt(AppConfig.KEY_HTTP_PORT, port).apply();
    }

    public int getBleTimeoutSec() {
        return prefs.getInt(AppConfig.KEY_BLE_TIMEOUT, AppConfig.DEFAULT_BLE_TIMEOUT_SEC);
    }

    public void setBleTimeoutSec(int seconds) {
        prefs.edit().putInt(AppConfig.KEY_BLE_TIMEOUT, seconds).apply();
    }

    public long getCurrentCourseId() {
        return prefs.getLong(AppConfig.KEY_CURRENT_COURSE, -1L);
    }

    public void setCurrentCourseId(long courseId) {
        prefs.edit().putLong(AppConfig.KEY_CURRENT_COURSE, courseId).apply();
    }

    public <T> void runTask(Task<T> task, TaskCallback<T> callback) {
        ioExecutor.execute(() -> {
            try {
                final T value = task.run();
                mainHandler.post(() -> callback.onSuccess(value));
            } catch (final Throwable error) {
                mainHandler.post(() -> callback.onError(error));
            }
        });
    }
}