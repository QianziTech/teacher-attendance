package com.qtzero.attendance.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.qtzero.attendance.AppContainer;
import com.qtzero.attendance.AttendanceApp;
import com.qtzero.attendance.R;
import com.qtzero.attendance.data.Repository;
import com.qtzero.attendance.data.model.AttendanceRecord;
import com.qtzero.attendance.data.model.AttendanceSession;
import com.qtzero.attendance.domain.AttendanceService;
import com.qtzero.attendance.domain.SessionResultFilter;
import com.qtzero.attendance.domain.SessionStat;
import com.qtzero.attendance.domain.Status;
import com.qtzero.attendance.util.SessionCsvExport;
import com.qtzero.attendance.util.TimeFmt;

import java.util.ArrayList;
import java.util.List;

/**
 * 场次签到结果只读详情页：概览统计、按状态筛选、按姓名/学号检索、查看名单与导出 CSV。
 */
public final class SessionResultActivity extends AppCompatActivity {
    private static final String EXTRA_SESSION_ID = "session_id";
    private static final String STATE_FILTER_STATUS = "filter_status";
    private static final String STATE_QUERY = "query";
    private static final int REQ_EXPORT_CSV = 3001;

    public static Intent newIntent(Context context, long sessionId) {
        Intent intent = new Intent(context, SessionResultActivity.class);
        intent.putExtra(EXTRA_SESSION_ID, sessionId);
        return intent;
    }

    private static final class LoadResult {
        final AttendanceSession session;
        final SessionStat stat;
        final List<AttendanceRecord> records;

        LoadResult(AttendanceSession session, SessionStat stat, List<AttendanceRecord> records) {
            this.session = session;
            this.stat = stat;
            this.records = records;
        }
    }

    private AppContainer container;
    private Repository repository;
    private AttendanceService service;

    private long sessionId = -1L;
    private AttendanceSession currentSession;
    private List<AttendanceRecord> allRecords = new ArrayList<>();
    private Status filterStatus;
    private String searchQuery = "";
    private boolean loadInFlight;
    private boolean loaded;
    private int lastImeBottom;

    private NestedScrollView scrollResult;
    private ViewGroup scrollResultContent;
    private View cardResultSearch;
    private TextView tvResultTag;
    private TextView tvResultMeta;
    private TextView tvStatTotal;
    private TextView tvStatActual;
    private TextView tvStatPresent;
    private TextView tvStatLate;
    private TextView tvStatLeave;
    private TextView tvStatAbsent;
    private TextView tvStatRate;
    private Chip chipStatusAll;
    private Chip chipStatusPresent;
    private Chip chipStatusLate;
    private Chip chipStatusLeave;
    private Chip chipStatusAbsent;
    private EditText etSearch;
    private TextView tvFilterSummary;
    private RecyclerView rvRecords;
    private TextView tvResultEmpty;
    private MaterialButton btnResultExport;

    private SessionResultAdapter adapter;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        sessionId = getIntent().getLongExtra(EXTRA_SESSION_ID, -1L);
        if (sessionId <= 0L) {
            Toast.makeText(getApplicationContext(), "场次不存在", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        setContentView(R.layout.activity_session_result);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        container = ((AttendanceApp) getApplication()).getContainer();
        repository = container.getRepository();
        service = container.getAttendanceService();

        applyWindowInsets();
        if (Build.VERSION.SDK_INT >= 23) {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }

        bindViews();
        restoreState(savedInstanceState);
        bindListeners();

        btnResultExport.setEnabled(false);
        applyFilter();
    }

    private void applyWindowInsets() {
        final View root = findViewById(R.id.root);
        final int baseLeft = root.getPaddingLeft();
        final int baseTop = root.getPaddingTop();
        final int baseRight = root.getPaddingRight();
        final int baseBottom = root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            int bottom = Math.max(bars.bottom, ime.bottom);
            v.setPadding(baseLeft + bars.left, baseTop + bars.top,
                    baseRight + bars.right, baseBottom + bottom);
            if (ime.bottom > 0 && lastImeBottom == 0) {
                scrollToSearch();
            }
            lastImeBottom = ime.bottom;
            return insets;
        });
    }

    private void scrollToSearch() {
        scrollResult.post(() -> {
            if (isFinishing() || isDestroyed() || cardResultSearch == null) {
                return;
            }
            Rect rect = new Rect();
            cardResultSearch.getDrawingRect(rect);
            scrollResultContent.offsetDescendantRectToMyCoords(cardResultSearch, rect);
            scrollResult.smoothScrollTo(0, Math.max(0, rect.top - dp(8)));
        });
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void bindViews() {
        scrollResult = findViewById(R.id.scrollResult);
        scrollResultContent = findViewById(R.id.scrollResultContent);
        cardResultSearch = findViewById(R.id.cardResultSearch);
        tvResultTag = findViewById(R.id.tvResultTag);
        tvResultMeta = findViewById(R.id.tvResultMeta);
        tvStatTotal = findViewById(R.id.tvStatTotal);
        tvStatActual = findViewById(R.id.tvStatActual);
        tvStatPresent = findViewById(R.id.tvStatPresent);
        tvStatLate = findViewById(R.id.tvStatLate);
        tvStatLeave = findViewById(R.id.tvStatLeave);
        tvStatAbsent = findViewById(R.id.tvStatAbsent);
        tvStatRate = findViewById(R.id.tvStatRate);
        chipStatusAll = findViewById(R.id.chipStatusAll);
        chipStatusPresent = findViewById(R.id.chipStatusPresent);
        chipStatusLate = findViewById(R.id.chipStatusLate);
        chipStatusLeave = findViewById(R.id.chipStatusLeave);
        chipStatusAbsent = findViewById(R.id.chipStatusAbsent);
        etSearch = findViewById(R.id.etResultSearch);
        tvFilterSummary = findViewById(R.id.tvFilterSummary);
        rvRecords = findViewById(R.id.rvResultRecords);
        tvResultEmpty = findViewById(R.id.tvResultEmpty);
        btnResultExport = findViewById(R.id.btnResultExport);

        adapter = new SessionResultAdapter();
        rvRecords.setLayoutManager(new LinearLayoutManager(this));
        rvRecords.setAdapter(adapter);
    }

    private void restoreState(@Nullable Bundle savedInstanceState) {
        if (savedInstanceState == null) {
            return;
        }
        filterStatus = parseStatus(savedInstanceState.getString(STATE_FILTER_STATUS, "all"));
        String savedQuery = savedInstanceState.getString(STATE_QUERY, "");
        searchQuery = savedQuery == null ? "" : savedQuery;

        Chip chip = chipForStatus(filterStatus);
        if (chip != null) {
            chip.setChecked(true);
        }
        if (!searchQuery.isEmpty()) {
            etSearch.setText(searchQuery);
            etSearch.setSelection(searchQuery.length());
        }
    }

    private void bindListeners() {
        findViewById(R.id.btnResultBack).setOnClickListener(v -> finish());

        bindChip(chipStatusAll, null);
        bindChip(chipStatusPresent, Status.PRESENT);
        bindChip(chipStatusLate, Status.LATE);
        bindChip(chipStatusLeave, Status.LEAVE);
        bindChip(chipStatusAbsent, Status.ABSENT);

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                searchQuery = s == null ? "" : s.toString();
                applyFilter();
            }
        });

        btnResultExport.setOnClickListener(v -> startExport());
    }

    private void bindChip(Chip chip, final Status status) {
        chip.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                filterStatus = status;
                applyFilter();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (sessionId > 0L) {
            loadSession();
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_FILTER_STATUS, filterStatus == null ? "all" : filterStatus.code);
        outState.putString(STATE_QUERY, searchQuery);
    }

    private void loadSession() {
        if (loadInFlight) {
            return;
        }
        loadInFlight = true;
        final long id = sessionId;
        container.runTask(() -> {
            AttendanceSession session = repository.getSession(id);
            if (session == null) {
                return null;
            }
            SessionStat stat = service.getSessionStat(id);
            List<AttendanceRecord> records = service.listRecords(id);
            return new LoadResult(session, stat, records);
        }, new AppContainer.TaskCallback<LoadResult>() {
            @Override
            public void onSuccess(LoadResult result) {
                loadInFlight = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (result == null) {
                    Toast.makeText(getApplicationContext(), "场次不存在或已被删除",
                            Toast.LENGTH_SHORT).show();
                    finish();
                    return;
                }
                applyResult(result);
            }

            @Override
            public void onError(Throwable error) {
                loadInFlight = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                loaded = true;
                toast("加载签到结果失败：" + message(error));
                applyFilter();
            }
        });
    }

    private void applyResult(LoadResult result) {
        loaded = true;
        currentSession = result.session;
        allRecords = result.records == null ? new ArrayList<>() : result.records;
        SessionStat stat = result.stat;
        AttendanceSession s = result.session;

        StringBuilder meta = new StringBuilder();
        meta.append(s.courseName == null || s.courseName.isEmpty() ? "（未命名课程）" : s.courseName);
        meta.append(" · 场次 #").append(s.id);
        meta.append('\n');
        meta.append(TimeFmt.formatSessionTime(s.startTime));
        if (s.endTime > 0L) {
            meta.append(" ～ ").append(TimeFmt.formatTime(s.endTime));
        }
        meta.append(" · ").append(s.mode.label);
        tvResultMeta.setText(meta.toString());

        if (s.ongoing()) {
            tvResultTag.setText("进行中");
            tvResultTag.setTextColor(ContextCompat.getColor(this, R.color.success));
            tvResultTag.setBackground(rounded(R.color.success_bg));
        } else if (s.demo) {
            tvResultTag.setText("演示");
            tvResultTag.setTextColor(ContextCompat.getColor(this, R.color.late));
            tvResultTag.setBackground(rounded(R.color.late_bg));
        } else {
            tvResultTag.setText("已结束");
            tvResultTag.setTextColor(ContextCompat.getColor(this, R.color.absent));
            tvResultTag.setBackground(rounded(R.color.absent_bg));
        }

        tvStatTotal.setText(String.valueOf(stat.total));
        tvStatActual.setText(String.valueOf(stat.actual));
        tvStatPresent.setText(String.valueOf(stat.present));
        tvStatLate.setText(String.valueOf(stat.late));
        tvStatLeave.setText(String.valueOf(stat.leave));
        tvStatAbsent.setText(String.valueOf(stat.absent));
        tvStatRate.setText(stat.rateSummaryText());

        btnResultExport.setEnabled(!s.ongoing());
        btnResultExport.setText(s.ongoing() ? "结束场次后可导出" : "导出 CSV");

        updateChipTexts(allRecords);
        applyFilter();
    }

    private void updateChipTexts(List<AttendanceRecord> records) {
        chipStatusAll.setText("全部 " + SessionResultFilter.count(records, null));
        chipStatusPresent.setText("已到 " + SessionResultFilter.count(records, Status.PRESENT));
        chipStatusLate.setText("迟到 " + SessionResultFilter.count(records, Status.LATE));
        chipStatusLeave.setText("请假 " + SessionResultFilter.count(records, Status.LEAVE));
        chipStatusAbsent.setText("未到 " + SessionResultFilter.count(records, Status.ABSENT));
    }

    private void applyFilter() {
        List<AttendanceRecord> filtered =
                SessionResultFilter.apply(allRecords, filterStatus, searchQuery);
        adapter.setItems(filtered);
        if (!loaded) {
            tvFilterSummary.setText("");
            rvRecords.setVisibility(View.GONE);
            tvResultEmpty.setVisibility(View.GONE);
            return;
        }
        tvFilterSummary.setText("共 " + allRecords.size() + " 人 · 当前显示 " + filtered.size() + " 人");
        boolean empty = filtered.isEmpty();
        rvRecords.setVisibility(empty ? View.GONE : View.VISIBLE);
        tvResultEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        tvResultEmpty.setText(allRecords.isEmpty() ? "暂无签到记录" : "没有符合条件的记录");
    }

    private void startExport() {
        AttendanceSession s = currentSession;
        if (s == null || s.ongoing()) {
            return;
        }
        startActivityForResult(SessionCsvExport.createDocumentIntent(sessionId), REQ_EXPORT_CSV);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_EXPORT_CSV || resultCode != RESULT_OK || data == null) {
            return;
        }
        final Uri uri = data.getData();
        if (uri == null || sessionId <= 0L) {
            return;
        }
        final Context appContext = getApplicationContext();
        SessionCsvExport.writeAsync(container, appContext, sessionId, uri,
                new SessionCsvExport.Callback() {
                    @Override
                    public void onSuccess(int rowCount) {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        toast("CSV 已导出：" + rowCount + " 条记录（UTF-8 BOM）");
                    }

                    @Override
                    public void onError(Throwable error) {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        toast("导出失败：" + message(error));
                    }
                });
    }

    @Nullable
    private Chip chipForStatus(@Nullable Status status) {
        if (status == null) {
            return chipStatusAll;
        }
        if (status == Status.PRESENT) {
            return chipStatusPresent;
        }
        if (status == Status.LATE) {
            return chipStatusLate;
        }
        if (status == Status.LEAVE) {
            return chipStatusLeave;
        }
        return chipStatusAbsent;
    }

    @Nullable
    private static Status parseStatus(@Nullable String code) {
        if (code == null || code.isEmpty() || "all".equals(code)) {
            return null;
        }
        for (Status status : Status.values()) {
            if (status.code.equals(code)) {
                return status;
            }
        }
        return null;
    }

    private GradientDrawable rounded(int colorRes) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(ContextCompat.getColor(this, colorRes));
        d.setCornerRadius(100f);
        return d;
    }

    private void toast(String text) {
        Toast.makeText(getApplicationContext(), text, Toast.LENGTH_SHORT).show();
    }

    private static String message(Throwable error) {
        if (error == null) {
            return "未知错误";
        }
        String m = error.getMessage();
        return m == null || m.trim().isEmpty() ? error.getClass().getSimpleName() : m;
    }
}