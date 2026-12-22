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
import com.qtzero.attendance.data.model.Course;

import java.util.ArrayList;
import java.util.List;

public final class CourseAdapter extends RecyclerView.Adapter<CourseAdapter.VH> {
    public static final class Item {
        public final Course course;
        public final int memberCount;
        public final boolean current;

        public Item(Course course, int memberCount, boolean current) {
            this.course = course;
            this.memberCount = memberCount;
            this.current = current;
        }
    }

    public interface Listener {
        void onSetCurrent(Course course);

        void onEdit(Course course);

        void onMembers(Course course);

        void onArchiveToggle(Course course);
    }

    private final Listener listener;
    private final List<Item> items = new ArrayList<>();

    public CourseAdapter(Listener listener) {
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
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_course, parent, false);
        return new VH(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        final Item item = items.get(position);
        final Course c = item.course;
        holder.tvName.setText(c.name);
        holder.tvMeta.setText(c.metaText());
        holder.tvMembers.setText("课程成员 " + item.memberCount + " 人");

        if (!c.active) {
            holder.tvTag.setText("已归档");
            holder.tvTag.setTextColor(ContextCompat.getColor(holder.itemView.getContext(), R.color.absent));
            holder.tvTag.setBackground(rounded(holder.itemView, R.color.absent_bg));
        } else if (item.current) {
            holder.tvTag.setText("当前课程");
            holder.tvTag.setTextColor(ContextCompat.getColor(holder.itemView.getContext(), R.color.success));
            holder.tvTag.setBackground(rounded(holder.itemView, R.color.success_bg));
        } else {
            holder.tvTag.setText("可用");
            holder.tvTag.setTextColor(ContextCompat.getColor(holder.itemView.getContext(), R.color.primary));
            holder.tvTag.setBackground(rounded(holder.itemView, R.color.primary_container));
        }

        holder.btnSetCurrent.setEnabled(c.active && !item.current);
        holder.btnSetCurrent.setText(item.current ? "当前课程" : "设为当前");
        holder.btnMembers.setEnabled(c.active);
        holder.btnArchive.setText(c.active ? "归档" : "恢复");

        holder.btnSetCurrent.setOnClickListener(v -> listener.onSetCurrent(c));
        holder.btnEdit.setOnClickListener(v -> listener.onEdit(c));
        holder.btnMembers.setOnClickListener(v -> listener.onMembers(c));
        holder.btnArchive.setOnClickListener(v -> listener.onArchiveToggle(c));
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
        final TextView tvName;
        final TextView tvTag;
        final TextView tvMeta;
        final TextView tvMembers;
        final MaterialButton btnSetCurrent;
        final MaterialButton btnMembers;
        final MaterialButton btnEdit;
        final MaterialButton btnArchive;

        VH(@NonNull View itemView) {
            super(itemView);
            tvName = itemView.findViewById(R.id.tvCourseName);
            tvTag = itemView.findViewById(R.id.tvCourseTag);
            tvMeta = itemView.findViewById(R.id.tvCourseMeta);
            tvMembers = itemView.findViewById(R.id.tvCourseMembers);
            btnSetCurrent = itemView.findViewById(R.id.btnSetCurrent);
            btnMembers = itemView.findViewById(R.id.btnMembers);
            btnEdit = itemView.findViewById(R.id.btnEditCourse);
            btnArchive = itemView.findViewById(R.id.btnArchiveCourse);
        }
    }
}