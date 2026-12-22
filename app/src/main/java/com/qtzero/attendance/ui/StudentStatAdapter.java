package com.qtzero.attendance.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.qtzero.attendance.R;
import com.qtzero.attendance.domain.StudentStat;

import java.util.ArrayList;
import java.util.List;

public final class StudentStatAdapter extends RecyclerView.Adapter<StudentStatAdapter.VH> {
    private final List<StudentStat> items = new ArrayList<>();

    public void setItems(List<StudentStat> data) {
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
                .inflate(R.layout.item_student_stat, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        StudentStat s = items.get(position);
        holder.tvName.setText(s.name + " · " + s.stuNo);
        holder.tvSummary.setText(s.summaryText());
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class VH extends RecyclerView.ViewHolder {
        final TextView tvName;
        final TextView tvSummary;

        VH(@NonNull View itemView) {
            super(itemView);
            tvName = itemView.findViewById(R.id.tvStudentStatName);
            tvSummary = itemView.findViewById(R.id.tvStudentStatSummary);
        }
    }
}