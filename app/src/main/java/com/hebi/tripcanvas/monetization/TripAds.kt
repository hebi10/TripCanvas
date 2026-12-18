package com.hebi.tripcanvas.monetization

import android.app.Activity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.LoadAdError
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.hebi.tripcanvas.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class TripAdConsent(private val activity: Activity) {
    private val consent = UserMessagingPlatform.getConsentInformation(activity)
    private val allowed = MutableStateFlow(false)
    val canShowAds = allowed.asStateFlow()
    private val privacyRequired = MutableStateFlow(false)
    val privacyOptionsAvailable = privacyRequired.asStateFlow()

    fun request() {
        if (!BuildConfig.ADS_CONFIGURED) return
        val params = ConsentRequestParameters.Builder().build()
        consent.requestConsentInfoUpdate(activity, params, {
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                updatePermission()
            }
            updatePermission()
        }, {
            updatePermission()
        })
    }

    private fun updatePermission() {
        privacyRequired.value = BuildConfig.ADS_CONFIGURED &&
            consent.privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        if (consent.canRequestAds()) {
            allowed.value = true
            MobileAds.initialize(activity.applicationContext) {}
        } else {
            allowed.value = false
        }
    }

    fun showPrivacyOptions() {
        if (!BuildConfig.ADS_CONFIGURED ||
            consent.privacyOptionsRequirementStatus !=
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        ) return
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { updatePermission() }
    }

}

@Composable
fun TripHomeBanner(canRequestAds: Boolean, billingResolved: Boolean, adFree: Boolean) {
    if (!shouldShowTripBanner(BuildConfig.ADS_CONFIGURED, canRequestAds, billingResolved, adFree)) return
    val context = LocalContext.current
    val adView = remember(context) {
        AdView(context).apply {
            adUnitId = BuildConfig.ADMOB_BANNER_ID
            setAdSize(AdSize.BANNER)
        }
    }
    var loaded by remember(adView) { mutableStateOf(false) }
    DisposableEffect(adView) {
        adView.adListener = object : AdListener() {
            override fun onAdLoaded() { loaded = true }
            override fun onAdFailedToLoad(error: LoadAdError) { loaded = false }
        }
        adView.loadAd(AdRequest.Builder().build())
        onDispose { adView.destroy() }
    }
    AndroidView(
        factory = { adView },
        modifier = Modifier.fillMaxWidth().height(if (loaded) AdSize.BANNER.height.dp else 0.dp)
    )
}
