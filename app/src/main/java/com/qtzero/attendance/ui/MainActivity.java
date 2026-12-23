package com.qtzero.attendance.ui;

import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;
import androidx.lifecycle.Lifecycle;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.qtzero.attendance.AttendanceApp;
import com.qtzero.attendance.AttendanceCoordinator;
import com.qtzero.attendance.AppContainer;
import com.qtzero.attendance.R;

public final class MainActivity extends AppCompatActivity {
    private static final String STATE_TAB = "selected_tab";
    private static final String[] TAGS = {
            "tab_attendance", "tab_course", "tab_student", "tab_stats", "tab_settings"
    };
    private static final int[] NAV_IDS = {
            R.id.nav_attendance, R.id.nav_course, R.id.nav_student, R.id.nav_stats, R.id.nav_settings
    };

    private AppContainer container;
    private int selectedIndex = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        container = ((AttendanceApp) getApplication()).getContainer();

        applyWindowInsets();
        if (Build.VERSION.SDK_INT >= 23) {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }

        if (savedInstanceState != null) {
            selectedIndex = savedInstanceState.getInt(STATE_TAB, 0);
            if (selectedIndex < 0 || selectedIndex >= TAGS.length) {
                selectedIndex = 0;
            }
        }

        BottomNavigationView nav = findViewById(R.id.bottom_nav);
        nav.setOnItemSelectedListener(item -> {
            int index = indexOfNav(item.getItemId());
            if (index >= 0) {
                selectedIndex = index;
                showFragment(index);
            }
            return true;
        });

        showFragment(selectedIndex);
        if (nav.getSelectedItemId() != NAV_IDS[selectedIndex]) {
            nav.setSelectedItemId(NAV_IDS[selectedIndex]);
        }
    }

    private void applyWindowInsets() {
        final View root = findViewById(R.id.root);
        final int baseLeft = root.getPaddingLeft();
        final int baseTop = root.getPaddingTop();
        final int baseRight = root.getPaddingRight();
        final int baseBottom = root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(baseLeft + bars.left, baseTop + bars.top,
                    baseRight + bars.right, baseBottom + bars.bottom);
            return insets;
        });
    }

    private void showFragment(int index) {
        FragmentManager fm = getSupportFragmentManager();
        FragmentTransaction tx = fm.beginTransaction();
        for (int i = 0; i < TAGS.length; i++) {
            Fragment existing = fm.findFragmentByTag(TAGS[i]);
            if (existing != null && i != index) {
                if (!existing.isHidden()) {
                    tx.hide(existing);
                }
                // 隐藏页签降到 STARTED，重新显示时回到 RESUMED 并触发 onResume 刷新数据
                tx.setMaxLifecycle(existing, Lifecycle.State.STARTED);
            }
        }
        Fragment target = fm.findFragmentByTag(TAGS[index]);
        if (target == null) {
            target = createFragment(index);
            tx.add(R.id.fragment_container, target, TAGS[index]);
            tx.setMaxLifecycle(target, Lifecycle.State.RESUMED);
        } else {
            if (target.isHidden()) {
                tx.show(target);
            }
            tx.setMaxLifecycle(target, Lifecycle.State.RESUMED);
        }
        tx.commit();
    }

    private Fragment createFragment(int index) {
        switch (index) {
            case 1:
                return new CourseFragment();
            case 2:
                return new StudentFragment();
            case 3:
                return new StatsFragment();
            case 4:
                return new SettingsFragment();
            case 0:
            default:
                return new AttendanceFragment();
        }
    }

    private static int indexOfNav(int id) {
        for (int i = 0; i < NAV_IDS.length; i++) {
            if (NAV_IDS[i] == id) {
                return i;
            }
        }
        return -1;
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_TAB, selectedIndex);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations() && container != null) {
            AttendanceCoordinator.EntryStopSummary summary = container.getCoordinator().stopEntriesIfRunning();
            if (summary.any()) {
                StringBuilder message = new StringBuilder("应用进入后台，");
                if (summary.webStopped) {
                    message.append("局域网 Web 服务已停止");
                }
                if (summary.bleStopped) {
                    message.append(summary.webStopped ? "，" : "").append("蓝牙广播与 GATT 已停止");
                }
                message.append("，入口令牌已失效");
                Toast.makeText(getApplicationContext(), message.toString(), Toast.LENGTH_SHORT).show();
            }
        }
    }
}