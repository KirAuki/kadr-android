package ru.kadr.mobile

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Bookmark toggle: the same control on the hero card, tiles and the film page; [style] Overlay when drawn over a poster. */
@Composable
internal fun BookmarkButton(saved: Boolean, title: String, toggle: () -> Unit, modifier: Modifier = Modifier,
                            style: IconStyle = IconStyle.Overlay) {
    RoundIconButton(painterResource(if (saved) R.drawable.bookmark_on else R.drawable.bookmark),
        if (saved) "Убрать «$title» из списка «Посмотреть»" else "Сохранить «$title» в «Посмотреть»",
        toggle, modifier, style, tint = if (saved) Accent else TextMain)
}

@Composable
internal fun tileWidth(): Dp = (136.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)).coerceAtMost(220.dp)

/** Title under a poster: always two lines tall, so neighbouring tiles stay aligned. */
@Composable
internal fun TileTitle(title: String) = Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
    minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)

/** Year and genre under a poster: always one line. */
@Composable
internal fun TileMeta(film: Film) = Text(film.metadata(compact = true), color = TextMuted,
    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** One-line reason built from the components that actually contributed to the score. */
internal fun shortReason(pick: Pick, titleOf: (Int) -> String? = { null }): String {
    val similar = pick.similarTo?.let(titleOf)
    return when {
        pick.person != null -> "${pick.person.roleLabel}: ${pick.person.name} ♥"
        similar != null -> "Похож на «$similar»"
        pick.similarTo != null -> "Похож на фильм, который вам понравился"
        pick.alike != null -> pick.alike.let(titleOf)?.let { "Сюжет и люди как в «$it»" } ?: "Похож по сюжету и людям"
        pick.genre != null -> "Вам нравится жанр «${genreLabel(pick.genre).lowercase()}»"
        pick.personal -> "Подобран по вашим оценкам"
        else -> "Нравится многим зрителям"
    }
}
