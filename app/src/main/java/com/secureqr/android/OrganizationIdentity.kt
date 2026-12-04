package com.secureqr.android

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun OrganizationIdentity(name: String, id: String, modifier: Modifier = Modifier, prominent: Boolean = false) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = if (prominent) MaterialTheme.typography.titleLarge else MaterialTheme.typography.labelLarge)
        Text(organizationReference(id), maxLines = 1,
            style = MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Ltr),
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
