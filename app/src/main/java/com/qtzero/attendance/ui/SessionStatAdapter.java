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
import com.qtzero.attendance.data.model.AttendanceSession;
import com.qtzero.attendance.domain.SessionStat;
import com.qtzero.attendance.util.TimeFmt;

import java.util.ArrayList;
import java.util.List;

public final class SessionStatAdapter extends RecyclerView.Adapter<SessionStatAdapter.VH> {
    public static final class Item {
        public final AttendanceSession session;
        public final SessionStat stat;

        public Item(AttendanceSession session, SessionStat stat) {
            this.session = session;
            this.stat = stat;
        }
    }

    public interface Listener {
        void onView(long sessionId);

        void onExport(long sessionId);
    }

    private final Listener listener;
    private final List<Item> items = new ArrayList<>();

    public SessionStatAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setItems(List<Item> data) {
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
                .inflate(R.layout.item_session_stat, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        final Item item = items.get(position);
        final AttendanceSession s = item.session;
        holder.tvTitle.setText(s.courseName + " · #" + s.id);
        StringBuilder meta = new StringBuilder();
        meta.append(TimeFmt.formatDateTime(s.startTime));
        if (s.endTime > 0L) {
            meta.append(" ～ ").append(TimeFmt.formatTime(s.endTime));
        }
        meta.append(" · ").append(s.mode.label);
        holder.tvMeta.setText(meta.toString());
        holder.tvSummary.setText(item.stat.summaryText());
        holder.tvRate.setText(item.stat.rateSummaryText());

        if (s.ongoing()) {
            holder.tvTag.setText("进行中");
            holder.tvTag.setTextColor(ContextCompat.getColor(holder.itemView.getContext(), R.color.success));
            holder.tvTag.setBackground(rounded(holder.itemView, R.color.success_bg));
        } else if (s.demo) {
            holder.tvTag.setText("演示");
            holder.tvTag.setTextColor(ContextCompat.getColor(holder.itemView.getContext(), R.color.late));
            holder.tvTag.setBackground(rounded(holder.itemView, R.color.late_bg));
        } else {
            holder.tvTag.setText("已结束");
            holder.tvTag.setTextColor(ContextCompat.getColor(holder.itemView.getContext(), R.color.absent));
            holder.tvTag.setBackground(rounded(holder.itemView, R.color.absent_bg));
        }

        holder.btnViewResult.setOnClickListener(v -> listener.onView(s.id));
        holder.btnExport.setEnabled(!s.ongoing());
        holder.btnExport.setText(s.ongoing() ? "结束场次后可导出" : "导出 CSV");
        holder.btnExport.setOnClickListener(v -> listener.onExport(s.id));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private static GradientDrawable rounded(View view, int colorRes) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(ContextCompat.getColor(view.getContext(), colorRes));
        d.setCornerRadius(100f);
        return d;
    }

    static final class VH extends RecyclerView.ViewHolder {
        final TextView tvTitle;
        final TextView tvTag;
        final TextView tvMeta;
        final TextView tvSummary;
        final TextView tvRate;
        final MaterialButton btnViewResult;
        final MaterialButton btnExport;

        VH(@NonNull View itemView) {
            super(itemView);
            tvTitle = itemView.findViewById(R.id.tvSessionTitle);
            tvTag = itemView.findViewById(R.id.tvSessionTag);
            tvMeta = itemView.findViewById(R.id.tvSessionMeta);
            tvSummary = itemView.findViewById(R.id.tvSessionSummary);
            tvRate = itemView.findViewById(R.id.tvSessionRate);
            btnViewResult = itemView.findViewById(R.id.btnViewResult);
            btnExport = itemView.findViewById(R.id.btnExportCsv);
        }
    }
}