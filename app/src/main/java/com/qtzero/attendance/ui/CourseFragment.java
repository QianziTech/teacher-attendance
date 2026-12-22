package com.qtzero.attendance.ui;

import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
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
import com.qtzero.attendance.AppContainer;
import com.qtzero.attendance.AttendanceApp;
import com.qtzero.attendance.R;
import com.qtzero.attendance.data.Repository;
import com.qtzero.attendance.data.model.Course;
import com.qtzero.attendance.data.model.Student;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class CourseFragment extends Fragment implements CourseAdapter.Listener {
    private AppContainer container;
    private Repository repository;
    private CourseAdapter adapter;
    private RecyclerView rvCourses;
    private TextView tvEmpty;
    private MaterialButton btnNewCourse;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_course, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        this.container = ((AttendanceApp) requireActivity().getApplication()).getContainer();
        this.repository = container.getRepository();
        rvCourses = view.findViewById(R.id.rvCourses);
        tvEmpty = view.findViewById(R.id.tvCourseEmpty);
        btnNewCourse = view.findViewById(R.id.btnNewCourse);
        adapter = new CourseAdapter(this);
        rvCourses.setLayoutManager(new LinearLayoutManager(requireContext()));
        rvCourses.setAdapter(adapter);
        btnNewCourse.setOnClickListener(v -> showCourseDialog(null));
    }

    @Override
    public void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        container.runTask(() -> {
            List<Course> all = repository.listCourses(true);
            long storedCurrent = container.getCurrentCourseId();
            long effectiveCurrent = -1L;
            for (Course c : all) {
                if (c.active && c.id == storedCurrent) {
                    effectiveCurrent = storedCurrent;
                    break;
                }
            }
            if (effectiveCurrent <= 0L) {
                for (Course c : all) {
                    if (c.active) {
                        effectiveCurrent = c.id;
                        break;
                    }
                }
                if (effectiveCurrent > 0L) {
                    container.setCurrentCourseId(effectiveCurrent);
                }
            }
            List<CourseAdapter.Item> items = new ArrayList<>();
            for (Course c : all) {
                items.add(new CourseAdapter.Item(c, repository.getMemberCount(c.id),
                        c.active && c.id == effectiveCurrent));
            }
            return items;
        }, new AppContainer.TaskCallback<List<CourseAdapter.Item>>() {
            @Override
            public void onSuccess(List<CourseAdapter.Item> value) {
                if (getView() == null) {
                    return;
                }
                adapter.setItems(value);
                tvEmpty.setVisibility(value.isEmpty() ? View.VISIBLE : View.GONE);
                rvCourses.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
            }

            @Override
            public void onError(Throwable error) {
                if (getView() != null) {
                    toast("加载课程失败：" + message(error));
                }
            }
        });
    }

    @Override
    public void onSetCurrent(Course course) {
        if (!course.active) {
            return;
        }
        container.setCurrentCourseId(course.id);
        toast("当前课程已切换为「" + course.name + "」");
        refresh();
    }

    @Override
    public void onEdit(Course course) {
        showCourseDialog(course);
    }

    @Override
    public void onMembers(Course course) {
        container.runTask(() -> {
            List<Student> students = repository.listAllActiveStudents();
            List<Student> members = repository.listActiveMembers(course.id);
            Set<Long> memberIds = new HashSet<>();
            for (Student s : members) {
                memberIds.add(s.id);
            }
            return new MemberData(students, memberIds);
        }, new AppContainer.TaskCallback<MemberData>() {
            @Override
            public void onSuccess(MemberData data) {
                if (getView() == null) {
                    return;
                }
                if (data.students.isEmpty()) {
                    toast("暂无在读学生，请先到「学生」页新增或导入演示学生");
                    return;
                }
                showMembersDialog(course, data);
            }

            @Override
            public void onError(Throwable error) {
                if (getView() != null) {
                    toast("加载名单失败：" + message(error));
                }
            }
        });
    }

    @Override
    public void onArchiveToggle(Course course) {
        if (course.active) {
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("归档课程「" + course.name + "」？")
                    .setMessage("归档后不能用于创建新场次，历史场次与统计不受影响，可随时恢复。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("归档", (dialog, which) ->
                            container.runTask(() -> {
                                repository.setCourseActive(course.id, false);
                                if (container.getCurrentCourseId() == course.id) {
                                    container.setCurrentCourseId(-1L);
                                }
                                return null;
                            }, new AppContainer.TaskCallback<Void>() {
                                @Override
                                public void onSuccess(Void value) {
                                    if (getView() != null) {
                                        toast("课程已归档");
                                        refresh();
                                    }
                                }

                                @Override
                                public void onError(Throwable error) {
                                    if (getView() != null) {
                                        toast("归档失败：" + message(error));
                                    }
                                }
                            }))
                    .show();
        } else {
            container.runTask(() -> {
                repository.setCourseActive(course.id, true);
                return null;
            }, new AppContainer.TaskCallback<Void>() {
                @Override
                public void onSuccess(Void value) {
                    if (getView() != null) {
                        toast("课程已恢复");
                        refresh();
                    }
                }

                @Override
                public void onError(Throwable error) {
                    if (getView() != null) {
                        toast("恢复失败：" + message(error));
                    }
                }
            });
        }
    }

    private void showCourseDialog(@Nullable final Course existing) {
        LinearLayout box = new LinearLayout(requireContext());
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        box.setPadding(pad, dp(8), pad, 0);

        final EditText etName = field("课程名称（必填）", existing == null ? "" : existing.name);
        final EditText etClass = field("班级（可选）", existing == null ? "" : existing.className);
        final EditText etRoom = field("教室（可选）", existing == null ? "" : existing.room);
        final EditText etTime = field("上课时间（可选）", existing == null ? "" : existing.time);
        box.addView(etName);
        box.addView(etClass);
        box.addView(etRoom);
        box.addView(etTime);

        final AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(existing == null ? "新建课程" : "编辑课程")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String name = etName.getText().toString().trim();
                    if (name.isEmpty()) {
                        etName.setError("课程名称不能为空");
                        etName.requestFocus();
                        return;
                    }
                    final String className = etClass.getText().toString().trim();
                    final String room = etRoom.getText().toString().trim();
                    final String time = etTime.getText().toString().trim();
                    dialog.dismiss();
                    container.runTask(() -> {
                        if (existing == null) {
                            long id = repository.createCourse(name, className, room, time);
                            container.setCurrentCourseId(id);
                            return id;
                        } else {
                            repository.updateCourse(existing.id, name, className, room, time);
                            return existing.id;
                        }
                    }, new AppContainer.TaskCallback<Long>() {
                        @Override
                        public void onSuccess(Long value) {
                            if (getView() != null) {
                                toast(existing == null ? "课程已创建" : "课程已更新");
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

    private void showMembersDialog(final Course course, final MemberData data) {
        final String[] labels = new String[data.students.size()];
        final boolean[] checked = new boolean[data.students.size()];
        for (int i = 0; i < data.students.size(); i++) {
            Student s = data.students.get(i);
            labels[i] = s.name + "（" + s.stuNo + "）";
            checked[i] = data.memberIds.contains(s.id);
        }
        final AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle("课程成员 · " + course.name)
                .setMultiChoiceItems(labels, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setNegativeButton("取消", null)
                .setNeutralButton("导入演示名单", null)
                .setPositiveButton("保存成员", null)
                .create();
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                Set<Long> selected = new HashSet<>();
                for (int i = 0; i < data.students.size(); i++) {
                    if (checked[i]) {
                        selected.add(data.students.get(i).id);
                    }
                }
                dialog.dismiss();
                container.runTask(() -> {
                    repository.setCourseMembers(course.id, selected);
                    return null;
                }, new AppContainer.TaskCallback<Void>() {
                    @Override
                    public void onSuccess(Void value) {
                        if (getView() != null) {
                            toast("成员名单已保存（" + selected.size() + " 人）");
                            refresh();
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        if (getView() != null) {
                            toast("保存成员失败：" + message(error));
                        }
                    }
                });
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                dialog.dismiss();
                container.runTask(() -> repository.importDemoStudents(course.id),
                        new AppContainer.TaskCallback<Integer>() {
                            @Override
                            public void onSuccess(Integer value) {
                                if (getView() != null) {
                                    toast("演示名单已导入：新增 " + value + " 名学生并加入课程");
                                    refresh();
                                }
                            }

                            @Override
                            public void onError(Throwable error) {
                                if (getView() != null) {
                                    toast("导入失败：" + message(error));
                                }
                            }
                        });
            });
        });
        dialog.show();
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

    private static final class MemberData {
        final List<Student> students;
        final Set<Long> memberIds;

        MemberData(List<Student> students, Set<Long> memberIds) {
            this.students = students;
            this.memberIds = memberIds;
        }
    }
}