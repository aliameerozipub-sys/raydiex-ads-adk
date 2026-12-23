package com.binarywolf.ads.domain.ads.listeners;

public interface OnSuccessListenerNative<TResult, NativeAd> {
    void onSuccess(TResult result, NativeAd nativeAd);
}
