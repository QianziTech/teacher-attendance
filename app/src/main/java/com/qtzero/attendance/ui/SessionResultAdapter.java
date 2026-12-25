package com.qtzero.attendance.ui;

import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.qtzero.attendance.R;
import com.qtzero.attendance.data.model.AttendanceRecord;
import com.qtzero.attendance.domain.Source;
import com.qtzero.attendance.domain.Status;
import com.qtzero.attendance.util.TimeFmt;

import java.util.ArrayList;
import java.util.List;

public final class SessionResultAdapter extends RecyclerView.Adapter<SessionResultAdapter.VH> {
    private final List<AttendanceRecord> items = new ArrayList<>();

    public void setItems(List<AttendanceRecord> data) {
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
                .inflate(R.layout.item_session_result, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        final AttendanceRecord record = items.get(position);
        holder.tvName.setText(record.nameSnapshot == null ? "" : record.nameSnapshot);
        holder.tvStuNo.setText("学号 " + (record.stuNoSnapshot == null ? "—" : record.stuNoSnapshot));
        holder.tvStatus.setText(record.status.label);
        holder.tvStatus.setTextColor(ContextCompat.getColor(
                holder.itemView.getContext(), statusForeground(record.status)));
        holder.tvStatus.setBackground(rounded(holder.itemView, statusBackground(record.status)));

        StringBuilder sb = new StringBuilder();
        sb.append("来源：").append(record.source == Source.NONE ? "未签到" : record.source.label);
        if (record.hasCheckTime()) {
            sb.append(" · 签到时间 ").append(TimeFmt.formatTime(record.checkTime));
        }
        if (record.manualLock) {
            sb.append(" · 已人工锁定");
        }
        holder.tvSourceTime.setText(sb.toString());
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private static int statusBackground(Status status) {
        if (status == Status.PRESENT) {
            return R.color.success_bg;
        } else if (status == Status.LATE) {
            return R.color.late_bg;
        } else if (status == Status.LEAVE) {
            return R.color.leave_bg;
        }
        return R.color.absent_bg;
    }

    private static int statusForeground(Status status) {
        if (status == Status.PRESENT) {
            return R.color.success;
        } else if (status == Status.LATE) {
            return R.color.late;
        } else if (status == Status.LEAVE) {
            return R.color.leave;
        }
        return R.color.absent;
    }

    private static GradientDrawable rounded(View view, int colorRes) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(ContextCompat.getColor(view.getContext(), colorRes));
        d.setCornerRadius(100f);
        return d;
    }

    static final class VH extends RecyclerView.ViewHolder {
        final TextView tvName;
        final TextView tvStuNo;
        final TextView tvStatus;
        final TextView tvSourceTime;

        VH(@NonNull View itemView) {
            super(itemView);
            tvName = itemView.findViewById(R.id.tvResultStudentName);
            tvStuNo = itemView.findViewById(R.id.tvResultStudentNo);
            tvStatus = itemView.findViewById(R.id.tvResultStudentStatus);
            tvSourceTime = itemView.findViewById(R.id.tvResultSourceTime);
        }
    }
}