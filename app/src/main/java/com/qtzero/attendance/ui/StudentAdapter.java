package com.qtzero.attendance.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.qtzero.attendance.R;
import com.qtzero.attendance.data.model.Student;

import java.util.ArrayList;
import java.util.List;

public final class StudentAdapter extends RecyclerView.Adapter<StudentAdapter.VH> {
    public interface Listener {
        void onEdit(Student student);

        void onArchiveToggle(Student student);
    }

    private final Listener listener;
    private final List<Student> items = new ArrayList<>();

    public StudentAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setItems(List<Student> data) {
        items.clear();
        if (data != null) {
            items.addAll(data);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_student, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        final Student s = items.get(position);
        holder.tvName.setText(s.name);
        holder.tvNo.setText("学号 " + s.stuNo);
        holder.tvStatus.setText(s.active ? "在读（可加入课程名单）" : "已归档（历史场次快照不受影响）");
        holder.btnArchive.setText(s.active ? "归档" : "恢复");
        holder.btnEdit.setOnClickListener(v -> listener.onEdit(s));
        holder.btnArchive.setOnClickListener(v -> listener.onArchiveToggle(s));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class VH extends RecyclerView.ViewHolder {
        final TextView tvName;
        final TextView tvNo;
        final TextView tvStatus;
        final MaterialButton btnEdit;
        final MaterialButton btnArchive;

        VH(@NonNull View itemView) {
            super(itemView);
            tvName = itemView.findViewById(R.id.tvStudentName);
            tvNo = itemView.findViewById(R.id.tvStudentNo);
            tvStatus = itemView.findViewById(R.id.tvStudentStatus);
            btnEdit = itemView.findViewById(R.id.btnEditStudent);
            btnArchive = itemView.findViewById(R.id.btnArchiveStudent);
        }
    }
}