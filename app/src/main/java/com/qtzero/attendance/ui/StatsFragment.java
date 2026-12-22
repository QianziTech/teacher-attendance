package com.qtzero.attendance.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.qtzero.attendance.AppContainer;
import com.qtzero.attendance.AttendanceApp;
import com.qtzero.attendance.R;
import com.qtzero.attendance.data.Repository;
import com.qtzero.attendance.data.model.AttendanceSession;
import com.qtzero.attendance.data.model.Course;
import com.qtzero.attendance.data.model.SessionExportRow;
import com.qtzero.attendance.domain.AttendanceService;
import com.qtzero.attendance.domain.SessionStat;
import com.qtzero.attendance.domain.StudentStat;
import com.qtzero.attendance.util.CsvExporter;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

public final class StatsFragment extends Fragment implements SessionStatAdapter.Listener {
    private static final int REQ_EXPORT_CSV = 2001;

    private AppContainer container;
    private AttendanceService service;
    private Repository repository;

    private Spinner spinnerCourse;
    private RecyclerView rvSessions;
    private RecyclerView rvStudentStats;
    private TextView tvSessionsEmpty;
    private TextView tvCumulativeHint;

    private SessionStatAdapter sessionAdapter;
    private StudentStatAdapter studentAdapter;

    private List<Course> courses = new ArrayList<>();
    private long filterCourseId = -1L;
    private boolean suppressSpinner;
    private long pendingExportSessionId = -1L;

    private final AdapterView.OnItemSelectedListener courseListener = new AdapterView.OnItemSelectedListener() {
        @Override
        public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
            if (suppressSpinner) {
                return;
            }
            long newId = position <= 0 || position - 1 >= courses.size()
                    ? -1L : courses.get(position - 1).id;
            if (newId != filterCourseId) {
                filterCourseId = newId;
                refresh();
            }
        }

        @Override
        public void onNothingSelected(AdapterView<?> parent) {
        }
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_stats, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        this.container = ((AttendanceApp) requireActivity().getApplication()).getContainer();
        this.service = container.getAttendanceService();
        this.repository = container.getRepository();
        spinnerCourse = view.findViewById(R.id.spinnerStatsCourse);
        rvSessions = view.findViewById(R.id.rvSessions);
        rvStudentStats = view.findViewById(R.id.rvStudentStats);
        tvSessionsEmpty = view.findViewById(R.id.tvSessionsEmpty);
        tvCumulativeHint = view.findViewById(R.id.tvCumulativeHint);

        sessionAdapter = new SessionStatAdapter(this);
        rvSessions.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvSessions.setNestedScrollingEnabled(false);
        rvSessions.setAdapter(sessionAdapter);

        studentAdapter = new StudentStatAdapter();
        rvStudentStats.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvStudentStats.setNestedScrollingEnabled(false);
        rvStudentStats.setAdapter(studentAdapter);

        spinnerCourse.setOnItemSelectedListener(courseListener);
    }

    @Override
    public void onResume() {
        super.onResume();
        refresh();
    }

    private static final class StatsState {
        List<Course> courses = new ArrayList<>();
        long filterId = -1L;
        List<SessionStatAdapter.Item> sessions = new ArrayList<>();
        List<StudentStat> studentStats = new ArrayList<>();
    }

    private void refresh() {
        final long requestedFilter = filterCourseId;
        container.runTask(() -> {
            StatsState state = new StatsState();
            state.courses = repository.listCourses(true);
            long effective = requestedFilter;
            boolean found = false;
            if (effective > 0L) {
                for (Course c : state.courses) {
                    if (c.id == effective) {
                        found = true;
                        break;
                    }
                }
            }
            if (!found) {
                effective = -1L;
            }
            state.filterId = effective;
            List<AttendanceSession> sessions = service.listSessions(effective > 0L ? effective : null, true);
            for (AttendanceSession s : sessions) {
                SessionStat stat = service.getSessionStat(s.id);
                state.sessions.add(new SessionStatAdapter.Item(s, stat));
            }
            if (effective > 0L) {
                state.studentStats = service.getCourseStudentStats(effective);
            }
            return state;
        }, new AppContainer.TaskCallback<StatsState>() {
            @Override
            public void onSuccess(StatsState state) {
                if (getView() == null) {
                    return;
                }
                applyState(state);
            }

            @Override
            public void onError(Throwable error) {
                if (getView() != null) {
                    toast("加载统计失败：" + message(error));
                }
            }
        });
    }

    private void applyState(StatsState state) {
        courses = state.courses;
        filterCourseId = state.filterId;

        List<String> names = new ArrayList<>();
        names.add("全部课程");
        int selection = 0;
        for (int i = 0; i < courses.size(); i++) {
            Course c = courses.get(i);
            names.add(c.name + (c.active ? "" : "（已归档）"));
            if (c.id == filterCourseId) {
                selection = i + 1;
            }
        }
        suppressSpinner = true;
        ArrayAdapter<String> adapter = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_item, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerCourse.setAdapter(adapter);
        spinnerCourse.setSelection(selection);
        suppressSpinner = false;

        sessionAdapter.setItems(state.sessions);
        tvSessionsEmpty.setVisibility(state.sessions.isEmpty() ? View.VISIBLE : View.GONE);
        rvSessions.setVisibility(state.sessions.isEmpty() ? View.GONE : View.VISIBLE);

        studentAdapter.setItems(state.studentStats);
        if (filterCourseId <= 0L) {
            tvCumulativeHint.setText("请选择具体课程查看累计出勤（全部课程不汇总累计）");
        } else if (state.studentStats.isEmpty()) {
            tvCumulativeHint.setText("该课程暂无已结束的非演示场次；累计只统计已结束且非演示的场次");
        } else {
            tvCumulativeHint.setText("仅统计已结束且非演示的场次；已到 + 迟到计为实到");
        }
        rvStudentStats.setVisibility(state.studentStats.isEmpty() ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onExport(long sessionId) {
        pendingExportSessionId = sessionId;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/csv");
        intent.putExtra(Intent.EXTRA_TITLE, "考勤场次_" + sessionId + ".csv");
        startActivityForResult(intent, REQ_EXPORT_CSV);
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_EXPORT_CSV || resultCode != Activity.RESULT_OK || data == null) {
            return;
        }
        final Uri uri = data.getData();
        final long sessionId = pendingExportSessionId;
        pendingExportSessionId = -1L;
        if (uri == null || sessionId <= 0L) {
            return;
        }
        final Context appContext = requireContext().getApplicationContext();
        container.runTask(() -> {
            List<SessionExportRow> rows = repository.getSessionExportRows(sessionId);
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
                if (getView() != null) {
                    toast("CSV 已导出：" + value + " 条记录（UTF-8 BOM）");
                }
            }

            @Override
            public void onError(Throwable error) {
                if (getView() != null) {
                    toast("导出失败：" + message(error));
                }
            }
        });
    }

    private void toast(String text) {
        Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show();
    }

    private static String message(Throwable error) {
        if (error == null) {
            return "未知错误";
        }
        String m = error.getMessage();
        return m == null || m.trim().isEmpty() ? error.getClass().getSimpleName() : m;
    }
}