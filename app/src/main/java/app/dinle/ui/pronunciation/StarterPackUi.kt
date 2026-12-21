package app.dinle.ui.pronunciation

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.core.model.BookLanguage
import app.dinle.core.text.StarterPack
import app.dinle.ui.common.SettingsGroup

/** The pack's name, by its language: "Turkish starter pack". */
@StringRes
internal fun starterPackName(pack: StarterPack): Int = when (pack.language) {
    BookLanguage.TR -> R.string.pron_pack_tr
    BookLanguage.EN -> R.string.pron_pack_en
    BookLanguage.ES -> R.string.pron_pack_es
    BookLanguage.DE -> R.string.pron_pack_de
}

/** v1.4.1 §3.4: the empty Global tab offers each pack as a full-width button, "Turkish starter pack (10)". */
@Composable
internal fun StarterPackButtons(packs: List<StarterPackStatus>, onImport: (StarterPack) -> Unit) {
    Text(
        stringResource(R.string.pron_pack_intro),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
    )
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        packs.forEach { status ->
            OutlinedButton(
                onClick = { onImport(status.pack) },
                enabled = !status.allAdded,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    stringResource(R.string.pron_pack_button, stringResource(starterPackName(status.pack)), status.total),
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }
}

/**
 * v1.4.1 §3.4: the "Add starter pack" sheet. One row per pack with its count, or "All added" (and no action) once
 * every rule of it is in the dictionary. Each row is one TalkBack node.
 */
@Composable
internal fun StarterPackSheetContent(packs: List<StarterPackStatus>, onImport: (StarterPack) -> Unit) {
    Text(
        stringResource(R.string.pron_pack_intro),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
    )
    SettingsGroup(packs.map { status -> { StarterPackRow(status, onImport) } })
}

@Composable
private fun StarterPackRow(status: StarterPackStatus, onImport: (StarterPack) -> Unit) {
    val name = stringResource(starterPackName(status.pack))
    val detail = when {
        status.allAdded -> stringResource(R.string.pron_pack_all_added)
        status.missing == status.total -> pluralStringResource(R.plurals.pron_rule_count, status.total, status.total)
        else -> pluralStringResource(R.plurals.pron_pack_partial, status.missing, status.missing, status.total - status.missing)
    }
    val actionLabel = stringResource(R.string.pron_pack_action)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = !status.allAdded, onClickLabel = actionLabel, role = Role.Button) { onImport(status.pack) }
            // The clickable (outer) keeps the role, action label and disabled state; one spoken line for both texts.
            .clearAndSetSemantics { contentDescription = "$name, $detail" }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(
            painterResource(if (status.allAdded) R.drawable.ic_check else R.drawable.ic_add),
            contentDescription = null,
            tint = if (status.allAdded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp).size(20.dp),
        )
    }
}
