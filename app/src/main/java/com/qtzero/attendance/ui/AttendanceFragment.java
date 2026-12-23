package com.qtzero.attendance.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.qtzero.attendance.AppContainer;
import com.qtzero.attendance.AttendanceApp;
import com.qtzero.attendance.AttendanceCoordinator;
import com.qtzero.attendance.R;
import com.qtzero.attendance.ble.BleStartResult;
import com.qtzero.attendance.data.Repository;
import com.qtzero.attendance.data.model.AttendanceRecord;
import com.qtzero.attendance.data.model.AttendanceSession;
import com.qtzero.attendance.data.model.Course;
import com.qtzero.attendance.domain.AttendanceService;
import com.qtzero.attendance.domain.SessionMode;
import com.qtzero.attendance.domain.SessionStat;
import com.qtzero.attendance.domain.Status;
import com.qtzero.attendance.domain.TokenManager;
import com.qtzero.attendance.util.PermissionUtil;
import com.qtzero.attendance.util.TimeFmt;
import com.qtzero.attendance.web.WebStartResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class AttendanceFragment extends Fragment implements AttendanceAdapter.Listener {
    private static final int REQ_BLE_PERMISSION = 3002;

    private AppContainer container;
    private AttendanceService service;
    private AttendanceCoordinator coordinator;
    private Repository repository;

    private MaterialCardView cardCreateSession;
    private MaterialCardView cardSession;
    private MaterialCardView cardCode;
    private MaterialCardView cardWeb;
    private MaterialCardView cardBle;
    private LinearLayout layoutWebInfo;
    private LinearLayout layoutRecords;
    private TextView tvNoCourseHint;
    private TextView tvCourseTitle;
    private TextView tvSessionBadge;
    private TextView tvSessionMeta;
    private TextView tvSessionStats;
    private TextView tvSessionRate;
    private TextView tvSessionMode;
    private TextView tvWebStatus;
    private TextView tvWebUrl;
    private TextView tvCode;
    private TextView tvCodeExpiry;
    private TextView tvBleStatus;
    private TextView tvBleHint;
    private TextView tvRecordCount;
    private TextView tvNoRecords;
    private TextView tvAttendanceEmpty;
    private SwitchMaterial switchWeb;
    private SwitchMaterial switchBle;
    private MaterialButton btnCreateSession;
    private MaterialButton btnEndSession;
    private MaterialButton btnCopyUrl;
    private MaterialButton btnRefreshCode;
    private Spinner spinnerCourse;
    private Spinner spinnerMode;
    private Spinner spinnerFilter;
    private EditText etLateMinutes;
    private RecyclerView rvRecords;
    private AttendanceAdapter adapter;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Course> courses = new ArrayList<>();
    private final List<AttendanceRecord> allRecords = new ArrayList<>();
    private final List<SessionMode> modeOptions = new ArrayList<>();
    private long ongoingId = -1L;
    private long codeExpiresAt = 0L;
    private boolean webRunning = false;
    private boolean bleRunning = false;
    private long pendingBleSessionId = -1L;
    private String currentWebUrl;
    private boolean refreshInFlight = false;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateCodeExpiry();
            handler.postDelayed(this, 1000L);
        }
    };

    /** 场次进行中时定时拉取最新名单与统计，让学生 Web 签到结果自动出现在教师端。 */
    private final Runnable listRefresher = new Runnable() {
        @Override
        public void run() {
            if (ongoingId > 0L) {
                refreshAll();
            }
            handler.postDelayed(this, 2500L);
        }
    };

    private final AdapterView.OnItemSelectedListener filterListener = new AdapterView.OnItemSelectedListener() {
        @Override
        public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
            applyFilter();
        }

        @Override
        public void onNothingSelected(AdapterView<?> parent) {
            applyFilter();
        }
    };

    private final android.widget.CompoundButton.OnCheckedChangeListener webListener = (button, isChecked) -> {
        if (ongoingId <= 0L) {
            return;
        }
        final long sessionId = ongoingId;
        if (isChecked) {
            switchWeb.setEnabled(false);
            container.runTask(() -> coordinator.startWeb(sessionId, container.getHttpPort()),
                    new AppContainer.TaskCallback<WebStartResult>() {
                        @Override
                        public void onSuccess(WebStartResult result) {
                            if (getView() == null) {
                                return;
                            }
                            switchWeb.setEnabled(true);
                            if (result == null || !result.success) {
                                showErrorDialog("无法开启局域网 Web", result == null ? "启动失败" : result.message);
                            } else if (result.primaryUrl == null) {
                                showErrorDialog("未检测到局域网地址", result.message);
                            } else {
                                Toast.makeText(requireContext(), "局域网 Web 签到已开启", Toast.LENGTH_SHORT).show();
                            }
                            refreshAll();
                        }

                        @Override
                        public void onError(Throwable error) {
                            if (getView() == null) {
                                return;
                            }
                            switchWeb.setEnabled(true);
                            showErrorDialog("无法开启局域网 Web", errorMessage(error));
                            refreshAll();
                        }
                    });
        } else {
            switchWeb.setEnabled(false);
            container.runTask(() -> {
                coordinator.stopWeb();
                return null;
            }, new AppContainer.TaskCallback<Void>() {
                @Override
                public void onSuccess(Void value) {
                    if (getView() != null) {
                        switchWeb.setEnabled(true);
                        Toast.makeText(requireContext(), "局域网 Web 已停止", Toast.LENGTH_SHORT).show();
                        refreshAll();
                    }
                }

                @Override
                public void onError(Throwable error) {
                    if (getView() != null) {
                        switchWeb.setEnabled(true);
                        refreshAll();
                    }
                }
            });
        }
    };

    private final android.widget.CompoundButton.OnCheckedChangeListener bleListener = (button, isChecked) -> {
        if (ongoingId <= 0L) {
            return;
        }
        final long sessionId = ongoingId;
        if (isChecked) {
            if (!PermissionUtil.hasBlePermissions(requireContext())) {
                setBleCheckedSilently(false);
                pendingBleSessionId = sessionId;
                PermissionUtil.requestBlePermissions(requireActivity(), REQ_BLE_PERMISSION);
                Toast.makeText(requireContext(), "需要蓝牙权限才能开启路线 A，授权后自动继续",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            startBle(sessionId);
        } else {
            switchBle.setEnabled(false);
            container.runTask(() -> {
                coordinator.stopBle();
                return null;
            }, new AppContainer.TaskCallback<Void>() {
                @Override
                public void onSuccess(Void value) {
                    if (getView() != null) {
                        switchBle.setEnabled(true);
                        Toast.makeText(requireContext(), "蓝牙签到已停止", Toast.LENGTH_SHORT).show();
                        refreshAll();
                    }
                }

                @Override
                public void onError(Throwable error) {
                    if (getView() != null) {
                        switchBle.setEnabled(true);
                        showErrorDialog("停止蓝牙签到失败", errorMessage(error));
                        refreshAll();
                    }
                }
            });
        }
    };

    private void startBle(long sessionId) {
        switchBle.setEnabled(false);
        container.runTask(() -> coordinator.startBle(sessionId),
                new AppContainer.TaskCallback<BleStartResult>() {
                    @Override
                    public void onSuccess(BleStartResult result) {
                        if (getView() == null) {
                            return;
                        }
                        switchBle.setEnabled(true);
                        if (result == null || !result.success) {
                            showErrorDialog("无法开启蓝牙签到",
                                    result == null ? "启动失败" : result.message);
                        } else {
                            Toast.makeText(requireContext(), "蓝牙签到已开启，请保持应用在前台",
                                    Toast.LENGTH_SHORT).show();
                        }
                        refreshAll();
                    }

                    @Override
                    public void onError(Throwable error) {
                        if (getView() == null) {
                            return;
                        }
                        switchBle.setEnabled(true);
                        showErrorDialog("无法开启蓝牙签到", errorMessage(error));
                        refreshAll();
                    }
                });
    }

    private void setBleCheckedSilently(boolean checked) {
        switchBle.setOnCheckedChangeListener(null);
        switchBle.setChecked(checked);
        switchBle.setOnCheckedChangeListener(bleListener);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_BLE_PERMISSION) {
            return;
        }
        long sessionId = pendingBleSessionId;
        pendingBleSessionId = -1L;
        if (sessionId <= 0L || getView() == null) {
            return;
        }
        if (PermissionUtil.hasBlePermissions(requireContext())) {
            setBleCheckedSilently(true);
            startBle(sessionId);
        } else {
            Toast.makeText(requireContext(), "未授予蓝牙权限，路线 A 不可用，可改用路线 B 或人工点名",
                    Toast.LENGTH_LONG).show();
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_attendance, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        this.container = ((AttendanceApp) requireActivity().getApplication()).getContainer();
        this.service = container.getAttendanceService();
        this.coordinator = container.getCoordinator();
        this.repository = container.getRepository();
        bindViews(view);
        setupSpinners();
        adapter = new AttendanceAdapter(this);
        rvRecords.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvRecords.setNestedScrollingEnabled(false);
        rvRecords.setAdapter(adapter);

        btnCreateSession.setOnClickListener(v -> createSession());
        btnEndSession.setOnClickListener(v -> confirmEndSession());
        btnCopyUrl.setOnClickListener(v -> copyUrl());
        btnRefreshCode.setOnClickListener(v -> refreshCode());
    }

    private void bindViews(View view) {
        cardCreateSession = view.findViewById(R.id.cardCreateSession);
        cardSession = view.findViewById(R.id.cardSession);
        cardCode = view.findViewById(R.id.cardCode);
        cardWeb = view.findViewById(R.id.cardWeb);
        cardBle = view.findViewById(R.id.cardBle);
        layoutWebInfo = view.findViewById(R.id.layoutWebInfo);
        layoutRecords = view.findViewById(R.id.layoutRecords);
        tvNoCourseHint = view.findViewById(R.id.tvNoCourseHint);
        tvCourseTitle = view.findViewById(R.id.tvCourseTitle);
        tvSessionBadge = view.findViewById(R.id.tvSessionBadge);
        tvSessionMeta = view.findViewById(R.id.tvSessionMeta);
        tvSessionStats = view.findViewById(R.id.tvSessionStats);
        tvSessionRate = view.findViewById(R.id.tvSessionRate);
        tvSessionMode = view.findViewById(R.id.tvSessionMode);
        tvWebStatus = view.findViewById(R.id.tvWebStatus);
        tvWebUrl = view.findViewById(R.id.tvWebUrl);
        tvCode = view.findViewById(R.id.tvCode);
        tvCodeExpiry = view.findViewById(R.id.tvCodeExpiry);
        tvBleStatus = view.findViewById(R.id.tvBleStatus);
        tvBleHint = view.findViewById(R.id.tvBleHint);
        tvRecordCount = view.findViewById(R.id.tvRecordCount);
        tvNoRecords = view.findViewById(R.id.tvNoRecords);
        tvAttendanceEmpty = view.findViewById(R.id.tvAttendanceEmpty);
        switchWeb = view.findViewById(R.id.switchWeb);
        switchBle = view.findViewById(R.id.switchBle);
        btnCreateSession = view.findViewById(R.id.btnCreateSession);
        btnEndSession = view.findViewById(R.id.btnEndSession);
        btnCopyUrl = view.findViewById(R.id.btnCopyUrl);
        btnRefreshCode = view.findViewById(R.id.btnRefreshCode);
        spinnerCourse = view.findViewById(R.id.spinnerCourse);
        spinnerMode = view.findViewById(R.id.spinnerMode);
        spinnerFilter = view.findViewById(R.id.spinnerFilter);
        etLateMinutes = view.findViewById(R.id.etLateMinutes);
        rvRecords = view.findViewById(R.id.rvRecords);
    }

    private void setupSpinners() {
        modeOptions.clear();
        modeOptions.add(SessionMode.WEB);
        modeOptions.add(SessionMode.BOTH);
        modeOptions.add(SessionMode.BLE);
        modeOptions.add(SessionMode.MANUAL);
        String[] modeLabels = new String[modeOptions.size()];
        for (int i = 0; i < modeOptions.size(); i++) {
            modeLabels[i] = modeOptions.get(i).label;
        }
        ArrayAdapter<String> modeAdapter = new ArrayAdapter<>(
                requireContext(), android.R.layout.simple_spinner_item, modeLabels);
        modeAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerMode.setAdapter(modeAdapter);
        spinnerMode.setSelection(0);

        ArrayAdapter<String> filterAdapter = new ArrayAdapter<>(
                requireContext(), android.R.layout.simple_spinner_item,
                new String[]{"全部", "未到", "已到", "迟到", "请假"});
        filterAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerFilter.setAdapter(filterAdapter);
        spinnerFilter.setSelection(0);
        spinnerFilter.setOnItemSelectedListener(filterListener);
    }

    @Override
    public void onResume() {
        super.onResume();
        handler.removeCallbacks(ticker);
        handler.removeCallbacks(listRefresher);
        handler.postDelayed(ticker, 1000L);
        handler.postDelayed(listRefresher, 2500L);
        refreshAll();
    }

    @Override
    public void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
        handler.removeCallbacks(listRefresher);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        handler.removeCallbacks(ticker);
        handler.removeCallbacks(listRefresher);
        switchWeb.setOnCheckedChangeListener(null);
        switchBle.setOnCheckedChangeListener(null);
        spinnerFilter.setOnItemSelectedListener(null);
    }

    private static final class UiState {
        AttendanceSession ongoing;
        List<Course> courses = new ArrayList<>();
        List<AttendanceRecord> records = new ArrayList<>();
        SessionStat stat;
        TokenManager.RuntimeSnapshot snapshot;
        boolean webRunning;
        String webUrl;
        int port;
        boolean bleRunning;
        String bleStatus;
    }

    private void refreshAll() {
        if (refreshInFlight) {
            return;
        }
        refreshInFlight = true;
        final AppContainer.Task<UiState> task = () -> {
            UiState state = new UiState();
            AttendanceSession ongoing = service.getOngoingSession();
            if (ongoing != null) {
                service.ensureAttached();
            }
            state.ongoing = ongoing;
            state.courses = repository.listCourses(false);
            if (ongoing != null) {
                state.records = service.listRecords(ongoing.id);
                state.stat = service.getSessionStat(ongoing.id);
                state.snapshot = service.getRuntimeSnapshot(ongoing.id);
                state.webRunning = coordinator.isWebRunning()
                        && container.getWebEntryManager().getSessionId() == ongoing.id;
                state.webUrl = coordinator.getWebPrimaryUrl();
                state.port = coordinator.getWebPort();
                state.bleRunning = coordinator.isBleRunning()
                        && container.getBleEntryManager().getSessionId() == ongoing.id;
                state.bleStatus = coordinator.getBleStatusText();
            }
            return state;
        };
        container.runTask(task, new AppContainer.TaskCallback<UiState>() {
            @Override
            public void onSuccess(UiState state) {
                refreshInFlight = false;
                if (getView() == null || !isAdded()) {
                    return;
                }
                applyState(state);
            }

            @Override
            public void onError(Throwable error) {
                refreshInFlight = false;
                if (getView() != null && isAdded()) {
                    Toast.makeText(requireContext(), "刷新失败：" + errorMessage(error), Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void applyState(UiState state) {
        courses.clear();
        courses.addAll(state.courses);
        bindCourseSpinner();

        AttendanceSession ongoing = state.ongoing;
        if (ongoing == null) {
            ongoingId = -1L;
            webRunning = false;
            bleRunning = false;
            codeExpiresAt = 0L;
            currentWebUrl = null;
            cardCreateSession.setVisibility(View.VISIBLE);
            cardSession.setVisibility(View.GONE);
            cardCode.setVisibility(View.GONE);
            cardWeb.setVisibility(View.GONE);
            cardBle.setVisibility(View.GONE);
            layoutRecords.setVisibility(View.GONE);
            tvAttendanceEmpty.setVisibility(View.VISIBLE);
            tvNoCourseHint.setVisibility(courses.isEmpty() ? View.VISIBLE : View.GONE);
            btnCreateSession.setEnabled(!courses.isEmpty());
            allRecords.clear();
            adapter.setItems(null);
            return;
        }

        ongoingId = ongoing.id;
        cardCreateSession.setVisibility(View.GONE);
        cardSession.setVisibility(View.VISIBLE);
        cardWeb.setVisibility(View.VISIBLE);
        cardBle.setVisibility(View.VISIBLE);
        layoutRecords.setVisibility(View.VISIBLE);
        tvAttendanceEmpty.setVisibility(View.GONE);

        tvCourseTitle.setText(ongoing.courseName);
        tvSessionBadge.setText(ongoing.demo ? "演示中" : "进行中");
        tvSessionMeta.setText((ongoing.className == null || ongoing.className.isEmpty() ? "" : ongoing.className + " · ")
                + "开始 " + TimeFmt.formatDateTime(ongoing.startTime)
                + " · 迟到判定 " + TimeFmt.formatTime(ongoing.lateAfter));
        if (state.stat != null) {
            tvSessionStats.setText(state.stat.summaryText());
            tvSessionRate.setText(state.stat.rateSummaryText());
        }
        tvSessionMode.setText("场次 #" + ongoing.id + " · 入口模式：" + ongoing.mode.label
                + " · 人工修改优先于自动入口");

        webRunning = state.webRunning;
        currentWebUrl = state.webUrl;
        switchWeb.setOnCheckedChangeListener(null);
        if (!ongoing.mode.allowsWeb()) {
            switchWeb.setEnabled(false);
            switchWeb.setChecked(false);
            tvWebStatus.setText("该场次未启用局域网 Web 入口");
            layoutWebInfo.setVisibility(View.GONE);
        } else {
            switchWeb.setEnabled(true);
            switchWeb.setChecked(webRunning);
            switchWeb.setOnCheckedChangeListener(webListener);
            if (webRunning) {
                if (state.webUrl == null) {
                    tvWebStatus.setText("服务运行中 · 端口 " + state.port + " · 未检测到局域网 IPv4 地址");
                } else {
                    tvWebStatus.setText("运行中 · 端口 " + state.port + " · 请保持应用前台");
                }
                layoutWebInfo.setVisibility(View.VISIBLE);
                tvWebUrl.setText(state.webUrl == null
                        ? "未检测到局域网 IPv4 地址，请连接 Wi-Fi 或热点后关闭再重新开启。"
                        : state.webUrl);
                btnCopyUrl.setEnabled(state.webUrl != null);
            } else {
                tvWebStatus.setText("已停止（开启前请确认教师设备已接入 Wi-Fi 或热点）");
                layoutWebInfo.setVisibility(View.GONE);
            }
        }

        bleRunning = state.bleRunning;
        switchBle.setOnCheckedChangeListener(null);
        if (!ongoing.mode.allowsBle()) {
            switchBle.setEnabled(false);
            switchBle.setChecked(false);
            tvBleStatus.setText("该场次未启用蓝牙入口");
            tvBleHint.setVisibility(View.GONE);
        } else {
            switchBle.setEnabled(true);
            switchBle.setChecked(bleRunning);
            switchBle.setOnCheckedChangeListener(bleListener);
            tvBleHint.setVisibility(View.VISIBLE);
            tvBleStatus.setText(state.bleStatus == null ? "未开启" : state.bleStatus);
        }

        boolean anyEntry = webRunning || bleRunning;
        cardCode.setVisibility(anyEntry ? View.VISIBLE : View.GONE);
        if (anyEntry && state.snapshot != null && state.snapshot.code != null) {
            tvCode.setText(state.snapshot.code);
            codeExpiresAt = state.snapshot.codeExpiresAt;
        } else {
            tvCode.setText("------");
            codeExpiresAt = 0L;
        }
        updateCodeExpiry();

        allRecords.clear();
        allRecords.addAll(state.records);
        tvRecordCount.setText("共 " + allRecords.size() + " 人");
        applyFilter();
    }

    private void bindCourseSpinner() {
        List<String> names = new ArrayList<>();
        for (Course c : courses) {
            names.add(c.name + (c.active ? "" : "（已归档）"));
        }
        ArrayAdapter<String> adapterCourse = new ArrayAdapter<>(
                requireContext(), android.R.layout.simple_spinner_item, names);
        adapterCourse.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerCourse.setAdapter(adapterCourse);
        int selection = 0;
        long currentId = container.getCurrentCourseId();
        for (int i = 0; i < courses.size(); i++) {
            if (courses.get(i).id == currentId) {
                selection = i;
                break;
            }
        }
        if (!courses.isEmpty()) {
            spinnerCourse.setSelection(selection);
        }
    }

    private void applyFilter() {
        if (adapter == null) {
            return;
        }
        int pos = spinnerFilter.getSelectedItemPosition();
        List<AttendanceRecord> filtered = new ArrayList<>();
        for (AttendanceRecord r : allRecords) {
            boolean match;
            switch (pos) {
                case 1:
                    match = r.status == Status.ABSENT;
                    break;
                case 2:
                    match = r.status == Status.PRESENT;
                    break;
                case 3:
                    match = r.status == Status.LATE;
                    break;
                case 4:
                    match = r.status == Status.LEAVE;
                    break;
                case 0:
                default:
                    match = true;
            }
            if (match) {
                filtered.add(r);
            }
        }
        adapter.setItems(filtered);
        boolean empty = filtered.isEmpty();
        tvNoRecords.setVisibility(empty && !allRecords.isEmpty() ? View.VISIBLE : View.GONE);
        if (allRecords.isEmpty()) {
            tvNoRecords.setText("当前场次名单为空");
            tvNoRecords.setVisibility(View.VISIBLE);
        } else if (empty) {
            tvNoRecords.setText("没有符合筛选条件的学生记录");
        }
    }

    private void updateCodeExpiry() {
        if (tvCodeExpiry == null || cardCode == null || cardCode.getVisibility() != View.VISIBLE) {
            return;
        }
        if (codeExpiresAt <= 0L) {
            tvCodeExpiry.setText("签到码不可用，请点击「刷新签到码」");
            tvCodeExpiry.setTextColor(getResources().getColor(R.color.danger));
            return;
        }
        long remaining = codeExpiresAt - System.currentTimeMillis();
        if (remaining <= 0L) {
            tvCodeExpiry.setText("签到码已过期，请点击「刷新签到码」");
            tvCodeExpiry.setTextColor(getResources().getColor(R.color.danger));
        } else {
            long seconds = (remaining + 999L) / 1000L;
            tvCodeExpiry.setText(String.format(Locale.US, "有效期剩余 %d 秒（过期后请刷新）", seconds));
            tvCodeExpiry.setTextColor(getResources().getColor(R.color.text_secondary));
        }
    }

    private void createSession() {
        if (courses.isEmpty()) {
            Toast.makeText(requireContext(), "请先创建课程并添加成员", Toast.LENGTH_SHORT).show();
            return;
        }
        int coursePos = spinnerCourse.getSelectedItemPosition();
        if (coursePos < 0 || coursePos >= courses.size()) {
            return;
        }
        final long courseId = courses.get(coursePos).id;
        final int lateMinutes;
        try {
            lateMinutes = Integer.parseInt(etLateMinutes.getText().toString().trim());
        } catch (NumberFormatException e) {
            Toast.makeText(requireContext(), "请输入 0～240 的迟到判定分钟数", Toast.LENGTH_SHORT).show();
            return;
        }
        if (lateMinutes < 0 || lateMinutes > 240) {
            Toast.makeText(requireContext(), "迟到判定分钟数需在 0～240 之间", Toast.LENGTH_SHORT).show();
            return;
        }
        int modePos = spinnerMode.getSelectedItemPosition();
        if (modePos < 0 || modePos >= modeOptions.size()) {
            return;
        }
        SessionMode mode = modeOptions.get(modePos);
        btnCreateSession.setEnabled(false);
        container.runTask(() -> coordinator.createSession(courseId, lateMinutes, mode),
                new AppContainer.TaskCallback<Long>() {
                    @Override
                    public void onSuccess(Long value) {
                        if (getView() == null) {
                            return;
                        }
                        btnCreateSession.setEnabled(true);
                        Toast.makeText(requireContext(), "场次已创建", Toast.LENGTH_SHORT).show();
                        refreshAll();
                    }

                    @Override
                    public void onError(Throwable error) {
                        if (getView() == null) {
                            return;
                        }
                        btnCreateSession.setEnabled(true);
                        showErrorDialog("无法创建场次", errorMessage(error));
                    }
                });
    }

    private void confirmEndSession() {
        if (ongoingId <= 0L) {
            return;
        }
        final long sessionId = ongoingId;
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("结束当前场次？")
                .setMessage("结束后将立即停止局域网 Web 服务与蓝牙广播，所有入口令牌失效，学生无法继续签到。")
                .setNegativeButton("取消", null)
                .setPositiveButton("结束场次", (dialog, which) ->
                        container.runTask(() -> {
                            coordinator.endSession(sessionId);
                            return null;
                        }, new AppContainer.TaskCallback<Void>() {
                            @Override
                            public void onSuccess(Void value) {
                                if (getView() == null) {
                                    return;
                                }
                                Toast.makeText(requireContext(), "场次已结束，可到「统计」查看并导出", Toast.LENGTH_SHORT).show();
                                refreshAll();
                            }

                            @Override
                            public void onError(Throwable error) {
                                if (getView() != null) {
                                    showErrorDialog("结束场次失败", errorMessage(error));
                                    refreshAll();
                                }
                            }
                        }))
                .show();
    }

    private void refreshCode() {
        if (ongoingId <= 0L) {
            return;
        }
        final long sessionId = ongoingId;
        btnRefreshCode.setEnabled(false);
        container.runTask(() -> service.refreshCode(sessionId),
                new AppContainer.TaskCallback<String>() {
                    @Override
                    public void onSuccess(String value) {
                        if (getView() == null) {
                            return;
                        }
                        btnRefreshCode.setEnabled(true);
                        Toast.makeText(requireContext(), "签到码已刷新", Toast.LENGTH_SHORT).show();
                        refreshAll();
                    }

                    @Override
                    public void onError(Throwable error) {
                        if (getView() == null) {
                            return;
                        }
                        btnRefreshCode.setEnabled(true);
                        showErrorDialog("刷新签到码失败", errorMessage(error));
                    }
                });
    }

    private void copyUrl() {
        if (currentWebUrl == null || currentWebUrl.isEmpty()) {
            Toast.makeText(requireContext(), "当前没有可复制的局域网地址", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager cm = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("考勤签到地址", currentWebUrl));
            Toast.makeText(requireContext(), "访问地址已复制", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onCorrect(AttendanceRecord record) {
        final Status[] options = {Status.PRESENT, Status.LATE, Status.LEAVE, Status.ABSENT};
        String[] labels = new String[options.length];
        int checked = 3;
        for (int i = 0; i < options.length; i++) {
            labels[i] = options[i].label;
            if (options[i] == record.status) {
                checked = i;
            }
        }
        final int[] chosen = {checked};
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("修正考勤 · " + record.nameSnapshot)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> chosen[0] = which)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (dialog, which) -> applyManual(record, options[chosen[0]]))
                .show();
    }

    private void applyManual(AttendanceRecord record, Status status) {
        final long sessionId = ongoingId;
        container.runTask(() -> {
            service.setManualStatus(sessionId, record.studentId, status);
            return null;
        }, new AppContainer.TaskCallback<Void>() {
            @Override
            public void onSuccess(Void value) {
                if (getView() != null) {
                    Toast.makeText(requireContext(), "已修正为「" + status.label + "」并人工锁定", Toast.LENGTH_SHORT).show();
                    refreshAll();
                }
            }

            @Override
            public void onError(Throwable error) {
                if (getView() != null) {
                    showErrorDialog("修正失败", errorMessage(error));
                    refreshAll();
                }
            }
        });
    }

    @Override
    public void onRevokeOrUnlock(AttendanceRecord record) {
        final long sessionId = ongoingId;
        if (record.isRevokedLock()) {
            container.runTask(() -> {
                service.unlockRecord(sessionId, record.studentId);
                return null;
            }, new AppContainer.TaskCallback<Void>() {
                @Override
                public void onSuccess(Void value) {
                    if (getView() != null) {
                        Toast.makeText(requireContext(), "已解除人工锁定", Toast.LENGTH_SHORT).show();
                        refreshAll();
                    }
                }

                @Override
                public void onError(Throwable error) {
                    if (getView() != null) {
                        showErrorDialog("解除锁定失败", errorMessage(error));
                        refreshAll();
                    }
                }
            });
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("撤销该学生的考勤状态？")
                .setMessage("撤销后将置为「未到」并人工锁定，Web/自动入口不能覆盖；之后可由教师解除锁定。")
                .setNegativeButton("取消", null)
                .setPositiveButton("撤销并锁定", (dialog, which) ->
                        container.runTask(() -> {
                            service.setManualStatus(sessionId, record.studentId, Status.ABSENT);
                            return null;
                        }, new AppContainer.TaskCallback<Void>() {
                            @Override
                            public void onSuccess(Void value) {
                                if (getView() != null) {
                                    Toast.makeText(requireContext(), "已撤销并锁定为未到", Toast.LENGTH_SHORT).show();
                                    refreshAll();
                                }
                            }

                            @Override
                            public void onError(Throwable error) {
                                if (getView() != null) {
                                    showErrorDialog("撤销失败", errorMessage(error));
                                    refreshAll();
                                }
                            }
                        }))
                .show();
    }

    private void showErrorDialog(String title, String message) {
        if (getView() == null || !isAdded()) {
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(title)
                .setMessage(message == null || message.isEmpty() ? "未知错误" : message)
                .setPositiveButton("知道了", null)
                .show();
    }

    private static String errorMessage(Throwable error) {
        if (error == null) {
            return "未知错误";
        }
        String msg = error.getMessage();
        return msg == null || msg.trim().isEmpty() ? error.getClass().getSimpleName() : msg;
    }
}