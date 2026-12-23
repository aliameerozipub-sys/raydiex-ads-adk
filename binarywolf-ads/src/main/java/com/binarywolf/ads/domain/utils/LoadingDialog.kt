package com.binarywolf.ads.domain.utils

import android.app.Activity
import android.app.Dialog
import android.graphics.drawable.ColorDrawable
import android.util.Log
import android.view.WindowManager
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.airbnb.lottie.LottieAnimationView
import com.binarywolf.ads.R
import com.binarywolf.ads.domain.model.LoadingDialogModel
import java.lang.ref.WeakReference

/** The single, global "Loading Ad..." dialog shown before full-screen ads. */
object LoadingDialog {
    private const val TAG = "LoadingDialog"

    private var dialogRef: WeakReference<Dialog>? = null

    fun showLoadingDialog(activity: Activity, model: LoadingDialogModel = LoadingDialogModel()) {
        try {
            if (dialogRef?.get()?.isShowing == true) return

            val dialog = Dialog(activity).apply {
                setContentView(R.layout.loading_dialog)
                window?.let { window ->
                    window.setBackgroundDrawable(ColorDrawable(0))
                    val params = window.attributes
                    params.width = (activity.resources.displayMetrics.widthPixels * 0.9).toInt()
                    params.dimAmount = model.backgroundDimAmount
                    window.attributes = params
                    window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                }
                setCancelable(model.cancelable)
            }

            val txtLoading = dialog.findViewById<TextView>(R.id.txtLoading)
            val lottieView = dialog.findViewById<LottieAnimationView>(R.id.lottieCircleAnim)
            val density = activity.resources.displayMetrics.density

            txtLoading?.text = model.text
            model.textColor?.let { txtLoading?.setTextColor(it) }
            model.textSizeSp?.let { txtLoading?.textSize = it }
            model.textFontRes?.let { txtLoading?.typeface = ResourcesCompat.getFont(activity, it) }
            model.lottieRes?.let { lottieView?.setAnimation(it) }
            model.lottieUrl?.let { lottieView?.setAnimationFromUrl(it) }
            model.lottieWidthDp?.let { lottieView?.layoutParams?.width = (it * density).toInt() }
            model.lottieHeightDp?.let { lottieView?.layoutParams?.height = (it * density).toInt() }
            lottieView?.requestLayout()
            lottieView?.playAnimation()

            dialog.show()
            dialogRef = WeakReference(dialog)
        } catch (e: Exception) {
            Log.e(TAG, "showLoadingDialog:", e)
        }
    }

    fun updateText(text: String) {
        try {
            dialogRef?.get()?.findViewById<TextView>(R.id.txtLoading)?.text = text
        } catch (e: Exception) {
            Log.e(TAG, "updateText:", e)
        }
    }

    fun hideLoadingDialog() {
        try {
            dialogRef?.get()?.let { if (it.isShowing) it.dismiss() }
            dialogRef = null
        } catch (e: Exception) {
            Log.e(TAG, "hideLoadingDialog:", e)
        }
    }
}
