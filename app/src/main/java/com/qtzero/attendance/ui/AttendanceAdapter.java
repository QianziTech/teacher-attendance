package com.qtzero.attendance.ui;

import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.qtzero.attendance.R;
import com.qtzero.attendance.data.model.AttendanceRecord;
import com.qtzero.attendance.domain.Source;
import com.qtzero.attendance.domain.Status;
import com.qtzero.attendance.util.TimeFmt;

import java.util.ArrayList;
import java.util.List;

public final class AttendanceAdapter extends RecyclerView.Adapter<AttendanceAdapter.VH> {
    public interface Listener {
        void onCorrect(AttendanceRecord record);

        void onRevokeOrUnlock(AttendanceRecord record);
    }

    private final Listener listener;
    private final List<AttendanceRecord> items = new ArrayList<>();

    public AttendanceAdapter(Listener listener) {
        this.listener = listener;
    }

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
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_attendance, parent, false);
        return new VH(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        final AttendanceRecord record = items.get(position);
        holder.tvName.setText(record.nameSnapshot);
        holder.tvStuNo.setText("学号 " + record.stuNoSnapshot);
        holder.tvStatus.setText(record.status.label);
        holder.tvStatus.setBackground(statusBackground(holder.itemView, record.status));

        StringBuilder sb = new StringBuilder();
        sb.append("来源：").append(record.source == Source.NONE ? "未签到" : record.source.label);
        if (record.hasCheckTime()) {
            sb.append(" · 时间 ").append(TimeFmt.formatTime(record.checkTime));
        }
        if (record.manualLock) {
            sb.append(" · 已人工锁定");
        }
        holder.tvSourceTime.setText(sb.toString());

        holder.btnCorrect.setOnClickListener(v -> listener.onCorrect(record));
        if (record.canRevoke()) {
            holder.btnRevoke.setVisibility(View.VISIBLE);
            holder.btnRevoke.setText(record.isRevokedLock() ? "解除锁定" : "撤销");
            holder.btnRevoke.setOnClickListener(v -> listener.onRevokeOrUnlock(record));
        } else {
            holder.btnRevoke.setVisibility(View.GONE);
            holder.btnRevoke.setOnClickListener(null);
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private static GradientDrawable statusBackground(View view, Status status) {
        int bg;
        int fg;
        if (status == Status.PRESENT) {
            bg = R.color.success_bg;
            fg = R.color.success;
        } else if (status == Status.LATE) {
            bg = R.color.late_bg;
            fg = R.color.late;
        } else if (status == Status.LEAVE) {
            bg = R.color.leave_bg;
            fg = R.color.leave;
        } else {
            bg = R.color.absent_bg;
            fg = R.color.absent;
        }
        GradientDrawable d = new GradientDrawable();
        d.setColor(ContextCompat.getColor(view.getContext(), bg));
        d.setCornerRadius(100f);
        ((TextView) view.findViewById(R.id.tvStatus))
                .setTextColor(ContextCompat.getColor(view.getContext(), fg));
        return d;
    }

    static final class VH extends RecyclerView.ViewHolder {
        final TextView tvName;
        final TextView tvStuNo;
        final TextView tvStatus;
        final TextView tvSourceTime;
        final MaterialButton btnCorrect;
        final MaterialButton btnRevoke;

        VH(@NonNull View itemView) {
            super(itemView);
            tvName = itemView.findViewById(R.id.tvName);
            tvStuNo = itemView.findViewById(R.id.tvStuNo);
            tvStatus = itemView.findViewById(R.id.tvStatus);
            tvSourceTime = itemView.findViewById(R.id.tvSourceTime);
            btnCorrect = itemView.findViewById(R.id.btnCorrect);
            btnRevoke = itemView.findViewById(R.id.btnRevoke);
        }
    }
}