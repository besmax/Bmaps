/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import bes.max.bmaps.feature.viewer.lab.presentation.VectorLabAttribute
import bes.max.bmaps.feature.viewer.lab.presentation.VectorLabFeatureDetails
import bmaps.feature.viewer.generated.resources.*
import kotlinx.collections.immutable.ImmutableList
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun VectorFeatureDetails(feature: VectorLabFeatureDetails, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.lab_vector_feature)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(Res.string.lab_vector_layer, feature.layer))
                feature.id?.let { Text(stringResource(Res.string.lab_vector_id, it)) }
                VectorAttributeList(feature.attributes)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.lab_done)) }
        },
    )
}

@Composable
private fun VectorAttributeList(attributes: ImmutableList<VectorLabAttribute>) {
    attributes.forEach { VectorAttributeItem(it) }
}

@Composable
private fun VectorAttributeItem(attribute: VectorLabAttribute) {
    Column(Modifier.padding(top = 8.dp)) {
        Text(attribute.name, style = MaterialTheme.typography.labelSmall)
        Text(attribute.value)
    }
}
