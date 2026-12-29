package com.liskovsoft.smartyoutubetv2.tv.ui.browse;

import android.os.Bundle;
import android.view.FocusFinder;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewGroup.MarginLayoutParams;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.leanback.widget.BrowseFrameLayout;
import androidx.leanback.widget.BrowseFrameLayout.OnFocusSearchListener;
import androidx.leanback.widget.ObjectAdapter;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.leanback.widget.PageRow;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.guard.ContentGuard;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.SearchPresenter;
import com.liskovsoft.smartyoutubetv2.common.stillwater.MyChannels;
import com.liskovsoft.smartyoutubetv2.common.stillwater.ParentScreen;
import com.liskovsoft.smartyoutubetv2.common.stillwater.StillwaterGuard;
import com.liskovsoft.smartyoutubetv2.common.stillwater.StillwaterHome;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.browse.StillwaterSidebar;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.browse.StillwaterTitleView;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.browse.StillwaterTitleView.NavigationListener;

import java.util.ArrayList;
import java.util.List;

/**
 * Replaces the headers of Leanback with {@link StillwaterSidebar}. The sections are still managed by {@link BrowsePresenter}.
 */
public class StillwaterBrowseFragment extends BrowseFragment implements NavigationListener, StillwaterSidebar.Listener {
    private StillwaterTitleView mTitle;
    private StillwaterSidebar mNavigation;
    private int mLastLibrarySectionId = -1;
    private final Runnable mUpdateNavigation = this::updateNavigation;
    private final Runnable mOnPolicyChanged = () -> {
        if (mTitle != null) {
            mTitle.post(mTitle::onPolicyChanged);
        }
    };

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Not HEADERS_DISABLED: PageRow doesn't work in that state
        setHeadersState(HEADERS_HIDDEN);
        setHeadersTransitionOnBackEnabled(false);

        getChildFragmentManager().registerFragmentLifecycleCallbacks(new FragmentManager.FragmentLifecycleCallbacks() {
            @Override
            public void onFragmentViewCreated(@NonNull FragmentManager manager, @NonNull Fragment fragment, @NonNull View view, @Nullable Bundle state) {
                updateGridPadding(view, getSelectedHeaderId());
            }
        }, false);
    }

    /** Makes place for the filters above the channels */
    private void updateGridPadding(View content, int sectionId) {
        View grid = content.findViewById(R.id.browse_grid);

        if (grid != null) {
            int top = getResources().getDimensionPixelSize(R.dimen.lb_browse_rows_margin_top) + (sectionId == StillwaterGuard.SECTION_MY_CHANNELS ?
                    getResources().getDimensionPixelSize(R.dimen.stillwater_filters_height) : 0);
            if (grid.getPaddingTop() != top) {
                grid.setPadding(grid.getPaddingLeft(), top, grid.getPaddingRight(), grid.getPaddingBottom());
            }
        }
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        if (getTitleView() instanceof StillwaterTitleView) {
            mTitle = (StillwaterTitleView) getTitleView();
            mTitle.enableNavigation(this);
            ParentScreen.setChangeListener(mOnPolicyChanged);
        }

        view.findViewById(R.id.browse_headers_dock).setVisibility(View.GONE);

        BrowseFrameLayout frame = view.findViewById(R.id.browse_frame);
        ((MarginLayoutParams) frame.getLayoutParams()).setMarginStart(getResources().getDimensionPixelSize(R.dimen.browse_sidebar_inset));

        mNavigation = new StillwaterSidebar(view.getContext(), this);
        ((ViewGroup) view).addView(mNavigation, new ViewGroup.LayoutParams(
                getResources().getDimensionPixelSize(R.dimen.stillwater_sidebar_width), ViewGroup.LayoutParams.MATCH_PARENT));

        OnFocusSearchListener original = frame.getOnFocusSearchListener();
        frame.setOnFocusSearchListener((focused, direction) -> {
            boolean isRtl = focused.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            if (direction == (isRtl ? View.FOCUS_RIGHT : View.FOCUS_LEFT)) {
                return mNavigation != null ? mNavigation.getSelectedItem() : focused;
            }
            View next = original != null ? original.onFocusSearch(focused, direction) : null;
            if (next == null && direction == View.FOCUS_DOWN) {
                // Below the last row is nothing. Otherwise, the focus jumps to the bottom of the sidebar.
                next = FocusFinder.getInstance().findNextFocus(frame, focused, direction);
                return next != null ? next : focused;
            }
            return next;
        });
        // The frame takes focus when the content has nothing to focus on (loading, error)
        frame.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                frame.post(() -> {
                    if (mNavigation != null && frame.isFocused()) {
                        mNavigation.requestFocus();
                    }
                });
            }
        });
        frame.setOnDispatchKeyListener((v, keyCode, event) -> keyCode == KeyEvent.KEYCODE_BACK && focusOnNavigation(event));
    }

    @Override
    public void onResume() {
        super.onResume();
        postUpdateNavigation(); // the policy could be changed

        updateUnfinished();
        StillwaterHome.setSyncListener(this::updateUnfinished);

        ParentScreen.offerRestored(requireContext());
    }

    @Override
    public void onPause() {
        StillwaterHome.setSyncListener(null);
        super.onPause();
    }

    /** Something has been watched */
    private void updateUnfinished() {
        if (getContext() != null && isUnfinishedShown() && StillwaterHome.isUnfinishedOutdated()) {
            BrowsePresenter.instance(getContext()).refresh(false);
        }
    }

    private boolean isUnfinishedShown() {
        int id = getSelectedHeaderId();
        return id == MediaGroup.TYPE_HOME || id == StillwaterGuard.SECTION_CONTINUE;
    }

    @Override
    public void onDestroyView() {
        if (ParentScreen.getChangeListener() == mOnPolicyChanged) {
            ParentScreen.setChangeListener(null);
        }

        if (mNavigation != null) {
            mNavigation.removeCallbacks(mUpdateNavigation);
            mNavigation = null;
            mTitle = null;
        }

        super.onDestroyView();
    }

    /**
     * Back moves from the content to the sidebar. The next one is handled by the activity (exit).
     */
    private boolean focusOnNavigation(KeyEvent event) {
        if (mNavigation == null || mNavigation.hasFocus()) {
            return false;
        }

        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
            mNavigation.requestFocusFromTouch(); // the app may start in the touch mode where the plain request is ignored
        }

        return true;
    }

    @Override
    public void addSection(int index, BrowseSection section) {
        super.addSection(index, section);
        postUpdateNavigation();
    }

    @Override
    public void removeSection(BrowseSection section) {
        super.removeSection(section);
        postUpdateNavigation();
    }

    @Override
    public void selectSection(int index, boolean focusOnContent) {
        super.selectSection(index, focusOnContent);
        postUpdateNavigation();
    }

    @Override
    protected void onSectionSelected(int sectionId) {
        postUpdateNavigation();
    }

    @Override
    public void updateSection(SettingsGroup group) {
        super.updateSection(StillwaterSettings.regroup(getContext(), group));
    }

    @Override
    public void updateBadge() {
        setBadgeDrawable(null); // the sidebar contains the logo
    }

    @Override
    public void onSectionClicked(int sectionId) {
        int index = findSectionIndex(sectionId);

        if (index != -1) {
            selectSection(index, false);
        }
    }

    @Override
    public void onSectionLongClicked(int sectionId) {
        if (getContext() != null) {
            BrowsePresenter.instance(getContext()).onSectionLongPressed(sectionId);
        }
    }

    @Override
    public void onLibraryClicked() {
        List<BrowseSection> library = getLibrarySections();

        if (library.isEmpty()) {
            return;
        }

        int index = findSectionIndex(mLastLibrarySectionId);

        if (index != -1) {
            onSectionClicked(mLastLibrarySectionId);
            return;
        }

        // The approved channels are the start page of the library
        for (BrowseSection section : library) {
            if (section.getId() == StillwaterGuard.SECTION_MY_CHANNELS) {
                onSectionClicked(section.getId());
                return;
            }
        }

        onSectionClicked(library.get(0).getId());
    }

    @Override
    public void onSearchClicked() {
        if (getContext() != null) {
            if (ContentGuard.instance().isSearchEnabled()) {
                SearchPresenter.instance(getContext()).startSearch(null);
            } else {
                ParentScreen.openSearchSwitch(getContext());
            }
        }
    }

    @Override
    public void onParentClicked() {
        if (getContext() != null) {
            ParentScreen.open(getContext());
        }
    }

    @Override
    public void onShowSubscriptionsClicked() {
        if (getContext() != null) {
            ParentScreen.showSubscriptions(getContext());
        }
    }

    @Override
    public void onFilterClicked(String filter) {
        if (getContext() != null) {
            MyChannels.setSelectedFilter(filter);
            postUpdateNavigation();
            BrowsePresenter.instance(getContext()).refresh(false);
        }
    }

    @Override
    public View findContent() {
        View root = getView();
        View content = root != null ? root.findViewById(R.id.browse_container_dock) : null;

        if (content != null && content.hasFocusable()) {
            return content;
        }

        return mTitle != null && mTitle.hasFocusable() ? mTitle : null;
    }

    /**
     * Nothing is selected before the first layout, e.g. if the app is started behind the screensaver
     */
    @Override
    protected int getSelectedHeaderId() {
        return getSelectedPosition() < 0 ? -1 : super.getSelectedHeaderId();
    }

    /**
     * The sections are added one by one
     */
    private void postUpdateNavigation() {
        if (mNavigation != null) {
            mNavigation.removeCallbacks(mUpdateNavigation);
            mNavigation.post(mUpdateNavigation);
        }
    }

    private void updateNavigation() {
        if (mNavigation == null) {
            return;
        }

        int selectedId = getSelectedHeaderId();
        List<BrowseSection> library = getLibrarySections();

        for (BrowseSection section : library) {
            if (section.getId() == selectedId) {
                mLastLibrarySectionId = selectedId;
                break;
            }
        }

        for (int id : new int[] {MediaGroup.TYPE_HOME, MediaGroup.TYPE_SETTINGS}) {
            mNavigation.setSectionVisible(id, findSectionIndex(id) != -1);
        }
        mNavigation.setSectionVisible(StillwaterGuard.SECTION_NEWS, findSectionIndex(StillwaterGuard.SECTION_NEWS) != -1 && ParentScreen.isNewsEnabled());
        mNavigation.setSectionVisible(StillwaterGuard.SECTION_CONTINUE,
                findSectionIndex(StillwaterGuard.SECTION_CONTINUE) != -1 && ParentScreen.isContinueWatchingEnabled());
        mNavigation.setLibraryVisible(!library.isEmpty());
        mNavigation.setSelectedSection(selectedId);

        if (mTitle != null) {
            mTitle.setSections(getHeading(selectedId), library, selectedId, ParentScreen.areSubscriptionsHidden());
        }

        if (getContext() != null) {
            ParentScreen.syncSubscriptions(getContext());
        }
    }

    private String getHeading(int sectionId) {
        for (BrowseSection section : getSections()) {
            if (section.getId() == sectionId && !isLibrary(section)) {
                return section.getTitle();
            }
        }

        return getString(R.string.stillwater_tab_library);
    }

    private static boolean isLibrary(BrowseSection section) {
        switch (section.getId()) {
            case MediaGroup.TYPE_HOME:
            case MediaGroup.TYPE_SETTINGS:
            case StillwaterGuard.SECTION_NEWS:
            case StillwaterGuard.SECTION_CONTINUE:
                return false;
            default:
                return true;
        }
    }

    private boolean isAllowed(int sectionId) {
        return ContentGuard.instance().getSectionMessage(getContext(), sectionId) == null;
    }

    /**
     * Without the ones that are turned off by the parent. The approved channels are right before the history.
     */
    private List<BrowseSection> getLibrarySections() {
        List<BrowseSection> result = new ArrayList<>();
        BrowseSection myChannels = null;
        int myChannelsIndex = 0; // first if the user has removed the history

        for (BrowseSection section : getSections()) {
            if (section.getId() == MediaGroup.TYPE_HISTORY) {
                myChannelsIndex = result.size(); // the same place if the history is turned off
            }

            if (!isLibrary(section) || !isAllowed(section.getId())) {
                continue;
            }

            if (section.getId() == StillwaterGuard.SECTION_MY_CHANNELS) {
                myChannels = section;
            } else {
                result.add(section);
            }
        }

        if (myChannels != null) {
            result.add(myChannelsIndex, myChannels);
        }

        return result;
    }

    private int findSectionIndex(int sectionId) {
        List<BrowseSection> sections = getSections();

        for (int i = 0; i < sections.size(); i++) {
            if (sections.get(i).getId() == sectionId) {
                return i;
            }
        }

        return -1;
    }

    private List<BrowseSection> getSections() {
        List<BrowseSection> result = new ArrayList<>();
        ObjectAdapter adapter = getAdapter();

        for (int i = 0; adapter != null && i < adapter.size(); i++) {
            result.add(((SectionHeaderItem) ((PageRow) adapter.get(i)).getHeaderItem()).getSection());
        }

        return result;
    }
}
