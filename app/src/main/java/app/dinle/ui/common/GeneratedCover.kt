package app.dinle.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dinle.core.model.BookLanguage
import app.dinle.ui.theme.CoverShape
import app.dinle.ui.theme.Literata

/** Covers narrower than this (the Continue card) show the title only, smaller. */
private val SMALL_COVER = 72.dp

/** A cloth cover for books without cover art (spec §10.1.4). Decorative: the card around it carries the text. */
@Composable
fun GeneratedCover(title: String, author: String, language: BookLanguage, modifier: Modifier = Modifier) {
    val cloth = COVER_CLOTHS[remember(title, author) { coverClothIndex(title, author) }]
    BoxWithConstraints(modifier.clip(CoverShape).background(cloth)) {
        val small = maxWidth < SMALL_COVER
        // On a 56dp cover the full 6dp + 12dp insets would leave ~20dp for the title, so the small one is tighter.
        val ruleInset = if (small) 4.dp else 6.dp
        val textPadding = if (small) 6.dp else 12.dp
        Box(
            Modifier
                .fillMaxSize()
                .padding(ruleInset)
                .border(1.dp, COVER_CREAM.copy(alpha = 0.35f), RoundedCornerShape(3.dp)),
        )
        // The cloth is the book's own cover: its title hangs on the edge the book is read from.
        BookDirection(language.isRtl) {
            Column(Modifier.fillMaxSize().padding(ruleInset + textPadding)) {
                BasicText(
                    title,
                    style = TextStyle(
                        fontFamily = Literata,
                        fontWeight = FontWeight.SemiBold,
                        color = COVER_CREAM,
                        lineBreak = LineBreak.Heading,
                        hyphens = Hyphens.Auto,
                        localeList = LocaleList(language.tag),
                    ),
                    maxLines = if (small) 3 else 4,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = 11.sp,
                        maxFontSize = if (small) 13.sp else 20.sp,
                        stepSize = 1.sp,
                    ),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                if (!small && author.isNotBlank()) {
                    Text(
                        author,
                        style = MaterialTheme.typography.bodySmall,
                        color = COVER_CREAM.copy(alpha = 0.8f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
