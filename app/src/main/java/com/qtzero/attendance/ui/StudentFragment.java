package com.qtzero.attendance.ui;

import android.os.Bundle;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.qtzero.attendance.AppContainer;
import com.qtzero.attendance.AttendanceApp;
import com.qtzero.attendance.R;
import com.qtzero.attendance.data.Repository;
import com.qtzero.attendance.data.model.Student;

import java.util.List;

public final class StudentFragment extends Fragment implements StudentAdapter.Listener {
    private AppContainer container;
    private Repository repository;
    private StudentAdapter adapter;
    private RecyclerView rvStudents;
    private TextView tvEmpty;
    private SwitchMaterial switchArchived;
    private MaterialButton btnImportDemo;
    private MaterialButton btnAddStudent;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_student, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        this.container = ((AttendanceApp) requireActivity().getApplication()).getContainer();
        this.repository = container.getRepository();
        rvStudents = view.findViewById(R.id.rvStudents);
        tvEmpty = view.findViewById(R.id.tvStudentEmpty);
        switchArchived = view.findViewById(R.id.switchArchived);
        btnImportDemo = view.findViewById(R.id.btnImportDemo);
        btnAddStudent = view.findViewById(R.id.btnAddStudent);

        adapter = new StudentAdapter(this);
        rvStudents.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvStudents.setAdapter(adapter);

        switchArchived.setOnCheckedChangeListener((buttonView, isChecked) -> refresh());
        btnAddStudent.setOnClickListener(v -> showStudentDialog(null));
        btnImportDemo.setOnClickListener(v -> importDemo());
    }

    @Override
    public void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        final boolean includeArchived = switchArchived != null && switchArchived.isChecked();
        container.runTask(() -> repository.listStudents(includeArchived),
                new AppContainer.TaskCallback<List<Student>>() {
                    @Override
                    public void onSuccess(List<Student> value) {
                        if (getView() == null) {
                            return;
                        }
                        adapter.setItems(value);
                        tvEmpty.setVisibility(value.isEmpty() ? View.VISIBLE : View.GONE);
                        rvStudents.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
                    }

                    @Override
                    public void onError(Throwable error) {
                        if (getView() != null) {
                            toast("加载学生失败：" + message(error));
                        }
                    }
                });
    }

    private void importDemo() {
        btnImportDemo.setEnabled(false);
        container.runTask(() -> repository.importDemoStudents(null),
                new AppContainer.TaskCallback<Integer>() {
                    @Override
                    public void onSuccess(Integer value) {
                        if (getView() == null) {
                            return;
                        }
                        btnImportDemo.setEnabled(true);
                        toast("已导入演示学生：新增 " + value + " 人（已存在学号自动跳过）");
                        refresh();
                    }

                    @Override
                    public void onError(Throwable error) {
                        if (getView() == null) {
                            return;
                        }
                        btnImportDemo.setEnabled(true);
                        toast("导入失败：" + message(error));
                    }
                });
    }

    private void showStudentDialog(@Nullable final Student existing) {
        LinearLayout box = new LinearLayout(requireContext());
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        box.setPadding(pad, dp(8), pad, 0);

        final EditText etNo = field("学号（必填，唯一）", existing == null ? "" : existing.stuNo);
        final EditText etName = field("姓名（必填）", existing == null ? "" : existing.name);
        box.addView(etNo);
        box.addView(etName);

        final AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(existing == null ? "新增学生" : "编辑学生")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    final String no = etNo.getText().toString().trim();
                    final String name = etName.getText().toString().trim();
                    if (no.isEmpty()) {
                        etNo.setError("学号不能为空");
                        etNo.requestFocus();
                        return;
                    }
                    if (name.isEmpty()) {
                        etName.setError("姓名不能为空");
                        etName.requestFocus();
                        return;
                    }
                    dialog.dismiss();
                    container.runTask(() -> {
                        if (existing == null) {
                            return repository.createStudent(no, name);
                        } else {
                            repository.updateStudent(existing.id, no, name);
                            return existing.id;
                        }
                    }, new AppContainer.TaskCallback<Long>() {
                        @Override
                        public void onSuccess(Long value) {
                            if (getView() != null) {
                                toast(existing == null ? "学生已新增" : "学生信息已更新");
                                refresh();
                            }
                        }

                        @Override
                        public void onError(Throwable error) {
                            if (getView() != null) {
                                toast("保存失败：" + message(error));
                            }
                        }
                    });
                }));
        dialog.show();
    }

    @Override
    public void onEdit(Student student) {
        showStudentDialog(student);
    }

    @Override
    public void onArchiveToggle(Student student) {
        if (student.active) {
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("归档学生「" + student.name + "」？")
                    .setMessage("归档后不再加入新场次名单，历史场次快照与统计不受影响，可随时恢复。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("归档", (dialog, which) -> setActive(student, false))
                    .show();
        } else {
            setActive(student, true);
        }
    }

    private void setActive(Student student, boolean active) {
        container.runTask(() -> {
            repository.setStudentActive(student.id, active);
            return null;
        }, new AppContainer.TaskCallback<Void>() {
            @Override
            public void onSuccess(Void value) {
                if (getView() != null) {
                    toast(active ? "学生已恢复" : "学生已归档");
                    refresh();
                }
            }

            @Override
            public void onError(Throwable error) {
                if (getView() != null) {
                    toast("操作失败：" + message(error));
                }
            }
        });
    }

    private EditText field(String hint, String value) {
        EditText et = new EditText(requireContext());
        et.setHint(hint);
        et.setText(value == null ? "" : value);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        et.setLayoutParams(lp);
        return et;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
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