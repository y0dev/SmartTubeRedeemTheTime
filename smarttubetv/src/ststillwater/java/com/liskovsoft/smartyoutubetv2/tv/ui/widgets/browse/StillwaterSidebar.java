package com.liskovsoft.smartyoutubetv2.tv.ui.widgets.browse;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.FocusFinder;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.stillwater.StillwaterGuard;
import com.liskovsoft.smartyoutubetv2.tv.R;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The main navigation. Always visible on the left of the main screen.
 */
public class StillwaterSidebar extends LinearLayout {
    private static final int ICON_SIZE_DP = 20;
    /** Not a section. All sections of YouTube that don't have their own item. */
    private static final int LIBRARY = -100;
    private final Map<Integer, View> mSectionItems = new LinkedHashMap<>();
    private final Listener mListener;
    private int mSelectedId = MediaGroup.TYPE_HOME;

    public interface Listener {
        void onSectionClicked(int sectionId);
        void onSectionLongClicked(int sectionId);
        void onLibraryClicked();
        void onSearchClicked();
        void onParentClicked();
        /**
         * @return the view to focus on the right side or null
         */
        View findContent();
    }

    public StillwaterSidebar(@NonNull Context context, @NonNull Listener listener) {
        super(context);

        mListener = listener;

        setOrientation(VERTICAL);
        setBackgroundColor(ContextCompat.getColor(context, R.color.stillwater_sidebar));
        int horizontal = getResources().getDimensionPixelSize(R.dimen.stillwater_sidebar_padding);
        int vertical = getResources().getDimensionPixelSize(R.dimen.lb_browse_padding_top);
        setPadding(horizontal, vertical, horizontal, vertical);
        inflate(context, R.layout.stillwater_sidebar, this);

        initSection(R.id.stillwater_item_home, R.drawable.icon_home, MediaGroup.TYPE_HOME);
        initSection(R.id.stillwater_item_channels, R.drawable.icon_channels, StillwaterGuard.SECTION_MY_CHANNELS);
        initSection(R.id.stillwater_item_news, R.drawable.icon_news, StillwaterGuard.SECTION_NEWS);
        initSection(R.id.stillwater_item_continue, R.drawable.icon_history, StillwaterGuard.SECTION_CONTINUE);
        initSection(R.id.stillwater_item_settings, R.drawable.icon_settings, MediaGroup.TYPE_SETTINGS);
        mSectionItems.put(LIBRARY, initItem(R.id.stillwater_item_library, R.drawable.icon_playlist, v -> mListener.onLibraryClicked()));
        initItem(R.id.stillwater_item_search, R.drawable.action_search, v -> mListener.onSearchClicked());
        initItem(R.id.stillwater_item_parent, R.drawable.stillwater_lock, v -> mListener.onParentClicked());

        findViewById(R.id.stillwater_item_home).setOnLongClickListener(v -> {
            mListener.onSectionLongClicked(MediaGroup.TYPE_HOME);
            return true;
        });
    }

    private void initSection(int viewId, int iconResId, int sectionId) {
        mSectionItems.put(sectionId, initItem(viewId, iconResId, v -> mListener.onSectionClicked(sectionId)));
    }

    private View initItem(int viewId, int iconResId, OnClickListener listener) {
        TextView item = findViewById(viewId);
        item.setOnClickListener(listener);

        Drawable source = ContextCompat.getDrawable(getContext(), iconResId);
        if (source != null) {
            Drawable icon = DrawableCompat.wrap(source.mutate());
            ColorStateList colors = ContextCompat.getColorStateList(getContext(), R.color.stillwater_tab_text);
            DrawableCompat.setTintList(icon, colors);
            int size = Math.round(ICON_SIZE_DP * getResources().getDisplayMetrics().density);
            icon.setBounds(0, 0, size, size);
            item.setCompoundDrawablesRelative(icon, null, null, null);
        }

        return item;
    }

    public void setSectionVisible(int sectionId, boolean isVisible) {
        setItemVisible(sectionId, isVisible);
    }

    public void setLibraryVisible(boolean isVisible) {
        setItemVisible(LIBRARY, isVisible);
    }

    private void setItemVisible(int id, boolean isVisible) {
        View item = mSectionItems.get(id);

        if (item == null) {
            return;
        }

        boolean hadFocus = item.hasFocus();
        item.setVisibility(isVisible ? VISIBLE : GONE);

        if (hadFocus && !isVisible) {
            requestFocus();
        }
    }

    public void setSelectedSection(int sectionId) {
        mSelectedId = mSectionItems.containsKey(sectionId) ? sectionId : LIBRARY;

        for (Map.Entry<Integer, View> entry : mSectionItems.entrySet()) {
            entry.getValue().setSelected(entry.getKey() == mSelectedId);
        }
    }

    public View getSelectedItem() {
        View selected = mSectionItems.get(mSelectedId);

        return selected != null && selected.getVisibility() == VISIBLE ? selected : findViewById(R.id.stillwater_item_settings);
    }

    @Override
    public View focusSearch(View focused, int direction) {
        switch (direction) {
            case FOCUS_UP:
            case FOCUS_DOWN:
                View next = FocusFinder.getInstance().findNextFocus(this, focused, direction);
                return next != null ? next : focused;
            case FOCUS_LEFT:
            case FOCUS_RIGHT:
                boolean isRtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
                View content = (direction == FOCUS_RIGHT) != isRtl ? mListener.findContent() : null;
                return content != null ? content : focused;
        }

        return super.focusSearch(focused, direction);
    }

    @Override
    protected boolean onRequestFocusInDescendants(int direction, Rect previouslyFocusedRect) {
        return getSelectedItem().requestFocus();
    }
}
