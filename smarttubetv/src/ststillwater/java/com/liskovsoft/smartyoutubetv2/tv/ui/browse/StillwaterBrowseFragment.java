package com.liskovsoft.smartyoutubetv2.tv.ui.browse;

import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.leanback.widget.BrowseFrameLayout;
import androidx.leanback.widget.BrowseFrameLayout.OnFocusSearchListener;
import androidx.leanback.widget.ObjectAdapter;
import androidx.leanback.widget.PageRow;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsGroup;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.SearchPresenter;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.browse.StillwaterTitleView;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.browse.StillwaterTitleView.NavigationListener;

import java.util.ArrayList;
import java.util.List;

/**
 * Replaces the sidebar with the top navigation. The sections are still managed by {@link BrowsePresenter}.
 */
public class StillwaterBrowseFragment extends BrowseFragment implements NavigationListener {
    private StillwaterTitleView mNavigation;
    private int mLastLibrarySectionId = -1;
    private final Runnable mUpdateNavigation = this::updateNavigation;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Not HEADERS_DISABLED: PageRow doesn't work in that state
        setHeadersState(HEADERS_HIDDEN);
        setHeadersTransitionOnBackEnabled(false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        if (getTitleView() instanceof StillwaterTitleView) {
            mNavigation = (StillwaterTitleView) getTitleView();
            mNavigation.enableNavigation(this);
        }

        view.findViewById(R.id.browse_headers_dock).setVisibility(View.GONE);

        BrowseFrameLayout frame = view.findViewById(R.id.browse_frame);
        OnFocusSearchListener original = frame.getOnFocusSearchListener();
        frame.setOnFocusSearchListener((focused, direction) -> {
            boolean isRtl = focused.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            if (direction == (isRtl ? View.FOCUS_RIGHT : View.FOCUS_LEFT)) {
                return focused; // there is no sidebar to open
            }
            return original != null ? original.onFocusSearch(focused, direction) : null;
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
    }

    @Override
    public void onDestroyView() {
        if (mNavigation != null) {
            mNavigation.removeCallbacks(mUpdateNavigation);
            mNavigation = null;
        }

        super.onDestroyView();
    }

    /**
     * Back moves from the content to the top bar. The next one is handled by the activity (exit).
     */
    private boolean focusOnNavigation(KeyEvent event) {
        if (mNavigation == null || mNavigation.hasFocus()) {
            return false;
        }

        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
            selectSectionItem(0); // the bar belongs to the top of the list
            showTitle(true);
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
        setBadgeDrawable(null); // the top bar contains the logo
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

        onSectionClicked(index != -1 ? mLastLibrarySectionId : library.get(0).getId());
    }

    @Override
    public void onSearchClicked() {
        if (getContext() != null) {
            SearchPresenter.instance(getContext()).startSearch(null);
        }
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

        mNavigation.setSections(library, findSectionIndex(MediaGroup.TYPE_HOME) != -1, selectedId);
    }

    private List<BrowseSection> getLibrarySections() {
        List<BrowseSection> result = new ArrayList<>();

        for (BrowseSection section : getSections()) {
            if (section.getId() != MediaGroup.TYPE_HOME && section.getId() != MediaGroup.TYPE_SETTINGS) {
                result.add(section);
            }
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
