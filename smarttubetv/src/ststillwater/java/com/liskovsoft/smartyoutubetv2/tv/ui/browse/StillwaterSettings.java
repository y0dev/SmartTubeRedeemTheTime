package com.liskovsoft.smartyoutubetv2.tv.ui.browse;

import android.content.Context;
import android.os.Build;

import com.liskovsoft.sharedutils.helpers.AppInfoHelpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.AccountSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.AutoFrameRateSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.DeArrowSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.GeneralSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.LanguageSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.MainUISettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.PlayerSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.RemoteControlSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.SearchSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.SponsorBlockSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.SubtitleSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.stillwater.ParentScreen;
import com.liskovsoft.smartyoutubetv2.tv.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Groups the existing settings screens into six categories. The screens themselves aren't changed.
 */
class StillwaterSettings {
    private StillwaterSettings() {
    }

    static SettingsGroup regroup(Context context, SettingsGroup original) {
        if (context == null || original == null || original.isEmpty()) {
            return original;
        }

        return SettingsGroup.from(Arrays.asList(
                item(context, R.string.stillwater_settings_appearance, R.drawable.settings_main_ui, StillwaterSettings::showAppearance),
                item(context, R.string.stillwater_settings_playback, R.drawable.settings_player, StillwaterSettings::showPlayback),
                item(context, R.string.settings_accounts, R.drawable.settings_account,
                        ctx -> AccountSettingsPresenter.instance(ctx).show()),
                item(context, R.string.stillwater_firewall, R.drawable.settings_block, StillwaterSettings::showFirewall),
                item(context, R.string.stillwater_card_device, R.drawable.settings_app, StillwaterSettings::showDevice),
                item(context, R.string.stillwater_card_about, R.drawable.settings_about, StillwaterSettings::showAbout)
        ), original.getCategory());
    }

    private static void showAppearance(Context context) {
        AppDialogPresenter dialog = AppDialogPresenter.instance(context);
        button(context, dialog, R.string.settings_main_ui, () -> MainUISettingsPresenter.instance(context).show());
        button(context, dialog, R.string.settings_language_country, () -> LanguageSettingsPresenter.instance(context).show());
        button(context, dialog, R.string.settings_search, () -> SearchSettingsPresenter.instance(context).show());
        button(context, dialog, R.string.dearrow_provider, () -> DeArrowSettingsPresenter.instance(context).show());
        dialog.showDialog(context.getString(R.string.stillwater_settings_appearance));
    }

    private static void showPlayback(Context context) {
        AppDialogPresenter dialog = AppDialogPresenter.instance(context);
        button(context, dialog, R.string.settings_player, () -> PlayerSettingsPresenter.instance(context).show());
        button(context, dialog, R.string.auto_frame_rate, () -> AutoFrameRateSettingsPresenter.instance(context).show());
        button(context, dialog, R.string.subtitle_category_title, () -> SubtitleSettingsPresenter.instance(context).show());
        button(context, dialog, R.string.content_block_provider, () -> SponsorBlockSettingsPresenter.instance(context).show());
        button(context, dialog, R.string.settings_remote_control, () -> RemoteControlSettingsPresenter.instance(context).show());
        dialog.showDialog(context.getString(R.string.stillwater_settings_playback));
    }

    private static void showFirewall(Context context) {
        AppDialogPresenter dialog = AppDialogPresenter.instance(context);
        List<OptionItem> policy = new ArrayList<>();
        for (String line : ParentScreen.describePolicy(context)) {
            policy.add(UiOptionItem.from(line));
        }
        button(context, dialog, R.string.stillwater_parent_settings, () -> ParentScreen.open(context));
        dialog.appendStringsCategory(context.getString(R.string.stillwater_firewall_policy), policy);
        dialog.appendLongTextCategory(context.getString(R.string.stillwater_firewall_about),
                UiOptionItem.from(context.getString(R.string.stillwater_firewall_about_text)));
        dialog.showDialog(context.getString(R.string.stillwater_firewall));
    }

    private static void showDevice(Context context) {
        AppDialogPresenter dialog = AppDialogPresenter.instance(context);
        dialog.appendStringsCategory(context.getString(R.string.stillwater_settings_device), Arrays.asList(
                UiOptionItem.from(context.getString(R.string.stillwater_device_model, Build.MODEL)),
                UiOptionItem.from(context.getString(R.string.stillwater_device_android, Build.VERSION.RELEASE, Build.VERSION.SDK_INT)),
                UiOptionItem.from(context.getString(R.string.stillwater_device_app, AppInfoHelpers.getAppVersionName(context)))
        ));
        button(context, dialog, R.string.settings_general, () -> GeneralSettingsPresenter.instance(context).show());
        dialog.showDialog(context.getString(R.string.stillwater_settings_device));
    }

    private static void showAbout(Context context) {
        AppDialogPresenter dialog = AppDialogPresenter.instance(context);
        dialog.appendStringsCategory(context.getString(R.string.app_name), Collections.singletonList(
                UiOptionItem.from(context.getString(R.string.stillwater_tagline))));
        dialog.appendLongTextCategory(context.getString(R.string.stillwater_credits),
                UiOptionItem.from(context.getString(R.string.stillwater_credits_text)));
        dialog.showDialog(String.format("%s %s", context.getString(R.string.app_name), AppInfoHelpers.getAppVersionName(context)));
    }

    private interface Action {
        void run(Context context);
    }

    private static SettingsItem item(Context context, int titleResId, int iconResId, Action action) {
        return new SettingsItem(context.getString(titleResId), () -> action.run(context), iconResId);
    }

    private static void button(Context context, AppDialogPresenter dialog, int titleResId, Runnable onClick) {
        dialog.appendSingleButton(UiOptionItem.from(context.getString(titleResId), option -> onClick.run()));
    }
}
