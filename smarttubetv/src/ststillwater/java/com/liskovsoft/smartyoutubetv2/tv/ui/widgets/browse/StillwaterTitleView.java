package com.liskovsoft.smartyoutubetv2.tv.ui.widgets.browse;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.FocusFinder;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.guard.ContentGuard;
import com.liskovsoft.smartyoutubetv2.common.stillwater.ParentScreen;
import com.liskovsoft.smartyoutubetv2.tv.R;

import java.util.ArrayList;
import java.util.List;

/**
 * Title view with the top navigation: Home, Search, Library, Settings.<br/>
 * The second row contains the sections of the library.<br/>
 * Without {@link #enableNavigation} works like the original title view (channel screens etc).
 */
public class StillwaterTitleView extends NavigateTitleView {
    private static final int TAB_ICON_SIZE_DP = 20;
    private NavigationListener mListener;
    private View mBar;
    private View mTabHome;
    private View mTabSearch;
    private View mTabLibrary;
    private View mTabSettings;
    private View mWelcome;
    private View mChipsScroll;
    private ViewGroup mChips;
    private List<BrowseSection> mLibrary = new ArrayList<>();
    private int mSelectedSectionId = -1;

    public interface NavigationListener {
        void onSectionClicked(int sectionId);
        void onSectionLongClicked(int sectionId);
        void onLibraryClicked();
        void onSearchClicked();
    }

    public StillwaterTitleView(Context context) {
        super(context);
    }

    public StillwaterTitleView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public StillwaterTitleView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public void enableNavigation(NavigationListener listener) {
        mListener = listener;

        mBar = findViewById(R.id.stillwater_bar);
        mWelcome = findViewById(R.id.stillwater_welcome);
        mChipsScroll = findViewById(R.id.stillwater_chips_scroll);
        mChips = findViewById(R.id.stillwater_chips);

        // The first row should stay on top when the second one appears
        ((LayoutParams) mBar.getLayoutParams()).gravity = Gravity.TOP | Gravity.START;

        alignClock();

        findViewById(R.id.stillwater_brand).setVisibility(View.VISIBLE);
        findViewById(R.id.stillwater_tabs).setVisibility(View.VISIBLE);

        mTabHome = initTab(R.id.stillwater_tab_home, R.drawable.icon_home, v -> mListener.onSectionClicked(MediaGroup.TYPE_HOME));
        mTabSearch = initTab(R.id.stillwater_tab_search, R.drawable.action_search, v -> mListener.onSearchClicked());
        mTabLibrary = initTab(R.id.stillwater_tab_library, R.drawable.icon_playlist, v -> mListener.onLibraryClicked());
        mTabSettings = initTab(R.id.stillwater_tab_settings, R.drawable.icon_settings, v -> mListener.onSectionClicked(MediaGroup.TYPE_SETTINGS));

        mTabHome.setOnLongClickListener(v -> {
            mListener.onSectionLongClicked(MediaGroup.TYPE_HOME);
            return true;
        });

        updateNavigation();
    }

    /**
     * The clock is centered vertically by default. Center it relative to the first row.
     */
    private void alignClock() {
        View clock = (View) findViewById(R.id.global_time).getParent();
        View logo = (View) clock.getParent();
        LayoutParams params = (LayoutParams) logo.getLayoutParams();
        params.gravity = Gravity.TOP | Gravity.END;
        params.height = getResources().getDimensionPixelSize(R.dimen.stillwater_bar_height);
        logo.setLayoutParams(params);
    }

    /**
     * @param library all sections except home and settings
     */
    public void setSections(List<BrowseSection> library, boolean isHomeEnabled, int selectedSectionId) {
        if (mListener == null) {
            return;
        }

        boolean chipHadFocus = mChips.hasFocus();

        mLibrary = library;

        if (!isChipsActual()) {
            mChips.removeAllViews();
            for (BrowseSection section : library) {
                mChips.addView(createChip(section));
            }
        }

        mSelectedSectionId = selectedSectionId;
        mTabHome.setVisibility(isHomeEnabled ? View.VISIBLE : View.GONE);
        mTabLibrary.setVisibility(library.isEmpty() ? View.GONE : View.VISIBLE);

        updateNavigation();

        if (chipHadFocus && !mChips.hasFocus() && isLibrarySelected()) {
            getSelectedView().requestFocus();
        }
    }

    private boolean isChipsActual() {
        if (mChips.getChildCount() != mLibrary.size()) {
            return false;
        }

        for (int i = 0; i < mLibrary.size(); i++) {
            TextView chip = (TextView) mChips.getChildAt(i);
            // The user can reorder and rename the sections
            if ((int) chip.getTag() != mLibrary.get(i).getId() || !TextUtils.equals(chip.getText(), mLibrary.get(i).getTitle())) {
                return false;
            }
        }

        return true;
    }

    private View createChip(BrowseSection section) {
        TextView chip = (TextView) LayoutInflater.from(getContext()).inflate(R.layout.stillwater_chip, mChips, false);
        chip.setText(section.getTitle());
        chip.setTag(section.getId());
        chip.setOnClickListener(v -> mListener.onSectionClicked(section.getId()));
        chip.setOnLongClickListener(v -> {
            mListener.onSectionLongClicked(section.getId());
            return true;
        });
        return chip;
    }

    private View initTab(int viewId, int iconResId, OnClickListener listener) {
        TextView tab = findViewById(viewId);
        tab.setOnClickListener(listener);

        Drawable source = ContextCompat.getDrawable(getContext(), iconResId);
        if (source != null) {
            Drawable icon = DrawableCompat.wrap(source.mutate());
            ColorStateList colors = ContextCompat.getColorStateList(getContext(), R.color.stillwater_tab_text);
            DrawableCompat.setTintList(icon, colors);
            int size = Math.round(TAB_ICON_SIZE_DP * getResources().getDisplayMetrics().density);
            icon.setBounds(0, 0, size, size);
            tab.setCompoundDrawablesRelative(icon, null, null, null);
        }

        return tab;
    }

    private void updateNavigation() {
        boolean isHome = mSelectedSectionId == MediaGroup.TYPE_HOME;
        boolean isLibrary = isLibrarySelected();

        mTabHome.setSelected(isHome);
        mTabSettings.setSelected(mSelectedSectionId == MediaGroup.TYPE_SETTINGS);
        mTabLibrary.setSelected(isLibrary);

        mTabSearch.setVisibility(ContentGuard.instance().isSearchEnabled() ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.stillwater_policy_status)).setText(ParentScreen.getStatus(getContext()));

        mWelcome.setVisibility(isHome ? View.VISIBLE : View.GONE);
        mChipsScroll.setVisibility(isLibrary ? View.VISIBLE : View.GONE);

        for (int i = 0; i < mChips.getChildCount(); i++) {
            View chip = mChips.getChildAt(i);
            chip.setSelected((int) chip.getTag() == mSelectedSectionId);
        }

        // Replaced by the search tab
        getSearchAffordanceView().setVisibility(View.GONE);
    }

    private boolean isLibrarySelected() {
        for (BrowseSection section : mLibrary) {
            if (section.getId() == mSelectedSectionId) {
                return true;
            }
        }

        return false;
    }

    private View getSelectedTab() {
        View[] tabs = {mTabHome, mTabLibrary, mTabSettings};

        for (View tab : tabs) {
            if (tab.isSelected() && tab.getVisibility() == View.VISIBLE) {
                return tab;
            }
        }

        // Nothing is selected until the sections are loaded
        return mTabSearch.getVisibility() == View.VISIBLE ? mTabSearch : mTabSettings;
    }

    /**
     * The view closest to the content
     */
    private View getSelectedView() {
        if (mChipsScroll.getVisibility() == View.VISIBLE) {
            for (int i = 0; i < mChips.getChildCount(); i++) {
                if (mChips.getChildAt(i).isSelected()) {
                    return mChips.getChildAt(i);
                }
            }
        }

        return getSelectedTab();
    }

    @Override
    public View focusSearch(View focused, int direction) {
        if (mListener == null || focused == null) {
            return super.focusSearch(focused, direction);
        }

        boolean isChip = mChips.hasFocus();

        switch (direction) {
            case View.FOCUS_LEFT:
            case View.FOCUS_RIGHT:
                // Stay inside the row
                ViewGroup row = isChip ? mChips : (ViewGroup) mBar;
                View next = FocusFinder.getInstance().findNextFocus(row, focused, direction);
                return next != null ? next : focused;
            case View.FOCUS_UP:
                return isChip ? getSelectedTab() : focused;
            case View.FOCUS_DOWN:
                if (!isChip && mChipsScroll.getVisibility() == View.VISIBLE) {
                    return getSelectedView();
                }
                break;
        }

        return super.focusSearch(focused, direction);
    }

    @Override
    protected boolean onRequestFocusInDescendants(int direction, Rect previouslyFocusedRect) {
        if (mListener == null) {
            return super.onRequestFocusInDescendants(direction, previouslyFocusedRect);
        }

        return getSelectedView().requestFocus();
    }

    @Override
    public void updateComponentsVisibility(int flags) {
        super.updateComponentsVisibility(flags);

        if (mListener != null) {
            getSearchAffordanceView().setVisibility(View.GONE);
        }
    }
}
