package com.binarywolf.ads.domain.annotations

/** Marks a parameter that must hold an AdMob ad unit id ("ca-app-pub-..."). */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
annotation class ValidateAdUnitId
