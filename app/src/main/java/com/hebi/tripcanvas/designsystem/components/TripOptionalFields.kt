package com.hebi.tripcanvas.designsystem.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing

/** Field values belong to the parent form, even while its optional section is closed. */
@Composable
internal fun TripOptionalFields(
    title: String,
    summary: String,
    expandLabel: String,
    hasError: Boolean,
    fields: @Composable () -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(hasError) {
        if (hasError) {
            expanded = true
            requester.bringIntoView()
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(requester),
        verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
    ) {
        TripSectionHeading(title, supportingText = summary)
        if (!hasError) {
            TripSecondaryButton(
                label = if (expanded) "$title 접기" else expandLabel,
                onClick = { expanded = !expanded },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
    if (expanded || hasError) fields()
}
