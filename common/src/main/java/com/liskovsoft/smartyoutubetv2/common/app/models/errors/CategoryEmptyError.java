package com.liskovsoft.smartyoutubetv2.common.app.models.errors;

import android.content.Context;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.YTSignInPresenter;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.io.IOException;

public class CategoryEmptyError implements ErrorFragmentData {
    private static final String TAG = CategoryEmptyError.class.getSimpleName();
    private final Context mContext;
    private final Throwable mError;

    public CategoryEmptyError(Context context, @Nullable Throwable error) {
        mContext = context;
        mError = error;
    }

    @Override
    public void onAction() {
        YTSignInPresenter.instance(mContext).start();
    }

    @Override
    public String getMessage() {
        String result = mContext.getString(R.string.msg_cant_load_content);
        if (mError != null && !Helpers.containsAny(mError.getMessage(), RxHelper.NULL_RESULT)) {
            if (mContext.getResources().getBoolean(R.bool.plain_error_messages)) {
                Log.e(TAG, Utils.getStackTraceAsString(mError));
                return mContext.getString(isNetworkError(mError) ? R.string.msg_no_connection : R.string.msg_cant_load_content);
            }

            String className = mError.getClass().getSimpleName();
            result = String.format("%s: %s", className, Utils.getStackTraceAsString(mError));
            //result = mError.getMessage();
        }
        return result;
    }

    private static boolean isNetworkError(Throwable error) {
        // The parsers wrap the original exception
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof IOException || Helpers.containsAny(cause.getMessage(), "UnknownHostException", "ConnectException", "SocketTimeoutException")) {
                return true;
            }
        }

        return false;
    }

    @Override
    public String getActionText() {
        return mError != null && Helpers.startsWith(mError.getMessage(), "AuthError") ? mContext.getString(R.string.action_signin) : null;
    }
}
