package com.liskovsoft.smartyoutubetv2.tv.ui.widgets.browse;

import android.content.Context;
import android.graphics.Rect;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.FocusFinder;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.stillwater.MyChannels;
import com.liskovsoft.smartyoutubetv2.common.stillwater.ParentScreen;
import com.liskovsoft.smartyoutubetv2.common.stillwater.StillwaterGuard;
import com.liskovsoft.smartyoutubetv2.tv.R;

import java.util.ArrayList;
import java.util.List;

/**
 * Title view of the main screen: the name of the section and the policy. The second row contains the sections of the library,
 * the third one the filters of the channels.<br/>
 * Without {@link #enableNavigation} works like the original title view (channel screens etc).
 */
public class StillwaterTitleView extends NavigateTitleView {
    private NavigationListener mListener;
    private View mBar;
    private TextView mHeading;
    private View mChipsScroll;
    private ViewGroup mChips;
    private View mFiltersScroll;
    private ViewGroup mFilters;
    private List<BrowseSection> mLibrary = new ArrayList<>();
    private int mSelectedSectionId = -1;
    /** Not a section. The button that comes after them. */
    private static final int SHOW_SUBSCRIPTIONS = -1;
    private boolean mHasSubscriptionsButton;

    public interface NavigationListener {
        void onSectionClicked(int sectionId);
        void onSectionLongClicked(int sectionId);
        void onShowSubscriptionsClicked();
        void onFilterClicked(String filter);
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
        mHeading = findViewById(R.id.stillwater_heading);
        mChipsScroll = findViewById(R.id.stillwater_chips_scroll);
        mChips = findViewById(R.id.stillwater_chips);
        mFiltersScroll = findViewById(R.id.stillwater_filters_scroll);
        mFilters = findViewById(R.id.stillwater_filters);

        // The first row should stay on top when the second one appears
        ((LayoutParams) mBar.getLayoutParams()).gravity = Gravity.TOP | Gravity.START;

        alignClock();

        mHeading.setVisibility(View.VISIBLE);
        findViewById(R.id.stillwater_policy_status).setVisibility(View.VISIBLE);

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
     * @param library sections of the second row
     * @param areSubscriptionsHidden offer to show them
     */
    public void setSections(String heading, List<BrowseSection> library, int selectedSectionId, boolean areSubscriptionsHidden) {
        if (mListener == null) {
            return;
        }

        boolean chipHadFocus = mChips.hasFocus();

        mLibrary = library;

        if (!isChipsActual() || mHasSubscriptionsButton != areSubscriptionsHidden) {
            mHasSubscriptionsButton = areSubscriptionsHidden;
            mChips.removeAllViews();
            for (BrowseSection section : library) {
                mChips.addView(createChip(section));
            }
            if (areSubscriptionsHidden) {
                mChips.addView(createSubscriptionsButton());
            }
        }

        mSelectedSectionId = selectedSectionId;
        mHeading.setText(heading);

        updateFilters();
        updateNavigation();

        if (chipHadFocus && !mChips.hasFocus() && getSelectedChip() != null) {
            getSelectedChip().requestFocus();
        }
    }

    private boolean isChipsActual() {
        if (mChips.getChildCount() != mLibrary.size() + (mHasSubscriptionsButton ? 1 : 0)) {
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

    private View createSubscriptionsButton() {
        TextView button = (TextView) LayoutInflater.from(getContext()).inflate(R.layout.stillwater_chip, mChips, false);
        button.setText(R.string.stillwater_subscriptions_show);
        button.setTextColor(ContextCompat.getColor(getContext(), R.color.stillwater_teal));
        button.setTag(SHOW_SUBSCRIPTIONS);
        button.setOnClickListener(v -> mListener.onShowSubscriptionsClicked());
        return button;
    }

    public void onPolicyChanged() {
        updateStatus();
        updateFilters();
    }

    private void updateFilters() {
        if (!areFiltersShown()) {
            return;
        }

        List<MyChannels.Filter> filters = MyChannels.getFilters(getContext());
        boolean isActual = mFilters.getChildCount() == filters.size() + 1; // and the hint

        for (int i = 0; isActual && i < filters.size(); i++) {
            isActual = TextUtils.equals(((TextView) mFilters.getChildAt(i)).getText(), filters.get(i).title);
        }

        if (!isActual) {
            boolean hadFocus = mFilters.hasFocus();
            mFilters.removeAllViews();
            for (MyChannels.Filter filter : filters) {
                TextView chip = (TextView) LayoutInflater.from(getContext()).inflate(R.layout.stillwater_chip, mFilters, false);
                chip.setText(filter.title);
                chip.setTag(filter.key);
                chip.setOnClickListener(v -> mListener.onFilterClicked(filter.key));
                mFilters.addView(chip);
            }
            LayoutInflater.from(getContext()).inflate(R.layout.stillwater_filter_hint, mFilters, true);
            selectFilter();
            if (hadFocus && getSelected(mFilters) != null) {
                getSelected(mFilters).requestFocus();
            }
        } else {
            selectFilter();
        }
    }

    private void selectFilter() {
        for (int i = 0; i < mFilters.getChildCount() - 1; i++) {
            mFilters.getChildAt(i).setSelected(TextUtils.equals((String) mFilters.getChildAt(i).getTag(), MyChannels.getSelectedFilter()));
        }
    }

    private boolean areFiltersShown() {
        return mSelectedSectionId == StillwaterGuard.SECTION_MY_CHANNELS && isLibrarySelected();
    }

    public void updateStatus() {
        ((TextView) findViewById(R.id.stillwater_policy_status)).setText(ParentScreen.getStatus(getContext()));
    }

    private void updateNavigation() {
        updateStatus();

        mChipsScroll.setVisibility(isLibrarySelected() ? View.VISIBLE : View.GONE);
        mFiltersScroll.setVisibility(areFiltersShown() ? View.VISIBLE : View.GONE);

        for (int i = 0; i < mChips.getChildCount(); i++) {
            View chip = mChips.getChildAt(i);
            chip.setSelected((int) chip.getTag() != SHOW_SUBSCRIPTIONS && (int) chip.getTag() == mSelectedSectionId);
        }

        // Replaced by the sidebar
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

    private View getSelectedChip() {
        return mChipsScroll.getVisibility() == View.VISIBLE ? getSelected(mChips) : null;
    }

    private View getSelectedFilter() {
        return mFiltersScroll.getVisibility() == View.VISIBLE ? getSelected(mFilters) : null;
    }

    private static View getSelected(ViewGroup row) {
        for (int i = 0; i < row.getChildCount(); i++) {
            if (row.getChildAt(i).isSelected()) {
                return row.getChildAt(i);
            }
        }

        return null;
    }

    @Override
    public View focusSearch(View focused, int direction) {
        if (mListener == null || focused == null) {
            return super.focusSearch(focused, direction);
        }

        boolean isChip = mChips.hasFocus();
        boolean isFilter = mFilters.hasFocus();
        View next;

        switch (direction) {
            case View.FOCUS_LEFT:
            case View.FOCUS_RIGHT:
                next = FocusFinder.getInstance().findNextFocus(isFilter ? mFilters : isChip ? mChips : (ViewGroup) mBar, focused, direction);

                if (next != null) {
                    return next;
                }

                boolean isRtl = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
                // To the sidebar, see StillwaterBrowseFragment
                return (direction == View.FOCUS_LEFT) != isRtl && getParent() != null ? getParent().focusSearch(focused, direction) : focused;
            case View.FOCUS_UP:
                if (isFilter && getSelectedChip() != null) {
                    return getSelectedChip();
                }
                next = isChip ? FocusFinder.getInstance().findNextFocus((ViewGroup) mBar, null, View.FOCUS_DOWN) : null;
                return next != null ? next : focused;
            case View.FOCUS_DOWN:
                if (!isChip && !isFilter && getSelectedChip() != null) {
                    return getSelectedChip();
                }
                if (isChip && getSelectedFilter() != null) {
                    return getSelectedFilter();
                }
                break;
        }

        return super.focusSearch(focused, direction);
    }

    @Override
    protected boolean onRequestFocusInDescendants(int direction, Rect previouslyFocusedRect) {
        View chip = mListener == null ? null : direction == View.FOCUS_UP && getSelectedFilter() != null ? getSelectedFilter() : getSelectedChip();

        // The page has been reloaded and lost the focus. The sidebar is a better place than the account button.
        if (mListener != null && chip == null && direction == View.FOCUS_DOWN) {
            return false;
        }

        return chip != null ? chip.requestFocus() : super.onRequestFocusInDescendants(direction, previouslyFocusedRect);
    }

    @Override
    public void updateComponentsVisibility(int flags) {
        super.updateComponentsVisibility(flags);

        if (mListener != null) {
            getSearchAffordanceView().setVisibility(View.GONE);
        }
    }
}
