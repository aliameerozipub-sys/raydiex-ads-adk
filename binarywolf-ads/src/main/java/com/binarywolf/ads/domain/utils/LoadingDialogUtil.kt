package com.binarywolf.ads.domain.utils

import android.app.Dialog
import android.content.Context
import android.util.Log
import com.binarywolf.ads.R

/** Older, simpler progress dialog. Not used by the loaders. */
object LoadingDialogUtil {
    const val TAG = "LoadingDialogUtil"

    private var loadingDialog: Dialog? = null

    fun showLoadingDialog(context: Context) {
        try {
            loadingDialog = Dialog(context).apply {
                setContentView(R.layout.progress_dialog)
                window?.let { window ->
                    val params = window.attributes
                    params.width = (context.resources.displayMetrics.widthPixels * 0.9).toInt()
                    window.attributes = params
                }
                setCancelable(false)
                show()
            }
        } catch (e: Exception) {
            Log.e(TAG, "showLoadingDialog:", e)
        }
    }

    fun hideLoadingDialog() {
        try {
            if (loadingDialog?.isShowing == true) {
                loadingDialog?.dismiss()
                loadingDialog = null
            }
        } catch (e: Exception) {
            Log.e(TAG, "hideLoadingDialog:", e)
        }
    }
}
