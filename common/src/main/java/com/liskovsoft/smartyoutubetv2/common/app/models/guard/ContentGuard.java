package com.liskovsoft.smartyoutubetv2.common.app.models.guard;

import android.app.Activity;
import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.smartyoutubetv2.common.BuildConfig;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.errors.ErrorFragmentData;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;

import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import io.reactivex.Observable;

/**
 * Lets a build variant restrict the content. This one permits everything.<br/>
 * A variant names its own subclass in BuildConfig.CONTENT_GUARD (see build.gradle).
 */
public class ContentGuard {
    private static final ContentGuard sInstance = create();

    public static ContentGuard instance() {
        return sInstance;
    }

    /**
     * NOTE: Don't fall back to the permissive guard. The app shouldn't run without the restrictions.
     */
    private static ContentGuard create() {
        if (TextUtils.isEmpty(BuildConfig.CONTENT_GUARD)) {
            return new ContentGuard();
        }

        try {
            return (ContentGuard) Class.forName(BuildConfig.CONTENT_GUARD).newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Can't create " + BuildConfig.CONTENT_GUARD, e);
        }
    }

    /**
     * Whether the item can be listed. It doesn't mean that the item can be played.
     */
    public boolean isVisible(@NonNull Video video, @NonNull VideoGroup group) {
        return true;
    }

    /**
     * Lets to load what {@link #getPlaybackBlock} needs. Can be called on any thread.
     */
    @NonNull
    public Observable<MediaItemFormatInfo> beforePlayback(@NonNull Observable<MediaItemFormatInfo> formats) {
        return formats;
    }

    /**
     * The last check before the stream is opened
     *
     * @return the message for the user or null if the video can be played
     */
    @Nullable
    public String getPlaybackBlock(@NonNull Video video, @NonNull MediaItemFormatInfo formatInfo) {
        return null;
    }

    /**
     * Tells the user the reason if the channel can't be opened
     */
    public boolean canOpenChannel(Context context, @Nullable String channelId) {
        return true;
    }

    public boolean isSearchEnabled() {
        return true;
    }

    /**
     * Tells the user the reason if the search is disabled
     */
    public boolean canOpenSearch(Context context) {
        return true;
    }

    public boolean isAutoplayEnabled() {
        return true;
    }

    public boolean isRecommendationsEnabled() {
        return true;
    }

    /**
     * @return the replacement for the Home feed or null
     */
    @Nullable
    public Observable<List<MediaGroup>> getHomeObserve() {
        return null;
    }

    /**
     * Sections that only this variant has. Added after the regular ones. A grid shows the first group only.<br/>
     * The ids shouldn't clash with {@link MediaGroup}.
     */
    @NonNull
    public Map<BrowseSection, Observable<List<MediaGroup>>> getExtraSections(Context context) {
        return Collections.emptyMap();
    }

    /**
     * @return the message for a loaded section without visible items or null to use the regular one
     */
    @Nullable
    public ErrorFragmentData getEmptySectionMessage(Context context, int sectionId) {
        return null;
    }

    /**
     * Owner of the page that the user has opened
     */
    @Nullable
    public String getPageChannelId(@NonNull Video page) {
        return page.channelId;
    }

    /**
     * @return the message to show instead of the section or null to load the section
     */
    @Nullable
    public ErrorFragmentData getSectionMessage(Context context, int sectionId) {
        return null;
    }

    /**
     * The page that the user has opened contains nothing visible
     *
     * @return true if the user was told about it
     */
    public boolean onEmptyPage(Context context) {
        return false;
    }

    /**
     * How many pages in a row can be skipped if nothing on them is visible
     */
    public int getMaxHiddenPages() {
        return 0;
    }

    /**
     * Runs an action that could be used to avoid the restrictions (e.g. a web page)
     */
    public void runProtected(Context context, Runnable action) {
        action.run();
    }

    /**
     * Adds the files of this variant to a backup of the app
     *
     * @param filesDir the copy of the files folder. Comes back to the same place on restore.
     */
    public void onBackup(@NonNull File filesDir) {
        // NOP
    }

    /**
     * Adds the items of this variant to the menu of a video or a channel. They are the first ones.
     */
    public void appendMenuItems(@NonNull Context context, @NonNull Video video, @NonNull AppDialogPresenter dialog) {
        // NOP
    }

    /**
     * The video has ended, nothing comes next and the player is about to close
     *
     * @return true if the variant shows its own screen and closes the player by itself
     */
    public boolean onPlaybackFinished(@NonNull Activity activity, @NonNull Video video, @NonNull PlaybackView player) {
        return false;
    }

    /**
     * Whether the menu of the video always has the item, even if it's turned off in the settings
     */
    public boolean canMarkAsWatched(@NonNull Video video) {
        return false;
    }

    /**
     * @return true if the variant has saved the position by itself
     */
    public boolean markAsWatched(@NonNull Video video) {
        return false;
    }
}
